package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerTypes
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml

/** Parsed user `profiles.yaml`: custom/override profiles plus hidden built-in keys. */
data class UserProfilesDocument(
    val profiles: List<SportProfile>,
    val hiddenKeys: Set<String> = emptySet(),
    val version: Int = ProfilesYaml.CURRENT_VERSION,
)

/** Writes the single `profiles.yaml` document (`profiles:` list plus shared presets). */
object ProfilesYaml {
    const val CURRENT_VERSION = 2

    fun encode(
        profiles: List<SportProfile>,
        defaultKey: String? = null,
        hiddenKeys: Set<String> = emptySet(),
        version: Int = CURRENT_VERSION,
    ): String {
        val sharedPresets = profiles.map { it.rasterPresets }.distinct().singleOrNull()
        val sharedPoiCategories = profiles.map { it.poiCategories }.distinct().singleOrNull()
        val root = linkedMapOf<String, Any?>(
            "version" to version,
            "default" to defaultKey,
            "raster_presets" to sharedPresets?.map(::presetToMap),
            "poi_categories" to sharedPoiCategories?.map(::poiCategoryToMap),
            "profiles" to profiles.map {
                profileToMap(
                    it,
                    includePresets = sharedPresets == null,
                    includePoiCategories = sharedPoiCategories == null,
                )
            },
            "hidden_profiles" to hiddenKeys.sorted().takeIf { it.isNotEmpty() },
        ).filterValues { it != null }
        val options = DumperOptions().apply {
            defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
            isPrettyFlow = true
            indent = 2
        }
        return Yaml(options).dump(root)
    }

    /** Parses the app-private user `profiles.yaml` (profiles list and hidden built-in keys). */
    fun decodeUserDocument(yaml: String, difficultyMappingsYaml: String = ""): UserProfilesDocument {
        if (yaml.isBlank()) return UserProfilesDocument(emptyList())
        val root = runCatching { Yaml().load<Any?>(yaml) as? Map<*, *> }.getOrNull() ?: return UserProfilesDocument(emptyList())
        val profileNodes = root["profiles"] as? List<*>
        val profiles = if (profileNodes.isNullOrEmpty()) {
            emptyList()
        } else {
            SportProfileCatalog.parseYaml(yaml, difficultyMappingsYaml).profiles
        }
        val hidden = (root["hidden_profiles"] as? List<*>)
            .orEmpty()
            .mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
            .toSet()
        val version = (root["version"] as? Number)?.toInt() ?: 1
        return UserProfilesDocument(profiles, hidden, version)
    }

    private fun profileToMap(
        profile: SportProfile,
        includePresets: Boolean,
        includePoiCategories: Boolean,
    ): Map<String, Any?> = linkedMapOf(
        "key" to profile.key,
        "title" to profile.title,
        "tagline" to profile.tagline.takeIf { it.isNotBlank() },
        "icon" to profile.icon,
        "map_hint" to profile.mapHint.takeIf { it.isNotBlank() },
        "units" to profile.units.key.takeIf { profile.units != DistanceUnits.METRIC },
        "raster_presets" to if (includePresets) profile.rasterPresets.map(::presetToMap) else null,
        "poi_categories" to if (includePoiCategories) profile.poiCategories.map(::poiCategoryToMap) else null,
        "map" to profile.mapTheme.takeUnless { it == MapThemeConfig() }?.let(::mapThemeToMap),
        "offline" to profile.offline.takeUnless { it == ProfileOfflineConfig() }?.let(::offlineToMap),
        "layers" to profile.layers.map(::layerToMap),
        "legends" to profile.legends.map(::legendToMap),
    ).filterValues { it != null }

    private fun mapThemeToMap(theme: MapThemeConfig): Map<String, Any?> = linkedMapOf(
        "base_style" to theme.baseStyleAsset,
        "sprite" to theme.spriteName,
        "basemap_attribution" to theme.basemapAttribution,
        "terrain_url" to theme.terrainUrl,
        "terrain_attribution" to theme.terrainAttribution,
        "trails_attribution" to theme.trailsAttribution,
        "selected_trail_opacity" to theme.selectedTrailOpacity,
        "selected_trail_width_scale" to theme.selectedTrailWidthScale,
        "waypoint_icons" to theme.waypointIconOverrides.takeIf { it.isNotEmpty() },
        "hillshade_flat" to theme.hillshadeFlat,
        "hillshade_tilted" to theme.hillshadeTilted,
        "hillshade_reference_tilt" to theme.hillshadeReferenceTilt,
        "max_tilt" to theme.maxTilt,
        "user_location_color" to theme.userLocationColor,
        "scrub_marker_color" to theme.scrubMarkerColor,
        "trail_access_color" to theme.trailAccessColor,
        "trail_access_label_color" to theme.trailAccessLabelColor,
        "trail_neutral_color" to theme.trailNeutralColor,
        "trail_neutral_label_color" to theme.trailNeutralLabelColor,
        "trail_fallback_color" to theme.trailFallbackColor,
        "waypoint_color" to theme.waypointColor,
        "waypoint_stroke_color" to theme.waypointStrokeColor,
        "preview_background_color" to theme.previewBackgroundColor,
        "preview_contour_color" to theme.previewContourColor,
        "route_start_color" to theme.routeStartColor,
        "route_end_color" to theme.routeEndColor,
    )

    private fun offlineToMap(offline: ProfileOfflineConfig): Map<String, Any?> = linkedMapOf(
        "buffer_min_km" to offline.bufferMinKm,
        "buffer_max_km" to offline.bufferMaxKm,
        "buffer_default_km" to offline.bufferDefaultKm,
        "base_min_zoom" to offline.baseMinZoom,
        "base_max_zoom" to offline.baseMaxZoom,
        "terrain_min_zoom" to offline.terrainMinZoom,
        "terrain_max_zoom" to offline.terrainMaxZoom,
        "trails_min_zoom" to offline.trailsMinZoom,
        "trails_max_zoom" to offline.trailsMaxZoom,
        "estimated_base_bytes" to offline.estimatedBaseBytes,
        "estimated_terrain_bytes" to offline.estimatedTerrainBytes,
        "estimated_trails_bytes" to offline.estimatedTrailsBytes,
        "estimated_overlay_bytes" to offline.estimatedOverlayBytes,
    )

    private fun poiCategoryToMap(category: PoiCategoryDef): Map<String, Any?> = mapOf(
        "key" to category.key,
        "title" to category.title,
        "kinds" to category.kinds,
        "icon" to category.icon,
        "color" to category.color,
    )

    private fun layerToMap(layer: MapLayerInstance): Map<String, Any?> = linkedMapOf(
        "id" to layer.id,
        "kind" to layer.kind.key,
        "title" to layer.title,
        "enabled" to layer.enabled,
        "settings" to MapLayerTypes.encode(layer.config),
    )

    private fun legendToMap(legend: SportLegend): Map<String, Any?> = mapOf(
        "title" to legend.title,
        "attribute" to legend.attribute,
        "grades" to legend.grades.map { grade ->
            linkedMapOf(
                "level" to grade.level,
                "label" to grade.label,
                "color_hex" to grade.colorHex,
                "description" to grade.description,
                "value" to grade.value,
                "label_color_hex" to grade.labelColorHex,
            ).filterValues { it != null }
        },
    )

    private fun presetToMap(preset: RasterColorPreset): Map<String, Any?> = mapOf(
        "key" to preset.key,
        "title" to preset.title,
        "colors" to preset.colors,
        "hue_rotate" to preset.hueRotate,
        "saturation" to preset.saturation,
        "contrast" to preset.contrast,
        "gradient" to preset.gradient.takeIf { it.isNotEmpty() }?.map { stop ->
            linkedMapOf("offset" to stop.offset, "color" to stop.colorHex, "alpha" to stop.alpha)
        },
    )
}
