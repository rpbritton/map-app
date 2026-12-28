package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind

/** OpenMapTiles-compatible basemap: underlay pieces and label pieces are emitted at their own style bands. */
object BasemapStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.BASEMAP

    private val UNDERLAY = listOf(
        "land-wood", "land-open", "land-urban",
        "water-poly", "waterway-line", "building-fill", "building-3d", "road-casing", "road-line",
    )
    private val LABELS = listOf("road-labels", "place-labels", "place-labels-minor", "peak-dots", "peak-labels")

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val basemap = config as BasemapLayerConfig
        if (basemap.hillshade) {
            context.templates["hillshade"]?.let { context.dataLayers += context.rename(it, "${layer.id}-hillshade") }
        }
        for (id in UNDERLAY) {
            context.templates[id]?.let { context.dataLayers += context.rename(it, "${layer.id}-$id") }
        }
        if (basemap.labels) {
            for (id in LABELS) {
                context.templates[id]?.let { context.baseLabels += context.rename(it, "${layer.id}-$id") }
            }
        }
    }
}
