package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Translucent segment lines plus line-placed chevrons at the layer's stack position. */
object SegmentsStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.SEGMENTS

    private const val LINE_OPACITY_FACTOR = 0.55

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val segments = config as SegmentsLayerConfig
        val opacity = segments.opacity.coerceIn(0.0, 1.0)
        context.templates["segments-line"]?.let { template ->
            context.dataLayers += context.rewriteLayer(template, "${layer.id}-line") { obj ->
                val paint = obj["paint"]?.jsonObject ?: JsonObject(emptyMap())
                val updated = JsonObject(paint + ("line-opacity" to JsonPrimitive(opacity * LINE_OPACITY_FACTOR)))
                JsonObject(obj + ("paint" to updated))
            }
        }
        context.templates["segments-chevrons"]?.let { template ->
            context.dataLayers += context.rewriteLayer(template, "${layer.id}-chevrons") { obj ->
                var updated = obj
                segments.spacingPx?.let { spacing ->
                    val layout = updated["layout"]?.jsonObject ?: JsonObject(emptyMap())
                    updated = JsonObject(updated + ("layout" to JsonObject(layout + ("symbol-spacing" to JsonPrimitive(spacing)))))
                }
                val paint = updated["paint"]?.jsonObject ?: JsonObject(emptyMap())
                JsonObject(updated + ("paint" to JsonObject(paint + ("icon-opacity" to JsonPrimitive(opacity)))))
            }
        }
    }
}
