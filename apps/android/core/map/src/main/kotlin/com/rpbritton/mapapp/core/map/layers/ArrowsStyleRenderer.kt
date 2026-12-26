package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** OSM one-way direction chevrons in the overlay band. */
object ArrowsStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.ARROWS

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val arrows = config as ArrowsLayerConfig
        val template = context.templates["trail-direction-arrows"] ?: return
        val layerJson = context.rewriteLayer(template, "${layer.id}-trail-direction-arrows") { obj ->
            var updated = obj
            arrows.spacingPx?.let { spacing ->
                val layout = updated["layout"]?.jsonObject ?: JsonObject(emptyMap())
                updated = JsonObject(updated + ("layout" to JsonObject(layout + ("symbol-spacing" to JsonPrimitive(spacing)))))
            }
            val paint = updated["paint"]?.jsonObject ?: JsonObject(emptyMap())
            JsonObject(updated + ("paint" to JsonObject(paint + ("icon-opacity" to JsonPrimitive(arrows.opacity.coerceIn(0.0, 1.0))))))
        }
        context.overlayLayers += layerJson
    }
}
