package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig

/**
 * Internal shared overlay auth/hints config. Profiles do not declare providers: heatmap layers
 * carry their own auth fields in YAML and the app derives these ids by deduplicating equal
 * login/cookie domains at runtime.
 */
data class OverlayProviderConfig(
    val id: String,
    val name: String,
    /** Optional page opened in a WebView to obtain session cookies. */
    val loginUrl: String? = null,
    /** Optional GeoJSON endpoint returning LineString trail segments with travel direction. */
    val segmentsUrl: String? = null,
    /** Cookie domain used when exporting cookies from the WebView; derived when null. */
    val cookieDomain: String? = null,
    /** Minimum delay between outbound requests in this shared auth session. */
    val minRequestIntervalMs: Long = 80L,
    /** Additional/override request headers for this shared session. */
    val requestHeaders: Map<String, String> = emptyMap(),
)

/** A concrete inline raster tile source registered with [TileCatalog]. */
data class RasterTileSourceSpec(
    val providerId: String?,
    val tileUrl: String,
    val tileFormat: TileFormat = TileFormat.PNG,
    val minRequestIntervalMs: Long = 80L,
    val requestHeaders: Map<String, String> = emptyMap(),
    /** Optional intensity-to-color ramp for grayscale PNG tiles. */
    val gradient: List<RasterColorStop> = emptyList(),
)

/** True when [url] is an absolute HTTP(S) endpoint. */
fun isValidHttpUrl(url: String): Boolean {
    val trimmed = url.trim()
    return (trimmed.startsWith("http://") || trimmed.startsWith("https://")) &&
        trimmed.substringAfter("://").substringBefore('/').isNotBlank()
}

/** True when [template] is a supported XYZ tile template (`http(s)://` or bundled `demo://`). */
fun isValidTileUrlTemplate(template: String): Boolean =
    (template.startsWith("http://") || template.startsWith("https://") || template.startsWith("demo://")) &&
        template.contains("{z}") && template.contains("{x}") && template.contains("{y}")

/** True when [url] is an HTTP(S) XYZ template or a TileJSON document URL. */
fun isValidTileSourceUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!isValidHttpUrl(trimmed)) return false
    if ('{' !in trimmed) return true
    return trimmed.contains("{z}") && trimmed.contains("{x}") && trimmed.contains("{y}")
}

/** Extracts a host from a URL template, tolerating `{z}/{x}/{y}` placeholders. */
fun hostOfUrlTemplate(urlTemplate: String): String {
    val withoutScheme = urlTemplate.substringAfter("://", missingDelimiterValue = urlTemplate)
    val authority = withoutScheme.substringBefore('/').substringAfterLast('@')
    val host = authority.substringBefore(':')
    return host.ifBlank { urlTemplate }
}

/**
 * Cookie domain for a heatmap layer's auth settings: explicit `cookieDomain` wins, otherwise the
 * login URL host. Normalized (lowercase, no leading dot).
 */
fun normalizedCookieDomain(loginUrl: String?, cookieDomain: String?): String? {
    val explicit = cookieDomain?.trim()?.trimStart('.')?.lowercase()?.takeIf { it.isNotEmpty() }
    if (explicit != null) return explicit
    val login = loginUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val host = hostOfUrlTemplate(login).lowercase().trimStart('.')
    return host.takeIf { it.isNotEmpty() && it != login }
}

/**
 * Stable internal id shared by heatmap layers that use the same cookie domain/session. YAML never
 * declares this; layers with identical login/cookie settings automatically share one WebView
 * sign-in and auth state.
 */
fun heatmapAuthProviderId(loginUrl: String?, cookieDomain: String?): String? =
    normalizedCookieDomain(loginUrl, cookieDomain)?.let { domain ->
        "auth-${TileCatalog.urlHash(domain)}"
    }

/** One directed trail segment rendered as a translucent line with chevrons. */
data class TrailSegment(
    val id: String,
    val points: List<LatLng>,
    val name: String? = null,
    /** True when segments exist in both directions along the same trail. */
    val bidirectional: Boolean = false,
) {
    init {
        require(points.size >= 2) { "A trail segment needs at least two points" }
    }

    val bounds: GeoBounds get() = GeoBounds.of(points)

    /** Direction of travel: bearing at the start of the segment. */
    val bearingDegrees: Double get() = initialBearingDegrees(points.first(), points.last())

    companion object {
        fun fromLine(
            id: String,
            points: List<LatLng>,
            name: String? = null,
            bidirectional: Boolean = false,
        ): TrailSegment? =
            if (points.size >= 2) TrailSegment(id, points, name, bidirectional) else null
    }
}

/** Auth state of a configured overlay provider, surfaced in the UI as a Reconnect prompt. */
enum class OverlayAuthState {
    UNCONFIGURED,
    READY,
    NEEDS_RECONNECT,
}

/** Shared auth id for a layer that uses cookie login (raster or segments); null for public layers. */
fun MapLayerInstance.authProviderId(): String? = when (val config = config) {
    is RasterLayerConfig -> heatmapAuthProviderId(config.loginUrl, config.cookieDomain)
    is SegmentsLayerConfig -> heatmapAuthProviderId(config.loginUrl, config.cookieDomain)
    else -> null
}

/** True only when an *enabled* layer in this stack uses an auth session that needs reconnecting. */
fun List<MapLayerInstance>.hasEnabledExpiredAuth(authStates: Map<String, OverlayAuthState>): Boolean =
    any { layer ->
        layer.enabled && layer.authProviderId()?.let { authStates[it] } == OverlayAuthState.NEEDS_RECONNECT
    }
