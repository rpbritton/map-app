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
import kotlinx.serialization.json.JsonPrimitive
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
        mapSourceRevision: String = "",
    ): String {
        val tiles = tileBaseUrl.trimEnd('/')
        val spriteRoot = tiles.removeSuffix("/tiles")
        val baseRaw = source.assetJson(profile.mapTheme.baseStyleAsset)
            .replace(TILES_TOKEN, tiles)
            .replace(GLYPHS_TOKEN, glyphBaseUrl.trimEnd('/'))
            .replace(SPRITE_TOKEN, "$spriteRoot/sprites/${profile.mapTheme.spriteName}")
        val base = MapStyleJson.parseObject(baseRaw)
        val templates = base["layers"]?.jsonArray?.filterIsInstance<JsonObject>()
            .orEmpty()
            .associateBy { it["id"]?.let(::stringContent) ?: "" }
            .toMutableMap()
        applyMarkerColors(templates, profile)

        val sources = LinkedHashMap<String, JsonElement>()
        for ((key, value) in base["sources"]?.jsonObject.orEmpty()) sources[key] = value
        applyMapSources(sources, profile, mapSourceRevision)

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

        context.routeArrowLayer?.let { context.overlayLayers.add(0, it) }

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
        metadata["map-app:hillshade"] = buildJsonObject {
            put("flat", profile.mapTheme.hillshadeFlat)
            put("tilted", profile.mapTheme.hillshadeTilted)
            put("reference_tilt", profile.mapTheme.hillshadeReferenceTilt)
        }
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

    /**
     * Applies profile source attribution and a cache-busting revision query to core map sources.
     * The revision changes when remote templates or imported MBTiles replace a core source.
     */
    private fun applyMapSources(
        sources: MutableMap<String, JsonElement>,
        profile: SportProfile,
        revision: String,
    ) {
        val theme = profile.mapTheme
        val attributions = mapOf(
            "basemap" to theme.basemapAttribution,
            "osm" to theme.overlayAttribution,
            "terrain" to theme.terrainAttribution,
            "contours" to theme.contoursAttribution,
        )
        for ((source, attribution) in attributions) {
            val obj = sources[source] as? JsonObject ?: continue
            var updated = obj
            if (!attribution.isNullOrBlank()) {
                updated = JsonObject(updated + ("attribution" to JsonPrimitive(attribution)))
            }
            if (revision.isNotBlank()) {
                updated["tiles"]?.let { tilesElement ->
                    val tiles = tilesElement as? JsonArray ?: return@let
                    updated = JsonObject(
                        updated + (
                            "tiles" to JsonArray(
                                tiles.map { tile ->
                                    val raw = (tile as? JsonPrimitive)?.takeIf { it.isString }?.content
                                    if (raw == null) tile else JsonPrimitive("$raw${if ('?' in raw) '&' else '?'}v=$revision")
                                },
                            )
                            ),
                    )
                }
            }
            sources[source] = updated
        }
    }

    private fun applyMarkerColors(templates: MutableMap<String, JsonObject>, profile: SportProfile) {
        fun patch(id: String, color: String) {
            val layer = templates[id] ?: return
            val paint = layer["paint"]?.jsonObject ?: return
            templates[id] = JsonObject(
                layer + ("paint" to JsonObject(paint + ("circle-color" to kotlinx.serialization.json.JsonPrimitive(color)))),
            )
        }
        patch(MapLayerIds.USER_LOCATION_HALO, profile.mapTheme.userLocationColor)
        patch(MapLayerIds.USER_LOCATION_DOT, profile.mapTheme.userLocationColor)
        patch(MapLayerIds.SCRUB_MARKER_HALO, profile.mapTheme.scrubMarkerColor)
        patch(MapLayerIds.SCRUB_MARKER_DOT, profile.mapTheme.scrubMarkerColor)
        templates[MapLayerIds.SELECTED_TRAIL_HIGHLIGHT]?.let { layer ->
            val paint = layer["paint"]?.jsonObject ?: return@let
            val updated = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(paint)
            updated["line-opacity"] = kotlinx.serialization.json.JsonPrimitive(
                profile.mapTheme.selectedTrailOpacity.coerceIn(0.0, 1.0),
            )
            paint["line-width"]?.let {
                updated["line-width"] = MapStyleJson.scaleZoomInterpolate(it, profile.mapTheme.selectedTrailWidthScale)
            }
            templates[MapLayerIds.SELECTED_TRAIL_HIGHLIGHT] = JsonObject(layer + ("paint" to JsonObject(updated)))
        }
    }

    private fun stringContent(element: JsonElement): String? =
        (element as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
}
