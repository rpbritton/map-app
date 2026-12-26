package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.BasemapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind

/** OpenMapTiles-compatible basemap: underlay pieces and label pieces are emitted at their own style bands. */
object BasemapStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.BASEMAP

    private val UNDERLAY = listOf(
        "hillshade", "land-wood", "land-open", "land-urban", "contours-raster",
        "water-poly", "waterway-line", "building-fill", "road-casing", "road-line",
    )
    private val LABELS = listOf("road-labels", "place-labels", "place-labels-minor", "peak-dots", "peak-labels")

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val basemap = config as BasemapLayerConfig
        for (id in UNDERLAY) {
            val enabled = when (id) {
                "hillshade" -> basemap.hillshade
                "contours-raster" -> basemap.contours
                else -> true
            }
            if (!enabled) continue
            context.templates[id]?.let { context.dataLayers += context.rename(it, "${layer.id}-$id") }
        }
        if (basemap.labels) {
            for (id in LABELS) {
                context.templates[id]?.let { context.baseLabels += context.rename(it, "${layer.id}-$id") }
            }
        }
    }
}
