package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig

/** Map colours and 3D terrain tuning owned by one profile (`map:` in profiles.yaml). */
data class MapThemeConfig(
    val baseStyleAsset: String = "map_style/base.json",
    val spriteName: String = "mapapp",
    /** OpenMapTiles-compatible basemap source (TileJSON or XYZ template). */
    val basemapUrl: String? = DEFAULT_BASEMAP_URL,
    val basemapAttribution: String? = DEFAULT_BASEMAP_ATTRIBUTION,
    /** Custom OSM overlay pack (TileJSON or XYZ template) supplying trails, POIs and water points. */
    val overlayUrl: String? = null,
    val overlayAttribution: String? = null,
    /** Optional remote XYZ templates for terrain/contours; blank falls back to imported or bundled MBTiles. */
    val terrainUrl: String? = null,
    val contoursUrl: String? = null,
    val terrainAttribution: String? = null,
    val contoursAttribution: String? = null,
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
        const val DEFAULT_BASEMAP_URL = "https://tiles.openfreemap.org/planet"
        const val DEFAULT_BASEMAP_ATTRIBUTION = "© OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors"
    }
}

/** Offline corridor defaults owned by one profile (`offline:` in profiles.yaml). */
data class ProfileOfflineConfig(
    val bufferMinKm: Int = 2,
    val bufferMaxKm: Int = 5,
    val bufferDefaultKm: Int = 3,
    val baseMinZoom: Int = 10,
    val baseMaxZoom: Int = 14,
    val osmMinZoom: Int = 10,
    val osmMaxZoom: Int = 15,
    val terrainMinZoom: Int = 9,
    val terrainMaxZoom: Int = 13,
    val contoursMinZoom: Int = 11,
    val contoursMaxZoom: Int = 14,
    val estimatedBaseBytes: Int = 7_500,
    val estimatedOsmBytes: Int = 7_500,
    val estimatedTerrainBytes: Int = 140_000,
    val estimatedContoursBytes: Int = 35_000,
    val estimatedOverlayBytes: Int = 25_000,
) {
    val estimatedTileBytes: Map<String, Int>
        get() = mapOf(
            TileCatalog.SOURCE_BASEMAP to estimatedBaseBytes,
            TileCatalog.SOURCE_OSM to estimatedOsmBytes,
            TileCatalog.SOURCE_TERRAIN to estimatedTerrainBytes,
            TileCatalog.SOURCE_CONTOURS to estimatedContoursBytes,
        )

    val coreZoomRanges: Map<String, IntRange>
        get() = mapOf(
            TileCatalog.SOURCE_BASEMAP to (baseMinZoom..baseMaxZoom),
            TileCatalog.SOURCE_OSM to (osmMinZoom..osmMaxZoom),
            TileCatalog.SOURCE_TERRAIN to (terrainMinZoom..terrainMaxZoom),
            TileCatalog.SOURCE_CONTOURS to (contoursMinZoom..contoursMaxZoom),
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
            kinds = listOf("drinking_water", "spring", "tap", "water_point"),
            icon = PoiLayerConfig.ICON_WATER,
            color = PoiLayerConfig.DEFAULT_COLORS.getValue(PoiLayerConfig.CATEGORY_WATER),
        ),
        simple("spring", "Spring"),
        simple("parking", "Parking"),
        simple("viewpoint", "Viewpoint"),
        simple("shelter", "Shelter"),
        simple("hut", "Hut"),
        simple("picnic", "Picnic"),
        simple("camp", "Camp"),
        simple("bike_repair", "Bike repair"),
    )

    val byKey: Map<String, PoiCategoryDef> = defaults.associateBy { it.key }
}
