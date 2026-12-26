package com.rpbritton.mapapp.core.data.offline

import com.rpbritton.mapapp.core.model.AppSettings
import com.rpbritton.mapapp.core.model.SportProfileCatalog
import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig

/**
 * Decides the corridor buffer, core zoom ranges and optional overlay sources for an offline route.
 *
 * Offline routes are saved for every profile: the largest configured profile buffer wins, and
 * raster sources include every profile's enabled raster layers (deduplicated by URL hash).
 */
object OfflineCachePlanner {
    data class OverlaySourceRef(
        val providerId: String?,
        val tileUrl: String,
        val minZoom: Int = CorridorCalculator.OVERLAY_MIN_ZOOM,
        val maxZoom: Int = CorridorCalculator.OVERLAY_MAX_ZOOM,
    ) {
        val providerKey: String get() = providerId ?: TileCatalog.DIRECT_PROVIDER
        val urlHash: String get() = TileCatalog.overlayUrlHash(tileUrl)
        val cacheKey: String get() = TileCatalog.overlaySource(providerId, tileUrl)
        val zoomRange: IntRange get() = minZoom..maxZoom
    }

    fun bufferKm(settings: AppSettings, catalog: SportProfileCatalog): Int =
        catalog.profiles.maxOfOrNull { settings.offlineBufferKmFor(it) }
            ?: catalog.default.offline.bufferDefaultKm

    /** Union of all profiles' core zoom ranges, so offline caches stay usable after profile switches. */
    fun coreZoomRanges(catalog: SportProfileCatalog): Map<String, IntRange> {
        val out = LinkedHashMap<String, IntRange>()
        for (profile in catalog.profiles) {
            for ((source, range) in profile.offline.coreZoomRanges) {
                val existing = out[source]
                out[source] = if (existing == null) range else
                    minOf(existing.first, range.first)..maxOf(existing.last, range.last)
            }
        }
        return out.ifEmpty { TileCatalog.offlineZoomRanges }
    }

    /** Union of profile size estimates (first profile wins per source after taking max). */
    fun estimatedTileBytes(catalog: SportProfileCatalog): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (profile in catalog.profiles) {
            for ((source, bytes) in profile.offline.estimatedTileBytes) {
                out[source] = maxOf(out[source] ?: 0, bytes)
            }
        }
        return out.ifEmpty { TileCatalog.estimatedTileBytes }
    }

    fun estimatedOverlayBytes(catalog: SportProfileCatalog): Int =
        catalog.profiles.maxOfOrNull { it.offline.estimatedOverlayBytes } ?: 25_000

    fun overlaySources(settings: AppSettings, catalog: SportProfileCatalog): List<OverlaySourceRef> =
        catalog.profiles.flatMap { profile ->
            settings.layersFor(profile)
                .filter { it.enabled && it.config is RasterLayerConfig }
                .mapNotNull { layer ->
                    val config = layer.config as RasterLayerConfig
                    if (config.tileUrl.isBlank()) return@mapNotNull null
                    OverlaySourceRef(
                        providerId = heatmapAuthProviderId(config.loginUrl, config.cookieDomain),
                        tileUrl = config.tileUrl,
                        minZoom = config.offlineMinZoom,
                        maxZoom = config.offlineMaxZoom,
                    )
                }
        }.distinct()
}
