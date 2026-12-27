package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.MapThemeConfig
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import com.rpbritton.mapapp.core.model.isValidTileSourceUrl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Trail rendering driven by an asset style fragment and the active (auto) difficulty mapping.
 *
 * `tile_url` is the vector source (TileJSON or XYZ template) with `highways` source-layer carrying
 * OSM trail tags (`highway`, `name`, `mtb:scale`, `mtb:scale:imba`, `sac_scale`). It defaults to
 * OSM US Sourdough; the basemap stays on its own source.
 */
@Serializable
@SerialName("trails")
data class TrailsLayerConfig(
    val styleAsset: String,
    val showLabels: Boolean = true,
    val tileUrl: String? = null,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.TRAILS
}

object TrailsLayerType : MapLayerType {
    override val kind = MapLayerKind.TRAILS
    override val defaultTitle = "Trails"

    override fun parse(id: String, settings: YamlMap): TrailsLayerConfig = TrailsLayerConfig(
        styleAsset = settings.str("style_asset"),
        showLabels = settings.optBool("show_labels") ?: true,
        tileUrl = settings.optStr("tile_url")?.takeIf { it.isNotBlank() },
    )

    override fun validate(id: String, config: MapLayerConfig) {
        val trails = config as TrailsLayerConfig
        require(trails.styleAsset.isNotBlank()) { "Trail layer '$id' needs a style_asset" }
        trails.tileUrl?.let {
            require(isValidTileSourceUrl(it)) {
                "Trail layer '$id' tile_url must be an http(s) XYZ template or TileJSON URL"
            }
        }
    }

    override fun defaultConfig(profile: SportProfile): TrailsLayerConfig = TrailsLayerConfig(
        styleAsset = profile.layers.firstNotNullOfOrNull { (it.config as? TrailsLayerConfig)?.styleAsset }
            ?: "map_style/profile_mtb.json",
        tileUrl = MapThemeConfig.DEFAULT_TRAILS_URL,
    )

    override fun subtitle(config: MapLayerConfig): String {
        val trails = config as TrailsLayerConfig
        return "Trails · ${trails.styleAsset.substringAfterLast('/').removeSuffix(".json")}"
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val trails = config as TrailsLayerConfig
        return buildMap {
            put("style_asset", trails.styleAsset)
            put("show_labels", trails.showLabels)
            trails.tileUrl?.let { put("tile_url", it) }
        }
    }
}
