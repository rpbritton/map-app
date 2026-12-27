package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig

/** Map colours and 3D terrain tuning owned by one profile (`map:` in profiles.yaml). */
data class MapThemeConfig(
    val baseStyleAsset: String = "map_style/base.json",
    val spriteName: String = "mapapp",
    val basemapAttribution: String? = DEFAULT_BASEMAP_ATTRIBUTION,
    /** Optional remote XYZ template for terrarium terrain. */
    val terrainUrl: String? = null,
    val terrainAttribution: String? = null,
    /** Source attribution for the separate trail vector source (OSM US Sourdough by default). */
    val trailsAttribution: String? = DEFAULT_TRAILS_ATTRIBUTION,
    val selectedTrailOpacity: Double = 0.38,
    val selectedTrailWidthScale: Double = 1.0,
    val waypointIconOverrides: Map<String, String> = emptyMap(),
    val hillshadeFlat: Float = 0.12f,
    val hillshadeTilted: Float = 0.46f,
    val hillshadeReferenceTilt: Float = 55f,
    val maxTilt: Float = 58f,
    val userLocationColor: String = "#1E6C88",
    val scrubMarkerColor: String = "#FFB300",
    val trailAccessColor: String = "#854E85",
    val trailAccessLabelColor: String = "#6B3D6D",
    val trailNeutralColor: String = "#9AA3AA",
    val trailNeutralLabelColor: String = "#6F7480",
    val trailFallbackColor: String = "#6B7280",
    val waypointColor: String = "#D6336C",
    val waypointStrokeColor: String = "#A61E56",
    val previewBackgroundColor: String = "#E9F0E5",
    val previewContourColor: String = "#D6E2D1",
    val routeStartColor: String = "#2E6B3E",
    val routeEndColor: String = "#B25A1C",
) {
    companion object {
        /** OpenFreeMap TileJSON endpoint used when the basemap layer has no `tile_url`. */
        const val DEFAULT_BASEMAP_URL = "https://tiles.openfreemap.org/planet"
        const val DEFAULT_BASEMAP_ATTRIBUTION = "© OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors"
        /** OSM US Sourdough TileJSON used when the trails layer has no `tile_url`. */
        const val DEFAULT_TRAILS_URL = "https://tiles.openstreetmap.us/vector/sourdough.json"
        const val DEFAULT_TRAILS_ATTRIBUTION = "Tiles by OSM US · © OpenStreetMap contributors"
    }
}

/** Offline corridor defaults owned by one profile (`offline:` in profiles.yaml). */
data class ProfileOfflineConfig(
    val bufferMinKm: Int = 2,
    val bufferMaxKm: Int = 5,
    val bufferDefaultKm: Int = 3,
    val baseMinZoom: Int = 10,
    val baseMaxZoom: Int = 14,
    val terrainMinZoom: Int = 9,
    val terrainMaxZoom: Int = 13,
    val trailsMinZoom: Int = 10,
    val trailsMaxZoom: Int = 15,
    val estimatedBaseBytes: Int = 7_500,
    val estimatedTerrainBytes: Int = 140_000,
    val estimatedTrailsBytes: Int = 12_000,
    val estimatedOverlayBytes: Int = 25_000,
) {
    val estimatedTileBytes: Map<String, Int>
        get() = mapOf(
            TileCatalog.SOURCE_BASEMAP to estimatedBaseBytes,
            TileCatalog.SOURCE_TRAILS to estimatedTrailsBytes,
            TileCatalog.SOURCE_TERRAIN to estimatedTerrainBytes,
        )

    val coreZoomRanges: Map<String, IntRange>
        get() = mapOf(
            TileCatalog.SOURCE_BASEMAP to (baseMinZoom..baseMaxZoom),
            TileCatalog.SOURCE_TRAILS to (trailsMinZoom..trailsMaxZoom),
            TileCatalog.SOURCE_TERRAIN to (terrainMinZoom..terrainMaxZoom),
        )
}

/** One selectable POI category mapping OSM `kind` values to an icon and default colour. */
data class PoiCategoryDef(
    val key: String,
    val title: String,
    val kinds: List<String>,
    val icon: String,
    val color: String,
)

/** Built-in POI category catalog used when a profile does not declare `poi_categories`. */
object PoiCategories {
    private fun simple(key: String, title: String, icon: String = key) = PoiCategoryDef(
        key = key,
        title = title,
        kinds = listOf(key),
        icon = icon,
        color = PoiLayerConfig.DEFAULT_COLORS[key] ?: PoiLayerConfig.DEFAULT_COLOR,
    )

    val defaults: List<PoiCategoryDef> = listOf(
        PoiCategoryDef(
            key = PoiLayerConfig.CATEGORY_WATER,
            title = "Water",
            kinds = listOf("drinking_water"),
            icon = PoiLayerConfig.ICON_WATER,
            color = PoiLayerConfig.DEFAULT_COLORS.getValue(PoiLayerConfig.CATEGORY_WATER),
        ),
        simple("spring", "Spring"),
        simple("parking", "Parking"),
        simple("viewpoint", "Viewpoint"),
        simple("shelter", "Shelter"),
        PoiCategoryDef("hut", "Hut", listOf("alpine_hut", "wilderness_hut"), "hut", PoiLayerConfig.DEFAULT_COLORS.getValue("hut")),
        PoiCategoryDef("picnic", "Picnic", listOf("picnic_site"), "picnic", PoiLayerConfig.DEFAULT_COLORS.getValue("picnic")),
        PoiCategoryDef("camp", "Camp", listOf("camp_site"), "camp", PoiLayerConfig.DEFAULT_COLORS.getValue("camp")),
        PoiCategoryDef("bike_repair", "Bike repair", listOf("bicycle_repair_station"), "bike_repair", PoiLayerConfig.DEFAULT_COLORS.getValue("bike_repair")),
    )

    val byKey: Map<String, PoiCategoryDef> = defaults.associateBy { it.key }
}
