package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.HeatmapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerTypes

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
    /** Strava-like heatmap colour presets defined by this profile YAML. */
    val heatmapPresets: List<HeatmapPreset> = HeatmapPresets.DEFAULTS,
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

        /** Key stored in settings before any profile has been chosen. */
        const val DEFAULT_KEY = "mtb"
        const val AUTO_MAPPING_KEY = "auto"
        const val DEFAULT_MAPPING_KEY = "global"

        /**
         * Parses the single profiles file (`profiles:` list) or a standalone profile document.
         * Top-level `heatmap_presets` are shared defaults; a profile may declare its own.
         */
        fun parseYaml(profilesYaml: String, difficultyMappingsYaml: String = ""): SportProfileCatalog {
            require(profilesYaml.isNotBlank()) { "At least one profile YAML is required" }
            val root = loadYamlMap(profilesYaml)
            val sharedPresets = root.optList("heatmap_presets")
                .takeIf { it.isNotEmpty() }
                ?.map { parseHeatmapPreset(it) }
                ?: HeatmapPresets.DEFAULTS
            val profileNodes = root.optList("profiles")
            val docs = if (profileNodes.isNotEmpty()) {
                profileNodes.map { parseProfileDoc(asYamlMap(it, "profile"), sharedPresets) }
            } else {
                listOf(parseProfileDoc(root, sharedPresets))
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

        private fun parseProfileDoc(root: YamlMap, sharedPresets: List<HeatmapPreset>): ProfileDoc {
            val presets = root.optList("heatmap_presets")
                .takeIf { it.isNotEmpty() }
                ?.map { parseHeatmapPreset(it) }
                ?: sharedPresets
            val profile = SportProfile(
                key = root.str("key"),
                title = root.str("title"),
                tagline = root.optStr("tagline").orEmpty(),
                icon = root.optStr("icon") ?: "route",
                mapHint = root.optStr("map_hint").orEmpty(),
                legends = root.optList("legends").map { parseLegend(it) },
                layers = root.optList("layers").map { parseLayer(it) },
                heatmapPresets = presets,
            )
            return ProfileDoc(profile, root.optBool("default") ?: false)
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

        private fun parseHeatmapPreset(raw: Any?): HeatmapPreset {
            val map = asYamlMap(raw, "heatmap preset")
            return HeatmapPreset(
                key = map.str("key"),
                title = map.str("title"),
                colors = map.optList("colors").map { it?.toString()?.trim().orEmpty() },
                hueRotate = (map.optNumber("hue_rotate") ?: 0).toDouble(),
                saturation = (map.optNumber("saturation") ?: 0).toDouble(),
                contrast = (map.optNumber("contrast") ?: 0).toDouble(),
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
            val presetKeys = profile.heatmapPresets.map { it.key }
            require(presetKeys.size == presetKeys.toSet().size) {
                "Duplicate heatmap preset keys in profile '${profile.key}'"
            }
            profile.heatmapPresets.forEach { preset ->
                require(preset.key.isNotBlank()) { "Heatmap preset in '${profile.key}' needs a key" }
                require(preset.title.isNotBlank()) { "Heatmap preset '${preset.key}' needs a title" }
                require(preset.colors.isNotEmpty()) { "Heatmap preset '${preset.key}' needs at least one colour" }
                preset.colors.forEach { hex ->
                    require(colorPattern.matches(hex)) { "Heatmap preset '${preset.key}' has invalid colour '$hex'" }
                }
                require(preset.hueRotate in 0.0..360.0) { "Heatmap preset '${preset.key}' hue_rotate must be 0..360" }
                require(preset.saturation in -1.0..1.0) { "Heatmap preset '${preset.key}' saturation must be -1..1" }
                require(preset.contrast in -1.0..1.0) { "Heatmap preset '${preset.key}' contrast must be -1..1" }
            }
            profile.layers.forEach { layer ->
                val config = layer.config as? HeatmapLayerConfig ?: return@forEach
                config.colorPreset?.let { key ->
                    require(key in presetKeys) {
                        "Heatmap layer '${layer.id}' references unknown color_preset '$key'"
                    }
                }
            }
            profile.legends.forEach { legend ->
                require(legend.title.isNotBlank()) { "Sport profile '${profile.key}' has a legend without a title" }
                require(legend.attribute.isNotBlank()) { "Legend '${legend.title}' needs an attribute" }
                require(legend.grades.isNotEmpty()) { "Legend '${legend.title}' needs at least one grade" }
                legend.grades.forEach { grade ->
                    require(grade.label.isNotBlank()) { "Grade ${grade.level} in '${legend.title}' needs a label" }
                    require(colorPattern.matches(grade.colorHex)) { "Grade '${grade.label}' has invalid color '${grade.colorHex}'" }
                }
            }
        }
    }
}
