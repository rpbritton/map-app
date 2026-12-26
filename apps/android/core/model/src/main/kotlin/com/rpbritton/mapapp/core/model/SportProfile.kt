package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerTypes
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig

/**
 * A data-driven sport profile: trail colour interpretation, legends and default map-layer stack.
 * All profiles live in `packages/spec/profiles.yaml`.
 */
data class SportProfile(
    val key: String,
    val title: String,
    val tagline: String,
    val icon: String = "route",
    /** One-line explanation shown next to the profile selector. */
    val mapHint: String = "",
    val legends: List<SportLegend> = emptyList(),
    val layers: List<MapLayerInstance> = emptyList(),
    /** Raster colour presets defined by this profile YAML. */
    val rasterPresets: List<RasterColorPreset> = RasterColorPresets.DEFAULTS,
    /** Map theme, terrain tuning and map colours (`map:`). */
    val mapTheme: MapThemeConfig = MapThemeConfig(),
    /** Offline corridor defaults (`offline:`). */
    val offline: ProfileOfflineConfig = ProfileOfflineConfig(),
    /** Selectable POI categories (`poi_categories:`), mapping OSM kinds to icons/colours. */
    val poiCategories: List<PoiCategoryDef> = PoiCategories.defaults,
)

data class SportLegend(
    val title: String,
    /** Tile attribute the style colours these grades by (e.g. mtb_scale, imba, sac, class). */
    val attribute: String,
    val grades: List<TrailGrade>,
)

data class TrailGrade(
    val level: Int,
    val label: String,
    val colorHex: String,
    val description: String,
    /** Raw tile attribute value for non-numeric legends (for example `track` in class legends). */
    val value: String? = null,
    /** Optional darker label colour; defaults to [colorHex]. */
    val labelColorHex: String? = null,
)

/** One colour/label class in a local difficulty scale (e.g. US "Blue · Intermediate"). */
data class DifficultyClass(
    val key: String,
    val label: String,
    val colorHex: String,
    val description: String = "",
)

/**
 * A regional interpretation of raw trail grades. US trails use green/blue/black/double-black,
 * New Zealand uses its six-grade scale, and the global default follows STS. Tile attributes stay
 * raw (mtb_scale, imba, sac); the mapping decides what colour and label each one shows.
 */
data class DifficultyMapping(
    val key: String,
    val title: String,
    val description: String = "",
    /** Optional regions as `[west, south, east, north]` boxes for automatic selection. */
    val bounds: List<List<Double>>? = null,
    val classes: List<DifficultyClass>,
    val grades: Map<String, Map<String, String>>,
) {
    val classesByKey: Map<String, DifficultyClass> = classes.associateBy { it.key }

    fun classFor(attribute: String, rawGrade: String): DifficultyClass? =
        grades[attribute]?.get(rawGrade)?.let { classesByKey[it] }

    fun classesFor(attribute: String): List<DifficultyClass> =
        grades[attribute]?.values?.distinct()?.mapNotNull { classesByKey[it] } ?: emptyList()

    /** True when [point] falls inside one of the mapping's optional regional boxes. */
    fun contains(point: LatLng): Boolean =
        bounds?.any { b ->
            b.size == 4 && point.lon >= b[0] && point.lon <= b[2] && point.lat >= b[1] && point.lat <= b[3]
        } ?: false
}

/** Ordered, validated set of sport profiles with a guaranteed default. */
class SportProfileCatalog(
    val profiles: List<SportProfile>,
    val defaultKey: String = profiles.firstOrNull()?.key ?: error("No sport profiles configured"),
    val difficultyMappings: List<DifficultyMapping> = emptyList(),
    val defaultDifficultyMappingKey: String = DEFAULT_MAPPING_KEY,
) {
    /** Shipped mappings, or a legacy mapping derived from profile legends for manifests without one. */
    val allMappings: List<DifficultyMapping> = difficultyMappings.ifEmpty { listOf(legacyMapping(profiles)) }

    init {
        require(profiles.isNotEmpty()) { "At least one sport profile is required" }
        val keys = profiles.map { it.key }
        require(keys.size == keys.toSet().size) { "Duplicate sport profile keys: ${keys.groupingBy { it }.eachCount().filter { it.value > 1 }.keys}" }
        require(profiles.any { it.key == defaultKey }) { "Default sport profile '$defaultKey' is not in the catalog" }
        profiles.forEach(::validate)
        if (difficultyMappings.isNotEmpty()) difficultyMappings.forEach(::validateMapping)
        require(allMappings.any { it.key == defaultDifficultyMappingKey }) {
            "Default difficulty mapping '$defaultDifficultyMappingKey' is not in the catalog"
        }
    }

    val default: SportProfile get() = profile(defaultKey)

    val defaultDifficultyMapping: DifficultyMapping
        get() = difficultyMappingOrNull(defaultDifficultyMappingKey) ?: allMappings.first()

    fun difficultyMappingOrNull(key: String?): DifficultyMapping? = allMappings.firstOrNull { it.key == key }

    /**
     * Resolves the mapping to use. `auto` picks the first mapping whose regional bounds contain
     * [center] (falling back to the default mapping); explicit keys are still accepted.
     */
    fun resolvedDifficultyMapping(preferenceKey: String?, center: LatLng?): DifficultyMapping {
        if (!preferenceKey.isNullOrBlank() && preferenceKey != AUTO_MAPPING_KEY) {
            difficultyMappingOrNull(preferenceKey)?.let { return it }
        }
        if (center != null) {
            allMappings.firstOrNull { it.contains(center) }?.let { return it }
        }
        return defaultDifficultyMapping
    }

    fun profileOrNull(key: String?): SportProfile? = profiles.firstOrNull { it.key == key }

    /** Resolves [key], falling back to the default profile for unknown/legacy stored keys. */
    fun profile(key: String?): SportProfile = profileOrNull(key) ?: default

    /** Index of [key] in display order; unknown keys map to the default profile's index. */
    fun indexOf(key: String?): Int = profileOrNull(key)?.let { profiles.indexOf(it) } ?: profiles.indexOf(default)

    /** Next profile in display order (wraps), used for the quick toggle on the map. */
    fun next(key: String?): SportProfile = profiles[(indexOf(key) + 1) % profiles.size]

    /**
     * Resolves a grade by tile attribute (e.g. `mtb_scale`, `imba`, `sac`) across all profiles.
     * Profiles may overlap attributes; the first matching legend wins.
     */
    fun gradeFor(attribute: String, level: Int): TrailGrade? =
        profiles.asSequence()
            .mapNotNull { profile -> profile.legends.firstOrNull { it.attribute == attribute } }
            .mapNotNull { legend -> legend.grades.firstOrNull { it.level == level } }
            .firstOrNull()

    companion object {
        private val colorPattern = Regex("^#[0-9A-Fa-f]{6}$")
        private val profileKeyPattern = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,31}")

        const val AUTO_MAPPING_KEY = "auto"
        const val DEFAULT_MAPPING_KEY = "global"

        /**
         * Parses the single profiles file (`profiles:` list) or a standalone profile document.
         * Top-level `raster_presets` are shared defaults; a profile may declare its own.
         */
        fun parseYaml(profilesYaml: String, difficultyMappingsYaml: String = ""): SportProfileCatalog {
            require(profilesYaml.isNotBlank()) { "At least one profile YAML is required" }
            val root = loadYamlMap(profilesYaml)
            val sharedPresetNodes = root.optList("raster_presets").ifEmpty { root.optList("heatmap_presets") }
            val sharedPresets = sharedPresetNodes
                .takeIf { it.isNotEmpty() }
                ?.map { parseRasterPreset(it) }
                ?: RasterColorPresets.DEFAULTS
            val sharedPoiNodes = root.optList("poi_categories")
            val sharedPoiCategories = sharedPoiNodes
                .takeIf { it.isNotEmpty() }
                ?.map { parsePoiCategory(it) }
                ?: PoiCategories.defaults
            val profileNodes = root.optList("profiles")
            val docs = if (profileNodes.isNotEmpty()) {
                profileNodes.map { parseProfileDoc(asYamlMap(it, "profile"), sharedPresets, sharedPoiCategories) }
            } else {
                listOf(parseProfileDoc(root, sharedPresets, sharedPoiCategories))
            }
            val topDefault = (root.raw["default"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val defaults = docs.filter { it.isDefault }
            require(topDefault != null || defaults.size <= 1) { "Only one profile may set default: true" }
            val mappingsDoc = if (difficultyMappingsYaml.isBlank()) null else parseMappingsYaml(difficultyMappingsYaml)
            return SportProfileCatalog(
                profiles = docs.map { it.profile },
                defaultKey = topDefault ?: defaults.singleOrNull()?.profile?.key ?: docs.first().profile.key,
                difficultyMappings = mappingsDoc?.mappings.orEmpty(),
                defaultDifficultyMappingKey = mappingsDoc?.defaultKey ?: DEFAULT_MAPPING_KEY,
            )
        }

        private data class ProfileDoc(val profile: SportProfile, val isDefault: Boolean)

        private class MappingsDoc(val defaultKey: String, val mappings: List<DifficultyMapping>)

        private fun parseProfileDoc(
            root: YamlMap,
            sharedPresets: List<RasterColorPreset>,
            sharedPoiCategories: List<PoiCategoryDef>,
        ): ProfileDoc {
            val presets = root.optList("raster_presets").ifEmpty { root.optList("heatmap_presets") }
                .takeIf { it.isNotEmpty() }
                ?.map { parseRasterPreset(it) }
                ?: sharedPresets
            val poiCategories = root.optList("poi_categories")
                .takeIf { it.isNotEmpty() }
                ?.map { parsePoiCategory(it) }
                ?: sharedPoiCategories
            val profile = SportProfile(
                key = root.str("key"),
                title = root.str("title"),
                tagline = root.optStr("tagline").orEmpty(),
                icon = root.optStr("icon") ?: "route",
                mapHint = root.optStr("map_hint").orEmpty(),
                legends = root.optList("legends").map { parseLegend(it) },
                layers = root.optList("layers").map { parseLayer(it) },
                rasterPresets = presets,
                mapTheme = root.optMap("map").takeIf { it.raw.isNotEmpty() }?.let(::parseMapTheme) ?: MapThemeConfig(),
                offline = root.optMap("offline").takeIf { it.raw.isNotEmpty() }?.let(::parseOfflineConfig) ?: ProfileOfflineConfig(),
                poiCategories = poiCategories,
            )
            return ProfileDoc(profile, root.optBool("default") ?: false)
        }

        private fun parseMapTheme(map: YamlMap): MapThemeConfig {
            val defaults = MapThemeConfig()
            val basemapUrl = if (map.raw.containsKey("basemap_url")) {
                map.optStr("basemap_url")?.takeIf { it.isNotBlank() }
            } else {
                defaults.basemapUrl
            }
            val basemapAttribution = if (map.raw.containsKey("basemap_attribution")) {
                map.optStr("basemap_attribution")?.takeIf { it.isNotBlank() }
            } else {
                defaults.basemapAttribution
            }
            return MapThemeConfig(
            baseStyleAsset = map.optStr("base_style") ?: "map_style/base.json",
            spriteName = map.optStr("sprite") ?: "mapapp",
            basemapUrl = basemapUrl,
            basemapAttribution = basemapAttribution,
            // Legacy `base_url`/`base_attribution` pointed at the custom MtbProfile base tiles;
            // after the basemap/overlay split those tiles are the overlay pack source.
            overlayUrl = (map.optStr("overlay_url") ?: map.optStr("base_url"))?.takeIf { it.isNotBlank() },
            overlayAttribution = (map.optStr("overlay_attribution") ?: map.optStr("base_attribution"))?.takeIf { it.isNotBlank() },
            terrainUrl = map.optStr("terrain_url")?.takeIf { it.isNotBlank() },
            contoursUrl = map.optStr("contours_url")?.takeIf { it.isNotBlank() },
            terrainAttribution = map.optStr("terrain_attribution")?.takeIf { it.isNotBlank() },
            contoursAttribution = map.optStr("contours_attribution")?.takeIf { it.isNotBlank() },
            selectedTrailOpacity = (map.optNumber("selected_trail_opacity") ?: 0.38).toDouble(),
            selectedTrailWidthScale = (map.optNumber("selected_trail_width_scale") ?: 1.0).toDouble(),
            waypointIconOverrides = map.optMap("waypoint_icons").raw.mapValues { (_, value) -> value?.toString()?.trim().orEmpty() }
                .filterValues { it.isNotEmpty() },
            hillshadeFlat = (map.optNumber("hillshade_flat") ?: 0.12).toFloat(),
            hillshadeTilted = (map.optNumber("hillshade_tilted") ?: 0.46).toFloat(),
            hillshadeReferenceTilt = (map.optNumber("hillshade_reference_tilt") ?: 55).toFloat(),
            maxTilt = (map.optNumber("max_tilt") ?: 58).toFloat(),
            userLocationColor = map.optStr("user_location_color") ?: "#1E6C88",
            scrubMarkerColor = map.optStr("scrub_marker_color") ?: "#FFB300",
            trailAccessColor = map.optStr("trail_access_color") ?: "#854E85",
            trailAccessLabelColor = map.optStr("trail_access_label_color") ?: "#6B3D6D",
            trailNeutralColor = map.optStr("trail_neutral_color") ?: "#9AA3AA",
            trailNeutralLabelColor = map.optStr("trail_neutral_label_color") ?: "#6F7480",
            trailFallbackColor = map.optStr("trail_fallback_color") ?: "#6B7280",
            waypointColor = map.optStr("waypoint_color") ?: "#D6336C",
            waypointStrokeColor = map.optStr("waypoint_stroke_color") ?: "#A61E56",
            previewBackgroundColor = map.optStr("preview_background_color") ?: "#E9F0E5",
            previewContourColor = map.optStr("preview_contour_color") ?: "#D6E2D1",
            routeStartColor = map.optStr("route_start_color") ?: "#2E6B3E",
            routeEndColor = map.optStr("route_end_color") ?: "#B25A1C",
            )
        }

        private fun parseOfflineConfig(map: YamlMap): ProfileOfflineConfig = ProfileOfflineConfig(
            bufferMinKm = map.optNumber("buffer_min_km")?.toInt() ?: 2,
            bufferMaxKm = map.optNumber("buffer_max_km")?.toInt() ?: 5,
            bufferDefaultKm = map.optNumber("buffer_default_km")?.toInt() ?: 3,
            baseMinZoom = map.optNumber("base_min_zoom")?.toInt() ?: 10,
            baseMaxZoom = map.optNumber("base_max_zoom")?.toInt() ?: 14,
            osmMinZoom = map.optNumber("osm_min_zoom")?.toInt() ?: 10,
            osmMaxZoom = map.optNumber("osm_max_zoom")?.toInt() ?: 15,
            terrainMinZoom = map.optNumber("terrain_min_zoom")?.toInt() ?: 9,
            terrainMaxZoom = map.optNumber("terrain_max_zoom")?.toInt() ?: 13,
            contoursMinZoom = map.optNumber("contours_min_zoom")?.toInt() ?: 11,
            contoursMaxZoom = map.optNumber("contours_max_zoom")?.toInt() ?: 14,
            estimatedBaseBytes = map.optNumber("estimated_base_bytes")?.toInt() ?: 7_500,
            estimatedOsmBytes = map.optNumber("estimated_osm_bytes")?.toInt() ?: 7_500,
            estimatedTerrainBytes = map.optNumber("estimated_terrain_bytes")?.toInt() ?: 140_000,
            estimatedContoursBytes = map.optNumber("estimated_contours_bytes")?.toInt() ?: 35_000,
            estimatedOverlayBytes = map.optNumber("estimated_overlay_bytes")?.toInt() ?: 25_000,
        )

        private fun parsePoiCategory(raw: Any?): PoiCategoryDef {
            val map = asYamlMap(raw, "poi category")
            val key = map.str("key").trim().lowercase()
            val kinds = map.optList("kinds").map { it?.toString()?.trim()?.lowercase() ?: error("Null POI kind") }
                .ifEmpty { listOf(key) }
            val icon = (map.optStr("icon") ?: map.optStr("key") ?: PoiLayerConfig.ICON_POI).lowercase()
            val color = (map.optStr("color") ?: PoiLayerConfig.DEFAULT_COLORS[key] ?: PoiLayerConfig.DEFAULT_COLOR).trim()
            return PoiCategoryDef(
                key = key,
                title = map.optStr("title") ?: key.replace('_', ' '),
                kinds = kinds,
                icon = icon,
                color = color,
            )
        }

        private fun parseLayer(raw: Any?): MapLayerInstance {
            val layer = asYamlMap(raw, "layer")
            val id = layer.str("id")
            val kindKey = layer.str("kind")
            val config = MapLayerTypes.parse(id, kindKey, layer.optMap("settings"))
            return MapLayerInstance(
                id = id,
                title = layer.optStr("title") ?: config.kind.title,
                enabled = layer.optBool("enabled") ?: true,
                config = config,
            )
        }

        private fun parseRasterPreset(raw: Any?): RasterColorPreset {
            val map = asYamlMap(raw, "raster preset")
            return RasterColorPreset(
                key = map.str("key"),
                title = map.str("title"),
                colors = map.optList("colors").map { it?.toString()?.trim().orEmpty() },
                hueRotate = (map.optNumber("hue_rotate") ?: 0).toDouble(),
                saturation = (map.optNumber("saturation") ?: 0).toDouble(),
                contrast = (map.optNumber("contrast") ?: 0).toDouble(),
                gradient = map.optList("gradient").map { stopRaw ->
                    val stop = asYamlMap(stopRaw, "raster gradient stop")
                    RasterColorStop(
                        offset = stop.number("offset").toDouble(),
                        colorHex = stop.str("color"),
                        alpha = (stop.optNumber("alpha") ?: 1).toDouble(),
                    )
                },
            )
        }

        private fun parseLegend(raw: Any?): SportLegend {
            val map = asYamlMap(raw, "legend")
            return SportLegend(
                title = map.str("title"),
                attribute = map.str("attribute"),
                grades = map.optList("grades").map { gradeRaw ->
                    val g = asYamlMap(gradeRaw, "grade")
                    TrailGrade(
                        level = g.number("level").toInt(),
                        label = g.str("label"),
                        colorHex = g.str("color_hex"),
                        description = g.optStr("description").orEmpty(),
                        value = g.optStr("value"),
                        labelColorHex = g.optStr("label_color_hex"),
                    )
                },
            )
        }

        private fun parseMappingsYaml(raw: String): MappingsDoc {
            val root = loadYamlMap(raw)
            return MappingsDoc(
                defaultKey = root.optStr("default") ?: DEFAULT_MAPPING_KEY,
                mappings = root.optList("mappings").map { parseMapping(it) },
            )
        }

        private fun parseMapping(raw: Any?): DifficultyMapping {
            val map = asYamlMap(raw, "difficulty mapping")
            val bounds = map.optList("bounds").map { boxRaw ->
                asYamlList(boxRaw, "mapping bounds").map { (it as Number).toDouble() }
            }.takeIf { it.isNotEmpty() }
            val classes = map.optList("classes").map { classRaw ->
                val c = asYamlMap(classRaw, "difficulty class")
                DifficultyClass(
                    key = c.str("key"),
                    label = c.str("label"),
                    colorHex = c.str("color_hex"),
                    description = c.optStr("description").orEmpty(),
                )
            }
            val grades = map.optMap("grades").raw.mapValues { (_, attrRaw) ->
                asYamlMap(attrRaw, "mapping grades").raw.mapValues { (key, value) ->
                    value?.toString() ?: error("Null value for '$key'")
                }
            }
            return DifficultyMapping(
                key = map.str("key"),
                title = map.str("title"),
                description = map.optStr("description").orEmpty(),
                bounds = bounds,
                classes = classes,
                grades = grades,
            )
        }

        private fun validateMapping(mapping: DifficultyMapping) {
            require(mapping.key.isNotBlank()) { "Difficulty mapping key must not be blank" }
            require(mapping.title.isNotBlank()) { "Difficulty mapping '${mapping.key}' needs a title" }
            require(mapping.classes.isNotEmpty()) { "Difficulty mapping '${mapping.key}' needs classes" }
            val classKeys = mapping.classes.map { it.key }
            require(classKeys.size == classKeys.toSet().size) { "Duplicate class keys in difficulty mapping '${mapping.key}'" }
            mapping.classes.forEach { cls ->
                require(cls.label.isNotBlank()) { "Class '${cls.key}' in '${mapping.key}' needs a label" }
                require(colorPattern.matches(cls.colorHex)) { "Class '${cls.key}' has invalid color '${cls.colorHex}'" }
            }
            mapping.bounds?.forEach { box ->
                require(box.size == 4) { "Difficulty mapping '${mapping.key}' bounds must be [west, south, east, north]" }
                require(box[0] <= box[2] && box[1] <= box[3]) { "Difficulty mapping '${mapping.key}' has an invalid bounding box" }
            }
            mapping.grades.forEach { (attribute, grades) ->
                require(grades.isNotEmpty()) { "Difficulty mapping '${mapping.key}' has an empty '$attribute' grade map" }
                grades.forEach { (raw, cls) ->
                    require(cls in classKeys) { "Difficulty mapping '${mapping.key}' maps $attribute=$raw to unknown class '$cls'" }
                }
            }
        }

        /** Builds a global mapping from profile legends for YAML profiles without a mapping file. */
        private fun legacyMapping(profiles: List<SportProfile>): DifficultyMapping {
            val classes = LinkedHashMap<String, DifficultyClass>()
            val grades = LinkedHashMap<String, MutableMap<String, String>>()
            for (profile in profiles) {
                for (legend in profile.legends) {
                    val attrGrades = grades.getOrPut(legend.attribute) { LinkedHashMap() }
                    for (grade in legend.grades) {
                        val key = "${legend.attribute}-${grade.level}-${grade.colorHex.removePrefix("#").lowercase()}"
                        classes.putIfAbsent(key, DifficultyClass(key, grade.label, grade.colorHex, grade.description))
                        attrGrades[grade.level.toString()] = key
                    }
                }
            }
            return DifficultyMapping(
                key = DEFAULT_MAPPING_KEY,
                title = "Global",
                description = "Profile default colours.",
                bounds = null,
                classes = classes.values.toList(),
                grades = grades,
            )
        }

        private fun validateMapTheme(profile: SportProfile) {
            val theme = profile.mapTheme
            require(theme.baseStyleAsset.isNotBlank()) { "Profile '${profile.key}' map.base_style must not be blank" }
            require(theme.spriteName.isNotBlank()) { "Profile '${profile.key}' map.sprite must not be blank" }
            listOf("basemap_url" to theme.basemapUrl, "overlay_url" to theme.overlayUrl)
                .forEach { (name, url) ->
                    if (url != null) {
                        require(isValidTileSourceUrl(url)) {
                            "Profile '${profile.key}' map.$name must be an http(s) XYZ template or TileJSON URL"
                        }
                    }
                }
            listOf("terrain_url" to theme.terrainUrl, "contours_url" to theme.contoursUrl)
                .forEach { (name, url) ->
                    if (url != null) {
                        require(isValidTileUrlTemplate(url)) {
                            "Profile '${profile.key}' map.$name must be an http(s) XYZ template with {z}, {x} and {y}"
                        }
                    }
                }
            require(theme.selectedTrailOpacity in 0.0..1.0) {
                "Profile '${profile.key}' map.selected_trail_opacity must be 0..1"
            }
            require(theme.selectedTrailWidthScale in 0.25..4.0) {
                "Profile '${profile.key}' map.selected_trail_width_scale must be 0.25..4"
            }
            theme.waypointIconOverrides.forEach { (key, icon) ->
                require(key.isNotBlank() && icon.isNotBlank()) {
                    "Profile '${profile.key}' map.waypoint_icons must map non-blank keys to non-blank icons"
                }
            }
            val colors = listOf(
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
            colors.forEach { (name, hex) ->
                require(colorPattern.matches(hex)) { "Profile '${profile.key}' map.$name has invalid colour '$hex'" }
            }
            require(theme.hillshadeReferenceTilt > 0f && theme.hillshadeReferenceTilt <= 90f) {
                "Profile '${profile.key}' map.hillshade_reference_tilt must be 0..90"
            }
            require(theme.maxTilt in 0f..60f) { "Profile '${profile.key}' map.max_tilt must be 0..60" }
            require(theme.hillshadeFlat in 0f..1f && theme.hillshadeTilted in 0f..1f) {
                "Profile '${profile.key}' hillshade values must be 0..1"
            }
        }

        private fun validateOffline(offline: ProfileOfflineConfig) {
            require(offline.bufferMinKm >= 0 && offline.bufferMaxKm >= offline.bufferMinKm &&
                offline.bufferDefaultKm in offline.bufferMinKm..offline.bufferMaxKm) {
                "Profile offline buffer range is invalid"
            }
            fun validRange(min: Int, max: Int, name: String) =
                require(min in 0..22 && max in 0..22 && min <= max) { "Profile offline $name zoom range is invalid" }
            validRange(offline.baseMinZoom, offline.baseMaxZoom, "base")
            validRange(offline.osmMinZoom, offline.osmMaxZoom, "osm")
            validRange(offline.terrainMinZoom, offline.terrainMaxZoom, "terrain")
            validRange(offline.contoursMinZoom, offline.contoursMaxZoom, "contours")
            require(
                offline.estimatedBaseBytes >= 0 && offline.estimatedOsmBytes >= 0 &&
                    offline.estimatedTerrainBytes >= 0 && offline.estimatedContoursBytes >= 0 &&
                    offline.estimatedOverlayBytes >= 0,
            ) {
                "Profile offline size estimates must be non-negative"
            }
        }

        private fun validate(profile: SportProfile) {
            require(profile.key.isNotBlank()) { "Sport profile key must not be blank" }
            require(profile.key.matches(profileKeyPattern)) {
                "Sport profile key '${profile.key}' must be 1-32 letters, digits, '_' or '-'"
            }
            require(profile.title.isNotBlank()) { "Sport profile '${profile.key}' needs a title" }
            val layerIds = profile.layers.map { it.id }
            require(layerIds.size == layerIds.toSet().size) { "Duplicate layer ids in profile '${profile.key}'" }
            profile.layers.forEach { layer ->
                require(layer.id.isNotBlank()) { "Profile '${profile.key}' has a layer without an id" }
                require(layer.title.isNotBlank()) { "Layer '${layer.id}' in '${profile.key}' needs a title" }
                MapLayerTypes.validate(layer)
            }
            val presetKeys = profile.rasterPresets.map { it.key }
            require(presetKeys.size == presetKeys.toSet().size) {
                "Duplicate raster preset keys in profile '${profile.key}'"
            }
            profile.rasterPresets.forEach { preset ->
                require(preset.key.isNotBlank()) { "Raster preset in '${profile.key}' needs a key" }
                require(preset.title.isNotBlank()) { "Raster preset '${preset.key}' needs a title" }
                require(preset.colors.isNotEmpty()) { "Raster preset '${preset.key}' needs at least one colour" }
                preset.colors.forEach { hex ->
                    require(colorPattern.matches(hex)) { "Raster preset '${preset.key}' has invalid colour '$hex'" }
                }
                require(preset.hueRotate in 0.0..360.0) { "Raster preset '${preset.key}' hue_rotate must be 0..360" }
                require(preset.saturation in -1.0..1.0) { "Raster preset '${preset.key}' saturation must be -1..1" }
                require(preset.contrast in -1.0..1.0) { "Raster preset '${preset.key}' contrast must be -1..1" }
                if (preset.gradient.isNotEmpty()) {
                    require(preset.gradient.size >= 2) {
                        "Raster preset '${preset.key}' gradient needs at least two stops"
                    }
                    require(preset.gradient.zipWithNext().all { (a, b) -> a.offset < b.offset }) {
                        "Raster preset '${preset.key}' gradient stops must be in ascending offset order"
                    }
                    preset.gradient.forEach { stop ->
                        require(stop.offset in 0.0..1.0) {
                            "Raster preset '${preset.key}' gradient offset must be 0..1"
                        }
                        require(colorPattern.matches(stop.colorHex)) {
                            "Raster preset '${preset.key}' has invalid gradient colour '${stop.colorHex}'"
                        }
                        require(stop.alpha in 0.0..1.0) {
                            "Raster preset '${preset.key}' gradient alpha must be 0..1"
                        }
                    }
                }
            }
            profile.layers.forEach { layer ->
                val config = layer.config as? RasterLayerConfig ?: return@forEach
                config.colorPreset?.let { key ->
                    require(key in presetKeys) {
                        "Raster layer '${layer.id}' references unknown color_preset '$key'"
                    }
                }
            }
            val poiCategoryKeys = profile.poiCategories.map { it.key }
            require(poiCategoryKeys.size == poiCategoryKeys.toSet().size) {
                "Duplicate POI category keys in profile '${profile.key}'"
            }
            profile.poiCategories.forEach { category ->
                require(category.key.isNotBlank()) { "POI category in '${profile.key}' needs a key" }
                require(category.title.isNotBlank()) { "POI category '${category.key}' needs a title" }
                require(category.kinds.isNotEmpty() && category.kinds.all { it.isNotBlank() }) {
                    "POI category '${category.key}' needs non-blank kinds"
                }
                require(category.icon in PoiLayerConfig.ICON_KEYS) {
                    "POI category '${category.key}' has unknown icon '${category.icon}'"
                }
                require(colorPattern.matches(category.color)) {
                    "POI category '${category.key}' has invalid color '${category.color}'"
                }
            }
            profile.layers.forEach { layer ->
                val config = layer.config as? PoiLayerConfig ?: return@forEach
                config.categories.forEach { category ->
                    require(category in poiCategoryKeys) {
                        "POI layer '${layer.id}' references unknown category '$category'"
                    }
                }
            }
            validateMapTheme(profile)
            validateOffline(profile.offline)
            profile.legends.forEach { legend ->
                require(legend.title.isNotBlank()) { "Sport profile '${profile.key}' has a legend without a title" }
                require(legend.attribute.isNotBlank()) { "Legend '${legend.title}' needs an attribute" }
                require(legend.grades.isNotEmpty()) { "Legend '${legend.title}' needs at least one grade" }
                legend.grades.forEach { grade ->
                    require(grade.label.isNotBlank()) { "Grade ${grade.level} in '${legend.title}' needs a label" }
                    require(colorPattern.matches(grade.colorHex)) { "Grade '${grade.label}' has invalid color '${grade.colorHex}'" }
                    grade.labelColorHex?.let {
                        require(colorPattern.matches(it)) { "Grade '${grade.label}' has invalid label_color_hex '$it'" }
                    }
                }
            }
        }
    }
}
