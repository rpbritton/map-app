package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.TileFormat
import com.rpbritton.mapapp.core.model.YamlMap
import com.rpbritton.mapapp.core.model.isValidTileUrlTemplate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Raster overlay backed by an inline [tileUrl] template. [loginUrl]/[cookieDomain] are optional
 * auth settings; the app deduplicates equal auth settings into one shared WebView session.
 */
@Serializable
@SerialName("heatmap")
data class HeatmapLayerConfig(
    val tileUrl: String = "",
    val urlKey: String = "default",
    val opacity: Double = 0.62,
    val loginUrl: String? = null,
    val cookieDomain: String? = null,
    val tileFormat: TileFormat = TileFormat.PNG,
    /** Key of a profile `heatmap_presets` entry; null uses the profile's first preset. */
    val colorPreset: String? = null,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.HEATMAP
}

object HeatmapLayerType : MapLayerType {
    override val kind = MapLayerKind.HEATMAP
    override val defaultTitle = "Heatmap"

    val URL_KEY_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,31}")
    val COOKIE_DOMAIN_PATTERN = Regex("\\.?[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?")

    override fun parse(id: String, settings: YamlMap): HeatmapLayerConfig {
        val tileUrl = settings.str("tile_url")
        require(isValidTileUrlTemplate(tileUrl)) {
            "Heatmap layer '$id' tile_url must be http(s):// or demo:// with {z}, {x} and {y}"
        }
        val urlKey = settings.str("url_key")
        require(URL_KEY_PATTERN.matches(urlKey)) {
            "Heatmap layer '$id' url_key '$urlKey' must be 1-32 letters, digits, '.', '_' or '-'"
        }
        val loginUrl = settings.optStr("login_url")
        require(loginUrl == null || loginUrl.startsWith("http://") || loginUrl.startsWith("https://")) {
            "Heatmap layer '$id' login_url must start with http:// or https://"
        }
        val cookieDomain = settings.optStr("cookie_domain")
        require(cookieDomain == null || COOKIE_DOMAIN_PATTERN.matches(cookieDomain)) {
            "Heatmap layer '$id' cookie_domain '$cookieDomain' is not a valid host"
        }
        val tileFormat = when (val format = (settings.optStr("tile_format") ?: "png").lowercase()) {
            "png" -> TileFormat.PNG
            "mvt" -> TileFormat.MVT
            else -> error("Heatmap layer '$id' has unknown tile_format '$format'")
        }
        return HeatmapLayerConfig(
            tileUrl = tileUrl,
            urlKey = urlKey,
            opacity = (settings.optNumber("opacity") ?: 0.62).toDouble(),
            loginUrl = loginUrl,
            cookieDomain = cookieDomain,
            tileFormat = tileFormat,
            colorPreset = settings.optStr("color_preset"),
        )
    }

    override fun validate(id: String, config: MapLayerConfig) {
        val heatmap = config as HeatmapLayerConfig
        require(heatmap.opacity in 0.0..1.0) { "Heatmap layer '$id' opacity must be between 0 and 1" }
    }

    override fun defaultConfig(profile: SportProfile): HeatmapLayerConfig =
        HeatmapLayerConfig(tileUrl = "", urlKey = "default")

    override fun subtitle(config: MapLayerConfig): String {
        val heatmap = config as HeatmapLayerConfig
        return "Heatmap · ${heatmap.urlKey}"
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val heatmap = config as HeatmapLayerConfig
        return buildMap {
            put("tile_url", heatmap.tileUrl)
            put("url_key", heatmap.urlKey)
            put("opacity", heatmap.opacity)
            heatmap.loginUrl?.let { put("login_url", it) }
            heatmap.cookieDomain?.let { put("cookie_domain", it) }
            if (heatmap.tileFormat != TileFormat.PNG) put("tile_format", heatmap.tileFormat.name.lowercase())
            heatmap.colorPreset?.let { put("color_preset", it) }
        }
    }
}
