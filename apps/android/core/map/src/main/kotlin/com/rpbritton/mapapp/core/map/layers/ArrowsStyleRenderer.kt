package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonObject

/** Direction chevrons for a one-way vector attribute in the overlay band. */
object ArrowsStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.ARROWS

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val arrows = config as ArrowsLayerConfig
        val template = context.templates["trail-direction-arrows"] ?: return
        val icon = context.customChevron(both = false, arrows.color, arrows.outlineColor)
        val layerJson = context.rewriteLayer(
            template,
            "${layer.id}-trail-direction-arrows",
            newSource = "basemap",
            filter = filterFor(arrows.attribute),
        ) { obj ->
            val updated = obj + ("source-layer" to JsonPrimitive("transportation"))
            val layout = LinkedHashMap<String, JsonElement>(updated["layout"]?.jsonObject.orEmpty())
            arrows.spacingPx?.let { layout["symbol-spacing"] = JsonPrimitive(it) }
            layout["icon-image"] = JsonPrimitive(icon)
            layout["icon-size"]?.let {
                layout["icon-size"] = MapStyleJson.scaleZoomInterpolate(it, arrows.iconSizeScale)
            }
            layout["icon-rotate"] = rotateFor(arrows.attribute)
            val withLayout = JsonObject(updated + ("layout" to JsonObject(layout)))
            val paint = LinkedHashMap<String, JsonElement>(withLayout["paint"]?.jsonObject.orEmpty())
            paint["icon-opacity"] = JsonPrimitive(arrows.opacity.coerceIn(0.0, 1.0))
            JsonObject(withLayout + ("paint" to JsonObject(paint)))
        }
        context.overlayLayers += layerJson
    }

    private fun value(attribute: String): JsonArray = buildJsonArray {
        add(JsonPrimitive("get"))
        add(JsonPrimitive(attribute))
    }

    private fun filterFor(attribute: String): JsonElement = buildJsonArray {
        add(JsonPrimitive("all"))
        add(buildJsonArray {
            add(JsonPrimitive("=="))
            add(buildJsonArray { add(JsonPrimitive("geometry-type")) })
            add(JsonPrimitive("LineString"))
        })
        add(buildJsonArray {
            add(JsonPrimitive("match"))
            add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("class")) })
            add(JsonPrimitive("path"))
            add(JsonPrimitive(true))
            add(JsonPrimitive("track"))
            add(JsonPrimitive(true))
            add(JsonPrimitive(false))
        })
        add(buildJsonArray {
            add(JsonPrimitive("has"))
            add(JsonPrimitive(attribute))
        })
    }

    private fun rotateFor(attribute: String): JsonElement = buildJsonArray {
        add(JsonPrimitive("case"))
        add(buildJsonArray {
            add(JsonPrimitive("=="))
            add(value(attribute))
            add(JsonPrimitive(-1))
        })
        add(JsonPrimitive(180))
        add(JsonPrimitive(0))
    }
}
