package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Composite topo basemap: land, water, roads, terrain, contours and map labels. */
@Serializable
@SerialName("topo")
data class TopoLayerConfig(
    val hillshade: Boolean = true,
    val contours: Boolean = true,
    val labels: Boolean = true,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.TOPO
}

object TopoLayerType : MapLayerType {
    override val kind = MapLayerKind.TOPO
    override val defaultTitle = "Topo map"

    override fun parse(id: String, settings: YamlMap): TopoLayerConfig = TopoLayerConfig(
        hillshade = settings.optBool("hillshade") ?: true,
        contours = settings.optBool("contours") ?: true,
        labels = settings.optBool("labels") ?: true,
    )

    override fun defaultConfig(profile: SportProfile): TopoLayerConfig = TopoLayerConfig()

    override fun subtitle(config: MapLayerConfig): String = "Basemap"

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val topo = config as TopoLayerConfig
        return mapOf(
            "hillshade" to topo.hillshade,
            "contours" to topo.contours,
            "labels" to topo.labels,
        )
    }
}
