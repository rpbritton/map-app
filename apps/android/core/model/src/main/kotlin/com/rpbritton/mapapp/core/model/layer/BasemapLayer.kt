package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * OpenMapTiles-compatible basemap: land, water, roads, terrain, contours and map labels.
 *
 * The source URL/attribution lives in the profile `map:` block (`basemap_url`, `basemap_attribution`),
 * so the same renderer can display OpenFreeMap, a self-hosted OpenMapTiles server or imported
 * basemap MBTiles. Trail/POI overlays use the separate `osm` source.
 */
@Serializable
@SerialName("basemap")
data class BasemapLayerConfig(
    val hillshade: Boolean = true,
    val contours: Boolean = true,
    val labels: Boolean = true,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.BASEMAP
}

object BasemapLayerType : MapLayerType {
    override val kind = MapLayerKind.BASEMAP
    override val defaultTitle = "OpenFreeMap"

    override fun parse(id: String, settings: YamlMap): BasemapLayerConfig = BasemapLayerConfig(
        hillshade = settings.optBool("hillshade") ?: true,
        contours = settings.optBool("contours") ?: true,
        labels = settings.optBool("labels") ?: true,
    )

    override fun defaultConfig(profile: SportProfile): BasemapLayerConfig = BasemapLayerConfig()

    override fun subtitle(config: MapLayerConfig): String = "OpenMapTiles basemap"

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val basemap = config as BasemapLayerConfig
        return mapOf(
            "hillshade" to basemap.hillshade,
            "contours" to basemap.contours,
            "labels" to basemap.labels,
        )
    }
}
