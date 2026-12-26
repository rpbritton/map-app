package com.rpbritton.mapapp.core.model

import java.security.MessageDigest

/** Lifecycle of a route's offline corridor. */
enum class OfflineState(val label: String) {
    NONE("Online only"),
    QUEUED("Waiting to download"),
    DOWNLOADING("Caching corridor"),
    READY("Available offline"),
    FAILED("Download failed"),
}

/** Offline zoom ranges and source ids, shared by the downloader, estimator and UI. */
object TileCatalog {
    /** OpenMapTiles-compatible basemap (OpenFreeMap by default). */
    const val SOURCE_BASEMAP = "basemap"

    /** Custom OSM overlay pack supplying trail, POI and water_point layers. */
    const val SOURCE_OSM = "osm"
    const val SOURCE_TERRAIN = "dem"
    const val SOURCE_CONTOURS = "contours"
    const val SOURCE_OVERLAY_PREFIX = "overlay"
    const val DIRECT_PROVIDER = "direct"

    /**
     * Cache key for an inline raster tile source. The URL hash is derived from the full tile URL,
     * so equal URLs share cached tiles regardless of layer name and distinct URLs never collide.
     */
    fun overlaySource(providerId: String?, tileUrl: String): String =
        overlaySourceKey(providerId ?: DIRECT_PROVIDER, overlayUrlHash(tileUrl))

    fun overlaySourceKey(providerId: String, urlHash: String): String =
        "$SOURCE_OVERLAY_PREFIX:$providerId:$urlHash"

    /** Path under `/tiles/overlay/` used in the compiled MapLibre style. */
    fun overlayTilePath(providerId: String?, tileUrl: String): String =
        "${providerId ?: DIRECT_PROVIDER}/${overlayUrlHash(tileUrl)}"

    fun overlayUrlHash(tileUrl: String): String = urlHash(tileUrl)

    fun urlHash(tileUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(tileUrl.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        val out = StringBuilder(12)
        for (i in 0 until 6) {
            val value = digest[i].toInt() and 0xff
            out.append(hex[value ushr 4]).append(hex[value and 0x0f])
        }
        return out.toString()
    }

    fun isOverlay(source: String): Boolean = source.startsWith("$SOURCE_OVERLAY_PREFIX:")

    /** Sources always cached for a corridor (extra sources such as overlay are additive). */
    val coreSources: List<String> = listOf(SOURCE_BASEMAP, SOURCE_OSM, SOURCE_TERRAIN, SOURCE_CONTOURS)

    /** Zoom ranges fetched when a route is toggled offline. */
    val offlineZoomRanges: Map<String, IntRange> = mapOf(
        SOURCE_BASEMAP to 10..14,
        SOURCE_OSM to 10..15,
        SOURCE_TERRAIN to 9..13,
        SOURCE_CONTOURS to 11..14,
    )

    /** Typical bytes per tile used only for the pre-download size estimate. */
    val estimatedTileBytes: Map<String, Int> = mapOf(
        SOURCE_BASEMAP to 7_500,
        SOURCE_OSM to 7_500,
        SOURCE_TERRAIN to 140_000,
        SOURCE_CONTOURS to 35_000,
    )

    const val DEFAULT_ESTIMATE_BYTES_PER_TILE = 16_000
}

data class OfflineSourceRange(val source: String, val minZoom: Int, val maxZoom: Int)

/** What will be cached for a route: buffered bounds + per-source zoom ranges. */
data class OfflineSpec(
    val bounds: GeoBounds,
    val bufferKm: Double,
    val ranges: List<OfflineSourceRange>,
)

/** Result of a finished or cancelled offline download. */
sealed interface OfflineDownloadResult {
    data class Completed(val downloaded: Int, val skipped: Int, val bytes: Long, val totalTiles: Int) : OfflineDownloadResult
    data class AuthRequired(val source: String, val detail: String) : OfflineDownloadResult
    data class Failed(val message: String, val cause: Throwable? = null) : OfflineDownloadResult
}
