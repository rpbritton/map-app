package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.map.MapIconNames
import com.rpbritton.mapapp.core.model.PoiCategoryDef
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

/** Generic POI groups: selected categories rendered with one icon, one color and optional labels. */
object PoiStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.POIS

    private val ICON_BASE = mapOf(
        "water" to MapIconNames.WATER,
        "spring" to MapIconNames.SPRING,
        "parking" to MapIconNames.PARKING,
        "picnic" to MapIconNames.PICNIC,
        "shelter" to MapIconNames.SHELTER,
        "hut" to MapIconNames.SHELTER,
        "viewpoint" to MapIconNames.VIEWPOINT,
        "camp" to MapIconNames.CAMP,
        "bike_repair" to MapIconNames.BIKE,
        PoiLayerConfig.ICON_POI to MapIconNames.POI,
    )

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val poi = config as PoiLayerConfig
        val selected = poi.categories.toSet()
        val defs = context.profile.poiCategories.filter { it.key in selected }
        val waterKinds = defs.filter { it.key == PoiLayerConfig.CATEGORY_WATER }.flatMap { it.kinds }.flatMap(::openMapTilesSubclasses).distinct()
        val genericKinds = defs.filterNot { it.key == PoiLayerConfig.CATEGORY_WATER }.flatMap { it.kinds }.flatMap(::openMapTilesSubclasses).distinct()
        val icon = context.customIcon(
            poi.icon,
            ICON_BASE[poi.icon] ?: MapIconNames.POI,
            poi.color,
        )

        if (waterKinds.isNotEmpty()) renderWater(context, layer.id, poi, waterKinds, icon)
        if (genericKinds.isNotEmpty()) renderGeneric(context, layer.id, poi, genericKinds, icon)
    }

    private fun renderWater(
        context: LayerStyleContext,
        layerId: String,
        poi: PoiLayerConfig,
        waterKinds: List<String>,
        icon: String,
    ) {
        context.templates["water-markers"]?.let { template ->
            context.markerLayers += context.rewriteLayer(
                template,
                "$layerId-water-markers",
                filter = anyKindIs(waterKinds),
            ) { obj -> replaceIcon(obj, icon) }
        }
        if (poi.showLabels) {
            context.templates["water-labels"]?.let { template ->
                context.markerLayers += context.rewriteLayer(
                    template,
                    "$layerId-water-labels",
                    filter = allOf(
                        buildJsonArray { add(JsonPrimitive("has")); add(JsonPrimitive("name")) },
                        anyKindIs(waterKinds),
                    ),
                )
            }
        }
    }

    private fun renderGeneric(
        context: LayerStyleContext,
        layerId: String,
        poi: PoiLayerConfig,
        genericKinds: List<String>,
        icon: String,
    ) {
        context.templates["poi-markers"]?.let { template ->
            context.markerLayers += context.rewriteLayer(
                template,
                "$layerId-poi-markers",
                filter = anyKindIs(genericKinds),
            ) { obj -> replaceIcon(obj, icon) }
        }
        if (poi.showLabels) {
            context.templates["poi-labels"]?.let { template ->
                context.markerLayers += context.rewriteLayer(
                    template,
                    "$layerId-poi-labels",
                    filter = allOf(
                        buildJsonArray { add(JsonPrimitive("has")); add(JsonPrimitive("name")) },
                        anyKindIs(genericKinds),
                    ),
                )
            }
        }
    }

    private fun replaceIcon(layer: JsonObject, icon: String): JsonObject {
        val layout = layer["layout"]?.jsonObject ?: JsonObject(emptyMap())
        return JsonObject(layer + ("layout" to JsonObject(layout + ("icon-image" to JsonPrimitive(icon)))))
    }

    private fun fieldGet(field: String): JsonElement = buildJsonArray {
        add(JsonPrimitive("get"))
        add(JsonPrimitive(field))
    }

    private fun openMapTilesSubclasses(kind: String): List<String> = when (kind) {
        "hut" -> listOf("alpine_hut", "wilderness_hut")
        "picnic" -> listOf("picnic_site")
        "camp" -> listOf("camp_site")
        "tap" -> listOf("water_tap")
        "bike_repair" -> listOf("bicycle_repair_station")
        else -> listOf(kind)
    }

    private fun anyKindIs(kinds: List<String>): JsonElement = buildJsonArray {
        add(JsonPrimitive("any"))
        for (kind in kinds) {
            for (field in listOf("subclass", "class")) {
                add(buildJsonArray {
                    add(JsonPrimitive("=="))
                    add(fieldGet(field))
                    add(JsonPrimitive(kind))
                })
            }
        }
    }

    private fun allOf(vararg conditions: JsonElement?): JsonElement = buildJsonArray {
        add(JsonPrimitive("all"))
        for (condition in conditions) if (condition != null) add(condition)
    }
}
