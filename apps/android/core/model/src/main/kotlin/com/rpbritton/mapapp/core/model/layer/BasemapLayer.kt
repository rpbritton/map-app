package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.MapThemeConfig
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import com.rpbritton.mapapp.core.model.isValidTileSourceUrl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * OpenMapTiles-compatible basemap (OpenFreeMap): land, water, roads, terrain and labels.
 *
 * Reads its source from `tile_url` (XYZ template or TileJSON URL), so any OpenMapTiles host works.
 * Trails, arrows and POIs are also read from this source's `transportation` and `poi` layers.
 */
@Serializable
@SerialName("basemap")
data class BasemapLayerConfig(
    val hillshade: Boolean = true,
    val labels: Boolean = true,
    val tileUrl: String? = null,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.BASEMAP
}

object BasemapLayerType : MapLayerType {
    override val kind = MapLayerKind.BASEMAP
    override val defaultTitle = "OpenFreeMap"

    override fun parse(id: String, settings: YamlMap): BasemapLayerConfig = BasemapLayerConfig(
        hillshade = settings.optBool("hillshade") ?: true,
        labels = settings.optBool("labels") ?: true,
        tileUrl = settings.optStr("tile_url")?.takeIf { it.isNotBlank() },
    )

    override fun validate(id: String, config: MapLayerConfig) {
        val basemap = config as BasemapLayerConfig
        basemap.tileUrl?.let { require(isValidTileSourceUrl(it)) { "Basemap layer '$id' tile_url must be an http(s) XYZ template or TileJSON URL" } }
    }

    override fun defaultConfig(profile: SportProfile): BasemapLayerConfig =
        BasemapLayerConfig(tileUrl = MapThemeConfig.DEFAULT_BASEMAP_URL)

    override fun subtitle(config: MapLayerConfig): String = "OpenMapTiles basemap"

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val basemap = config as BasemapLayerConfig
        return buildMap {
            put("hillshade", basemap.hillshade)
            put("labels", basemap.labels)
            basemap.tileUrl?.let { put("tile_url", it) }
        }
    }
}
