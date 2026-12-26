package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.map.MapIconNames
import com.rpbritton.mapapp.core.map.MapLayerIds
import com.rpbritton.mapapp.core.map.StyleSource
import com.rpbritton.mapapp.core.model.DifficultyMapping
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Shared state while the layer stack is compiled into one MapLibre style. */
class LayerStyleContext(
    val source: StyleSource,
    val templates: Map<String, JsonObject>,
    val sources: LinkedHashMap<String, JsonElement>,
    val tiles: String,
    val profile: SportProfile,
    val mapping: DifficultyMapping,
) {
    val dataLayers = ArrayList<JsonElement>()
    val baseLabels = ArrayList<JsonElement>()
    val trailLabels = ArrayList<JsonElement>()
    val overlayLayers = ArrayList<JsonElement>()
    val markerLayers = ArrayList<JsonElement>()
    /** Custom POI icons generated for this style: icon name -> "category:#RRGGBB". */
    val customIcons = LinkedHashMap<String, String>()

    var selectedTrailInserted = false
    var routeRendered = false
    var routeArrowLayer: JsonElement? = null

    fun stringContent(element: JsonElement): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun rename(layer: JsonObject, newId: String): JsonObject =
        JsonObject(layer + ("id" to JsonPrimitive(newId)))

    fun rewriteLayer(
        template: JsonObject,
        newId: String,
        newSource: String? = null,
        filter: JsonElement? = null,
        transform: (JsonObject) -> JsonObject = { it },
    ): JsonObject {
        var obj = rename(template, newId)
        if (newSource != null) obj = JsonObject(obj + ("source" to JsonPrimitive(newSource)))
        if (filter != null) obj = JsonObject(obj + ("filter" to filter))
        return transform(obj)
    }

    /** The selected-trail halo belongs under trails; insert it before the first trail/route layer. */
    fun ensureSelectedTrailHighlight() {
        if (selectedTrailInserted) return
        selectedTrailInserted = true
        templates[MapLayerIds.SELECTED_TRAIL_HIGHLIGHT]?.let {
            dataLayers += rename(it, MapLayerIds.SELECTED_TRAIL_HIGHLIGHT)
        }
    }

    /** Returns the default icon or a colour-specific generated POI icon registered in metadata. */
    fun customIcon(category: String, baseIcon: String, colorHex: String?): String {
        if (colorHex == null) return baseIcon
        val name = MapIconNames.custom(baseIcon, colorHex)
        customIcons[name] = "$category:${colorHex.uppercase()}"
        return name
    }

    /** Returns a generated chevron icon name in the requested fill/outline colours. */
    fun customChevron(both: Boolean, fillHex: String, outlineHex: String): String {
        val base = if (both) MapIconNames.CHEVRON_BOTH else MapIconNames.CHEVRON
        val name = MapIconNames.customChevron(base, fillHex, outlineHex)
        customIcons[name] = "${if (both) "chevron-both" else "chevron"}:${fillHex.uppercase()}:${outlineHex.uppercase()}"
        return name
    }
}

interface MapLayerStyleRenderer {
    val kind: MapLayerKind
    fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig)
}

object MapLayerStyleRenderers {
    val all: List<MapLayerStyleRenderer> = listOf(
        TopoStyleRenderer,
        TrailsStyleRenderer,
        PoiStyleRenderer,
        RasterStyleRenderer,
        SegmentsStyleRenderer,
        RouteStyleRenderer,
        ArrowsStyleRenderer,
    )

    private val byKind = all.associateBy { it.kind }

    fun render(context: LayerStyleContext, layer: MapLayerInstance) {
        val renderer = byKind[layer.kind] ?: error("No style renderer for ${layer.kind.key}")
        renderer.render(context, layer, layer.config)
    }
}
