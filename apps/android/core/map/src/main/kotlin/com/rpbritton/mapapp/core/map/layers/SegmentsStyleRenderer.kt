package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.SegmentsLayerConfig
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonObject

/** Translucent segment lines plus line-placed chevrons at the layer's stack position. */
object SegmentsStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.SEGMENTS

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val segments = config as SegmentsLayerConfig
        val single = context.customChevron(both = false, segments.chevronColor, segments.chevronOutlineColor)
        val both = context.customChevron(both = true, segments.chevronColor, segments.chevronOutlineColor)
        context.templates["segments-line"]?.let { template ->
            context.dataLayers += context.rewriteLayer(template, "${layer.id}-line") { obj ->
                var updated = obj + ("minzoom" to JsonPrimitive(segments.minZoom))
                val paint = LinkedHashMap<String, JsonElement>(obj["paint"]?.jsonObject.orEmpty())
                paint["line-color"] = JsonPrimitive(segments.lineColor)
                paint["line-opacity"] = JsonPrimitive(segments.lineOpacity.coerceIn(0.0, 1.0))
                val width = paint["line-width"]?.let { MapStyleJson.scaleZoomInterpolate(it, segments.widthScale) }
                if (width != null) paint["line-width"] = width
                updated = JsonObject(updated + ("paint" to JsonObject(paint)))
                updated
            }
        }
        context.templates["segments-chevrons"]?.let { template ->
            context.dataLayers += context.rewriteLayer(template, "${layer.id}-chevrons") { obj ->
                var updated = obj + ("minzoom" to JsonPrimitive(segments.minZoom))
                val layout = LinkedHashMap<String, JsonElement>(obj["layout"]?.jsonObject.orEmpty())
                segments.spacingPx?.let { layout["symbol-spacing"] = JsonPrimitive(it) }
                layout["icon-image"] = buildJsonArray {
                    add(JsonPrimitive("case"))
                    add(buildJsonArray {
                        add(JsonPrimitive("=="))
                        add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("bidirectional")) })
                        add(JsonPrimitive(1))
                    })
                    add(JsonPrimitive(both))
                    add(JsonPrimitive(single))
                }
                layout["icon-size"]?.let {
                    layout["icon-size"] = MapStyleJson.scaleZoomInterpolate(it, segments.chevronSizeScale)
                }
                updated = JsonObject(updated + ("layout" to JsonObject(layout)))
                val paint = LinkedHashMap<String, JsonElement>(updated["paint"]?.jsonObject.orEmpty())
                paint["icon-opacity"] = JsonPrimitive(segments.opacity.coerceIn(0.0, 1.0))
                JsonObject(updated + ("paint" to JsonObject(paint)))
            }
        }
    }
}
