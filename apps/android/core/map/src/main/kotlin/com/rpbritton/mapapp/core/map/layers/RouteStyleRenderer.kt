package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.map.MapLayerIds
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonObject

/** Route highlight at its configurable stack position; arrows stay in the overlay band. */
object RouteStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.ROUTE

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val route = config as RouteLayerConfig
        val template = context.templates[MapLayerIds.ROUTE_LINE] ?: return
        context.ensureSelectedTrailHighlight()
        context.dataLayers += context.rewriteLayer(template, MapLayerIds.ROUTE_LINE) { obj ->
            val paint = obj["paint"]?.jsonObject ?: JsonObject(emptyMap())
            val updated = LinkedHashMap<String, JsonElement>(paint)
            updated["line-color"] = JsonPrimitive(route.color)
            updated["line-width"] = MapStyleJson.scaleZoomInterpolate(
                paint["line-width"] ?: defaultWidth(),
                route.widthScale,
            )
            updated["line-opacity"] = selectedOpacityExpression(
                selected = route.opacity.coerceIn(0.0, 1.0),
                dimmed = route.dimmedOpacity.coerceIn(0.0, 1.0),
            )
            JsonObject(obj + ("paint" to JsonObject(updated)))
        }
        context.routeRendered = true
        context.routeArrowLayer = if (route.showArrows) buildArrows(context, route) else null
    }

    private fun selectedOpacityExpression(selected: Double, dimmed: Double): JsonElement = buildJsonArray {
        add(JsonPrimitive("case"))
        add(selectedCheck())
        add(JsonPrimitive(selected))
        add(buildJsonArray {
            add(JsonPrimitive("=="))
            add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("offline")) })
            add(JsonPrimitive(1))
        })
        add(JsonPrimitive(selected))
        add(JsonPrimitive(dimmed))
    }

    private fun selectedCheck(): JsonElement = buildJsonArray {
        add(JsonPrimitive("=="))
        add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("selected")) })
        add(JsonPrimitive(1))
    }

    private fun defaultWidth(): JsonElement = buildJsonArray {
        add(JsonPrimitive("interpolate"))
        add(buildJsonArray { add(JsonPrimitive("linear")) })
        add(buildJsonArray { add(JsonPrimitive("zoom")) })
        add(JsonPrimitive(10)); add(JsonPrimitive(4.8))
        add(JsonPrimitive(13)); add(JsonPrimitive(6.8))
        add(JsonPrimitive(16)); add(JsonPrimitive(9.0))
    }

    private fun buildArrows(context: LayerStyleContext, route: RouteLayerConfig): JsonElement? {
        val template = context.templates[MapLayerIds.ROUTE_ARROWS] ?: return null
        val icon = context.customChevron(both = false, route.arrowColor, route.arrowOutlineColor)
        return context.rewriteLayer(template, MapLayerIds.ROUTE_ARROWS) { obj ->
            var updated = obj
            val layout = LinkedHashMap<String, JsonElement>(updated["layout"]?.jsonObject.orEmpty())
            layout["symbol-spacing"] = JsonPrimitive(route.arrowSpacingPx)
            layout["icon-image"] = JsonPrimitive(icon)
            layout["icon-size"] = MapStyleJson.scaleZoomInterpolate(
                layout["icon-size"] ?: JsonPrimitive(0.6),
                route.arrowSizeScale,
            )
            updated = JsonObject(updated + ("layout" to JsonObject(layout)))
            val paint = LinkedHashMap<String, JsonElement>(updated["paint"]?.jsonObject.orEmpty())
            paint["icon-opacity"] = JsonPrimitive(route.arrowOpacity.coerceIn(0.0, 1.0))
            JsonObject(updated + ("paint" to JsonObject(paint)))
        }
    }
}
