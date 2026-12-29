package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.RasterColorPreset
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.YamlMap
import com.rpbritton.mapapp.core.model.hostOfUrlTemplate
import com.rpbritton.mapapp.core.model.isValidTileUrlTemplate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Generic XYZ raster overlay (PNG/JPEG/MVT) with optional cookie-auth page and color filters.
 * Zoom ranges, tile size and offline caching are layer settings too, so any tile service works.
 * Cache identity is derived from [tileUrl], so no URL key is needed.
 */
@Serializable
@SerialName("raster")
data class RasterLayerConfig(
    val tileUrl: String = "",
    val opacity: Double = 0.62,
    val loginUrl: String? = null,
    val cookieDomain: String? = null,
    val tileFormat: TileFormat = TileFormat.PNG,
    /** Key of a profile `raster_presets` entry; null uses the profile's first preset. */
    val colorPreset: String? = null,
    val minZoom: Int = 10,
    val maxZoom: Int = 15,
    val tileSize: Int = 256,
    val offlineMinZoom: Int = 11,
    val offlineMaxZoom: Int = 15,
    /** Minimum delay between authenticated requests in the shared session. */
    val requestIntervalMs: Long = 80,
    /** Additional/override HTTP request headers for this layer's session. */
    val requestHeaders: Map<String, String> = emptyMap(),
    /** Values substituted for `{name}` placeholders in [tileUrl] besides `{z}/{x}/{y}`. */
    val urlVariables: Map<String, String> = emptyMap(),
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.RASTER
}

/** Resolves a raster layer's color preset, falling back to the profile's first preset. */
fun SportProfile.rasterPresetFor(config: RasterLayerConfig): RasterColorPreset? {
    val presetKey = config.colorPreset ?: rasterPresets.firstOrNull()?.key
    return rasterPresets.firstOrNull { it.key == presetKey } ?: rasterPresets.firstOrNull()
}

object RasterLayerType : MapLayerType {
    override val kind = MapLayerKind.RASTER
    override val defaultTitle = "Raster tiles"

    val COOKIE_DOMAIN_PATTERN = Regex("\\.?[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?")

    override fun parse(id: String, settings: YamlMap): RasterLayerConfig {
        val tileUrl = settings.str("tile_url")
        require(isValidTileUrlTemplate(tileUrl)) {
            "Raster layer '$id' tile_url must be http(s):// with {z}, {x} and {y}"
        }
        val loginUrl = settings.optStr("login_url")
        require(loginUrl == null || loginUrl.startsWith("http://") || loginUrl.startsWith("https://")) {
            "Raster layer '$id' login_url must start with http:// or https://"
        }
        val cookieDomain = settings.optStr("cookie_domain")
        require(cookieDomain == null || COOKIE_DOMAIN_PATTERN.matches(cookieDomain)) {
            "Raster layer '$id' cookie_domain '$cookieDomain' is not a valid host"
        }
        val tileFormat = when (val format = (settings.optStr("tile_format") ?: "png").lowercase()) {
            "png" -> TileFormat.PNG
            "mvt" -> TileFormat.MVT
            else -> error("Raster layer '$id' has unknown tile_format '$format'")
        }
        return RasterLayerConfig(
            tileUrl = tileUrl,
            opacity = (settings.optNumber("opacity") ?: 0.62).toDouble(),
            loginUrl = loginUrl,
            cookieDomain = cookieDomain,
            tileFormat = tileFormat,
            colorPreset = settings.optStr("color_preset"),
            minZoom = settings.optNumber("min_zoom")?.toInt() ?: 10,
            maxZoom = settings.optNumber("max_zoom")?.toInt() ?: 15,
            tileSize = settings.optNumber("tile_size")?.toInt() ?: 256,
            offlineMinZoom = settings.optNumber("offline_min_zoom")?.toInt() ?: 11,
            offlineMaxZoom = settings.optNumber("offline_max_zoom")?.toInt() ?: 15,
            requestIntervalMs = settings.optNumber("request_interval_ms")?.toLong() ?: 80L,
            requestHeaders = settings.optMap("request_headers").raw.entries.associate { (key, value) ->
                key.trim() to (value?.toString()?.trim().orEmpty())
            }.filter { (key, value) -> key.isNotEmpty() && value.isNotEmpty() },
            urlVariables = settings.optMap("url_variables").raw.entries.associate { (key, value) ->
                key.trim() to (value?.toString()?.trim().orEmpty())
            }.filterKeys { it.isNotEmpty() },
        )
    }

    override fun validate(id: String, config: MapLayerConfig) {
        val raster = config as RasterLayerConfig
        require(raster.opacity in 0.0..1.0) { "Raster layer '$id' opacity must be between 0 and 1" }
        require(raster.minZoom in 0..22 && raster.maxZoom in 0..22 && raster.minZoom <= raster.maxZoom) {
            "Raster layer '$id' min_zoom/max_zoom must be 0..22 with min <= max"
        }
        require(raster.tileSize in setOf(256, 512)) { "Raster layer '$id' tile_size must be 256 or 512" }
        require(raster.offlineMinZoom in 0..22 && raster.offlineMaxZoom in 0..22 && raster.offlineMinZoom <= raster.offlineMaxZoom) {
            "Raster layer '$id' offline_min_zoom/offline_max_zoom must be 0..22 with min <= max"
        }
        require(raster.requestIntervalMs >= 0) { "Raster layer '$id' request_interval_ms must be non-negative" }
        raster.requestHeaders.forEach { (key, value) ->
            require(key.isNotBlank() && value.isNotBlank() && '\n' !in key && '\r' !in key && '\n' !in value && '\r' !in value) {
                "Raster layer '$id' request_headers must contain non-blank single-line values"
            }
        }
        raster.urlVariables.forEach { (key, _) ->
            require(key.matches(Regex("[A-Za-z][A-Za-z0-9_]*"))) {
                "Raster layer '$id' url_variables key '$key' must be an identifier"
            }
        }
    }

    override fun defaultConfig(profile: SportProfile): RasterLayerConfig = RasterLayerConfig()

    override fun subtitle(config: MapLayerConfig): String {
        val raster = config as RasterLayerConfig
        if (raster.tileUrl.isBlank()) return "Raster tiles"
        val missing = raster.missingUrlVariables()
        return if (missing.isNotEmpty()) {
            "Tiles · set ${missing.joinToString()}"
        } else {
            "Tiles · ${hostOfUrlTemplate(raster.tileUrl)}"
        }
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val raster = config as RasterLayerConfig
        return buildMap {
            put("tile_url", raster.tileUrl)
            put("opacity", raster.opacity)
            raster.loginUrl?.let { put("login_url", it) }
            raster.cookieDomain?.let { put("cookie_domain", it) }
            if (raster.tileFormat != TileFormat.PNG) put("tile_format", raster.tileFormat.name.lowercase())
            raster.colorPreset?.let { put("color_preset", it) }
            if (raster.minZoom != 10) put("min_zoom", raster.minZoom)
            if (raster.maxZoom != 15) put("max_zoom", raster.maxZoom)
            if (raster.tileSize != 256) put("tile_size", raster.tileSize)
            if (raster.offlineMinZoom != 11) put("offline_min_zoom", raster.offlineMinZoom)
            if (raster.offlineMaxZoom != 15) put("offline_max_zoom", raster.offlineMaxZoom)
            if (raster.requestIntervalMs != 80L) put("request_interval_ms", raster.requestIntervalMs)
            if (raster.requestHeaders.isNotEmpty()) put("request_headers", raster.requestHeaders)
            if (raster.urlVariables.isNotEmpty()) put("url_variables", raster.urlVariables)
        }
    }
}

/** Substitutes configured `{name}` placeholders while leaving `{z}/{x}/{y}` for the tile fetcher. */
fun RasterLayerConfig.resolvedTileUrl(): String {
    var url = tileUrl
    for ((key, value) in urlVariables) {
        if (value.isNotEmpty()) url = url.replace("{$key}", value)
    }
    return url
}

/** URL variable names that still need a non-blank value before the layer can load tiles. */
fun RasterLayerConfig.missingUrlVariables(): List<String> =
    urlVariables.filterValues { it.isBlank() }.keys.toList()
