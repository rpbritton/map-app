package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.map.MapIconNames
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonObject

/** POI symbols and labels, including generated colour-specific marker icons. */
object PoiStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.POIS

    private val WATER_KINDS = listOf("drinking_water", "spring", "tap", "water_point")
    private val GENERIC_ICON_BASE = mapOf(
        "parking" to MapIconNames.PARKING,
        "picnic" to MapIconNames.PICNIC,
        "shelter" to MapIconNames.SHELTER,
        "hut" to MapIconNames.SHELTER,
        "viewpoint" to MapIconNames.VIEWPOINT,
        "camp" to MapIconNames.CAMP,
        "bike_repair" to MapIconNames.BIKE,
    )

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val poi = config as PoiLayerConfig
        val requested = poi.categories.toSet()
        val waterKinds = if (PoiLayerConfig.CATEGORY_WATER in requested) {
            WATER_KINDS
        } else {
            WATER_KINDS.filter { it in requested }
        }
        val genericKinds = requested.filter { it != PoiLayerConfig.CATEGORY_WATER && it !in WATER_KINDS }

        if (waterKinds.isNotEmpty()) renderWater(context, layer.id, poi, waterKinds)
        if (genericKinds.isNotEmpty()) renderGeneric(context, layer.id, poi, genericKinds)
    }

    private fun renderWater(context: LayerStyleContext, layerId: String, poi: PoiLayerConfig, waterKinds: List<String>) {
        val waterColor = poi.colorFor(PoiLayerConfig.CATEGORY_WATER)
        val waterIcon = context.customIcon(PoiLayerConfig.CATEGORY_WATER, MapIconNames.WATER, waterColor)
        val nonSpring = waterKinds - "spring"
        if (nonSpring.isNotEmpty()) {
            context.templates["water-markers"]?.let { template ->
                val filter = if (nonSpring.size == WATER_KINDS.count { it != "spring" }) {
                    notSpring()
                } else {
                    allOf(notSpring(), anyKindIs(nonSpring))
                }
                context.markerLayers += context.rewriteLayer(template, "$layerId-water-markers", filter = filter) { obj ->
                    replaceIcon(obj, waterIcon)
                }
            }
        }
        if ("spring" in waterKinds) {
            context.templates["spring-markers"]?.let { template ->
                val filter = buildJsonArray {
                    add(JsonPrimitive("=="))
                    add(kindGet())
                    add(JsonPrimitive("spring"))
                }
                val springIcon = context.customIcon("spring", MapIconNames.SPRING, waterColor)
                context.markerLayers += context.rewriteLayer(template, "$layerId-spring-markers", filter = filter) { obj ->
                    replaceIcon(obj, springIcon)
                }
            }
        }
        if (poi.showLabels) {
            context.templates["water-labels"]?.let { template ->
                val filter = if (waterKinds.size == WATER_KINDS.size) {
                    template["filter"]
                } else {
                    allOf(
                        buildJsonArray { add(JsonPrimitive("has")); add(JsonPrimitive("name")) },
                        anyKindIs(waterKinds),
                    )
                }
                context.markerLayers += context.rewriteLayer(template, "$layerId-water-labels", filter = filter)
            }
        }
    }

    private fun renderGeneric(context: LayerStyleContext, layerId: String, poi: PoiLayerConfig, genericKinds: List<String>) {
        val iconExpression = buildJsonArray {
            add(JsonPrimitive("match"))
            add(kindGet())
            for (kind in PoiLayerConfig.GENERIC_CATEGORIES) {
                val base = GENERIC_ICON_BASE[kind] ?: MapIconNames.POI
                add(JsonPrimitive(kind))
                add(JsonPrimitive(context.customIcon(kind, base, poi.colorFor(kind))))
            }
            add(JsonPrimitive(MapIconNames.POI))
        }
        context.templates["poi-markers"]?.let { template ->
            context.markerLayers += context.rewriteLayer(template, "$layerId-poi-markers", filter = anyKindIs(genericKinds)) { obj ->
                val layout = obj["layout"]?.jsonObject ?: JsonObject(emptyMap())
                JsonObject(obj + ("layout" to JsonObject(layout + ("icon-image" to iconExpression))))
            }
        }
        if (poi.showLabels) {
            context.templates["poi-labels"]?.let { template ->
                val filter = allOf(
                    buildJsonArray { add(JsonPrimitive("has")); add(JsonPrimitive("name")) },
                    buildJsonArray {
                        add(JsonPrimitive("!="))
                        add(kindGet())
                        add(JsonPrimitive("parking"))
                    },
                    anyKindIs(genericKinds),
                )
                context.markerLayers += context.rewriteLayer(template, "$layerId-poi-labels", filter = filter)
            }
        }
    }

    private fun replaceIcon(layer: JsonObject, icon: String): JsonObject {
        if (icon == MapIconNames.WATER || icon == MapIconNames.SPRING) return layer
        val layout = layer["layout"]?.jsonObject ?: JsonObject(emptyMap())
        return JsonObject(layer + ("layout" to JsonObject(layout + ("icon-image" to JsonPrimitive(icon)))))
    }

    private fun kindGet(): JsonElement = buildJsonArray {
        add(JsonPrimitive("get"))
        add(JsonPrimitive("kind"))
    }

    private fun notSpring(): JsonElement = buildJsonArray {
        add(JsonPrimitive("!="))
        add(kindGet())
        add(JsonPrimitive("spring"))
    }

    private fun anyKindIs(kinds: List<String>): JsonElement = buildJsonArray {
        add(JsonPrimitive("any"))
        for (kind in kinds) {
            add(buildJsonArray {
                add(JsonPrimitive("=="))
                add(kindGet())
                add(JsonPrimitive(kind))
            })
        }
    }

    private fun allOf(vararg conditions: JsonElement?): JsonElement = buildJsonArray {
        add(JsonPrimitive("all"))
        for (condition in conditions) if (condition != null) add(condition)
    }
}
