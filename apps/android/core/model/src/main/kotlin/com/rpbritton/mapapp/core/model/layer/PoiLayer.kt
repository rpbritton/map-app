package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** OSM POI layer filtered to one or more categories, with optional per-category marker colours. */
@Serializable
@SerialName("pois")
data class PoiLayerConfig(
    val categories: List<String> = listOf(CATEGORY_WATER),
    val showLabels: Boolean = true,
    val colors: Map<String, String> = emptyMap(),
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.POIS

    fun colorFor(category: String): String? = colors[category]

    companion object {
        const val CATEGORY_WATER = "water"
        val GENERIC_CATEGORIES = listOf("parking", "viewpoint", "shelter", "hut", "picnic", "camp", "bike_repair")
        val ALL_CATEGORIES = listOf(CATEGORY_WATER) + GENERIC_CATEGORIES
        val DEFAULT_COLORS = mapOf(
            CATEGORY_WATER to "#0F7FA8",
            "spring" to "#14A3B8",
            "parking" to "#262A2E",
            "viewpoint" to "#40566A",
            "shelter" to "#6C4D38",
            "hut" to "#6C4D38",
            "picnic" to "#6C4D38",
            "camp" to "#2E6A3C",
            "bike_repair" to "#2E8B57",
        )
        val COLOR_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")
    }
}

object PoiLayerType : MapLayerType {
    override val kind = MapLayerKind.POIS
    override val defaultTitle = "POIs"

    override fun parse(id: String, settings: YamlMap): PoiLayerConfig {
        val categories = settings.optList("categories").map { it?.toString() ?: error("Null POI category") }
        return PoiLayerConfig(
            categories = categories,
            showLabels = settings.optBool("show_labels") ?: true,
            colors = settings.optStringMap("colors").mapValues { it.value.trim() },
        )
    }

    override fun validate(id: String, config: MapLayerConfig) {
        val poi = config as PoiLayerConfig
        require(poi.categories.isNotEmpty()) { "POI layer '$id' needs at least one category" }
        poi.categories.forEach { category ->
            require(category in PoiLayerConfig.ALL_CATEGORIES) { "POI layer '$id' has unknown category '$category'" }
        }
        poi.colors.forEach { (category, hex) ->
            require(category in poi.categories) { "POI layer '$id' sets a colour for unselected category '$category'" }
            require(PoiLayerConfig.COLOR_PATTERN.matches(hex)) {
                "POI layer '$id' colour for '$category' must be #RRGGBB"
            }
        }
    }

    override fun defaultConfig(profile: SportProfile): PoiLayerConfig =
        PoiLayerConfig(categories = listOf(PoiLayerConfig.CATEGORY_WATER))

    override fun subtitle(config: MapLayerConfig): String {
        val poi = config as PoiLayerConfig
        return "POIs · ${poi.categories.joinToString { it.replace('_', ' ') }}"
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val poi = config as PoiLayerConfig
        return buildMap {
            put("categories", poi.categories)
            put("show_labels", poi.showLabels)
            if (poi.colors.isNotEmpty()) put("colors", poi.colors)
        }
    }
}
