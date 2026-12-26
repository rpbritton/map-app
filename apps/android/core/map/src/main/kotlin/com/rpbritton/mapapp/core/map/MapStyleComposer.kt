package com.rpbritton.mapapp.core.map

import android.content.Context
import com.rpbritton.mapapp.core.map.layers.LayerStyleContext
import com.rpbritton.mapapp.core.map.layers.MapLayerStyleRenderers
import com.rpbritton.mapapp.core.map.layers.MapStyleJson
import com.rpbritton.mapapp.core.map.layers.TrailColorTokens
import com.rpbritton.mapapp.core.model.DifficultyMapping
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Source of style JSON documents. Assets in production, in-memory documents in tests. */
interface StyleSource {
    fun assetJson(path: String): String
}

class AssetStyleSource(context: Context) : StyleSource {
    private val assets = context.applicationContext.assets
    override fun assetJson(path: String): String =
        assets.open(path).bufferedReader().use { it.readText() }
}

/** Test-friendly source keyed by asset path. */
class MapStyleSource(private val assets: Map<String, String>) : StyleSource {
    override fun assetJson(path: String): String =
        assets[path] ?: error("No style asset registered for '$path'")
}

/** Data for one route line on the map. */
data class MapRouteLine(
    val id: String,
    val name: String,
    val points: List<LatLng>,
    val selected: Boolean = false,
    val offline: Boolean = false,
)

/**
 * Compiles a profile's ordered layer stack into one MapLibre style JSON. Each layer kind owns its
 * renderer in `core.map.layers`; this orchestrator only handles shared bands and fixed overlays.
 */
object MapStyleComposer {
    const val TILES_TOKEN = "__TILES__"
    const val GLYPHS_TOKEN = "__GLYPHS__"
    const val SPRITE_TOKEN = "__SPRITE__"
    const val TRAIL_COLOR_TOKEN = TrailColorTokens.TRAIL_COLOR
    const val TRAIL_LABEL_COLOR_TOKEN = TrailColorTokens.TRAIL_LABEL_COLOR

    private val FIXED_MARKER_LAYERS = listOf(
        MapLayerIds.WAYPOINT_MARKER,
        MapLayerIds.USER_LOCATION_HALO,
        MapLayerIds.USER_LOCATION_DOT,
        MapLayerIds.SCRUB_MARKER_HALO,
        MapLayerIds.SCRUB_MARKER_DOT,
    )

    private val fallbackRouteLayer = MapLayerInstance(
        id = "route",
        title = "Route",
        enabled = true,
        config = RouteLayerConfig(),
    )

    fun compose(
        source: StyleSource,
        profile: SportProfile,
        layers: List<MapLayerInstance> = profile.layers,
        tileBaseUrl: String,
        glyphBaseUrl: String,
        mapping: DifficultyMapping,
    ): String {
        val tiles = tileBaseUrl.trimEnd('/')
        val spriteRoot = tiles.removeSuffix("/tiles")
        val baseRaw = source.assetJson("map_style/base.json")
            .replace(TILES_TOKEN, tiles)
            .replace(GLYPHS_TOKEN, glyphBaseUrl.trimEnd('/'))
            .replace(SPRITE_TOKEN, "$spriteRoot/sprites/mapapp")
        val base = MapStyleJson.parseObject(baseRaw)
        val templates = base["layers"]?.jsonArray?.filterIsInstance<JsonObject>()
            .orEmpty()
            .associateBy { it["id"]?.let(::stringContent) ?: "" }

        val sources = LinkedHashMap<String, JsonElement>()
        for ((key, value) in base["sources"]?.jsonObject.orEmpty()) {
            if (!key.startsWith("heatmap-")) sources[key] = value
        }

        val context = LayerStyleContext(
            source = source,
            templates = templates,
            sources = sources,
            tiles = tiles,
            profile = profile,
            mapping = mapping,
        )

        val hasRouteLayer = layers.any { it.config is RouteLayerConfig }
        var fallbackRoutePending = !hasRouteLayer
        for (layer in layers.filter { it.enabled }) {
            if (fallbackRoutePending && layer.kind == MapLayerKind.TRAILS) {
                MapLayerStyleRenderers.render(context, fallbackRouteLayer)
                fallbackRoutePending = false
            }
            MapLayerStyleRenderers.render(context, layer)
        }
        if (fallbackRoutePending) {
            MapLayerStyleRenderers.render(context, fallbackRouteLayer)
        }
        context.ensureSelectedTrailHighlight()

        if (context.routeRendered && context.routeShowArrows) {
            templates[MapLayerIds.ROUTE_ARROWS]?.let {
                context.overlayLayers.add(0, context.rename(it, MapLayerIds.ROUTE_ARROWS))
            }
        }

        val allLayers = ArrayList<JsonElement>()
        templates[MapLayerIds.BACKGROUND]?.let { allLayers += context.rename(it, MapLayerIds.BACKGROUND) }
        allLayers += context.dataLayers
        allLayers += context.baseLabels
        allLayers += context.trailLabels
        allLayers += context.overlayLayers
        allLayers += context.markerLayers
        for (id in FIXED_MARKER_LAYERS) {
            templates[id]?.let { allLayers += context.rename(it, id) }
        }

        val metadata = LinkedHashMap<String, JsonElement>()
        base["metadata"]?.jsonObject?.forEach { (key, value) -> metadata[key] = value }
        if (context.customIcons.isNotEmpty()) {
            metadata["map-app:icons"] = buildJsonObject {
                for ((name, spec) in context.customIcons) put(name, spec)
            }
        }

        val out = buildJsonObject {
            for ((key, value) in base) {
                when (key) {
                    "layers" -> put("layers", JsonArray(allLayers))
                    "sources" -> put("sources", JsonObject(sources))
                    "metadata" -> if (metadata.isNotEmpty()) put("metadata", JsonObject(metadata))
                    else -> put(key, value)
                }
            }
            if ("metadata" !in base && metadata.isNotEmpty()) put("metadata", JsonObject(metadata))
            put("name", "map-app ${profile.key}")
        }
        return out.toString()
    }

    private fun stringContent(element: JsonElement): String? =
        (element as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
}
