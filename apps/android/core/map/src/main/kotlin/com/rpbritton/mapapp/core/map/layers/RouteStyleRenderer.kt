package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.map.MapLayerIds
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
            val updated = JsonObject(paint + ("line-opacity" to JsonPrimitive(route.opacity.coerceIn(0.0, 1.0))))
            JsonObject(obj + ("paint" to updated))
        }
        context.routeRendered = true
        context.routeShowArrows = route.showArrows
    }
}
