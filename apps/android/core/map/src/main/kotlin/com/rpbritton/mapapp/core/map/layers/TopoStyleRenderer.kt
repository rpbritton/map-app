package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.TopoLayerConfig

/** Composite basemap: underlay pieces and label pieces are emitted at their own style bands. */
object TopoStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.TOPO

    private val UNDERLAY = listOf(
        "hillshade", "land-wood", "land-open", "land-urban", "contours-raster",
        "water-poly", "waterway-line", "building-fill", "road-casing", "road-line",
    )
    private val LABELS = listOf("road-labels", "place-labels", "place-labels-minor", "peak-dots", "peak-labels")

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val topo = config as TopoLayerConfig
        for (id in UNDERLAY) {
            val enabled = when (id) {
                "hillshade" -> topo.hillshade
                "contours-raster" -> topo.contours
                else -> true
            }
            if (!enabled) continue
            context.templates[id]?.let { context.dataLayers += context.rename(it, "${layer.id}-$id") }
        }
        if (topo.labels) {
            for (id in LABELS) {
                context.templates[id]?.let { context.baseLabels += context.rename(it, "${layer.id}-$id") }
            }
        }
    }
}
