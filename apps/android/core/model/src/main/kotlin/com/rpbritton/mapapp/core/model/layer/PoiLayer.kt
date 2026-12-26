package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.PoiCategories
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One generic POI group: selected categories rendered with a single icon/color and optional labels. */
@Serializable
@SerialName("pois")
data class PoiLayerConfig(
    val categories: List<String> = ALL_CATEGORIES,
    val icon: String = ICON_POI,
    val color: String = DEFAULT_COLOR,
    val showLabels: Boolean = true,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.POIS

    companion object {
        const val CATEGORY_WATER = "water"
        const val ICON_POI = "poi"
        const val ICON_WATER = "water"
        const val DEFAULT_COLOR = "#40566A"

        val GENERIC_CATEGORIES = listOf("parking", "viewpoint", "shelter", "hut", "picnic", "camp", "bike_repair")
        val ALL_CATEGORIES = listOf(CATEGORY_WATER) + GENERIC_CATEGORIES
        val ICON_KEYS = listOf(
            ICON_POI, ICON_WATER, "parking", "viewpoint", "shelter", "hut", "picnic", "camp", "bike_repair", "spring",
        )
        val ICON_TITLES = mapOf(
            ICON_POI to "Generic",
            ICON_WATER to "Water drop",
            "parking" to "Parking",
            "viewpoint" to "Viewpoint",
            "shelter" to "Shelter",
            "hut" to "Hut",
            "picnic" to "Picnic",
            "camp" to "Camp",
            "bike_repair" to "Bike repair",
            "spring" to "Spring",
        )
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
            "poi" to DEFAULT_COLOR,
        )
        val COLOR_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")

        fun defaultIconFor(categories: List<String>): String {
            if (categories.size == 1) {
                val category = PoiCategories.byKey[categories.single()]
                if (category != null) return category.icon
            }
            return ICON_POI
        }

        fun defaultColorFor(categories: List<String>, icon: String): String {
            if (categories.size == 1) {
                PoiCategories.byKey[categories.single()]?.let { return it.color }
            }
            return DEFAULT_COLORS[icon] ?: DEFAULT_COLOR
        }
    }
}

object PoiLayerType : MapLayerType {
    override val kind = MapLayerKind.POIS
    override val defaultTitle = "POIs"

    override fun parse(id: String, settings: YamlMap): PoiLayerConfig {
        val rawCategories = settings.optList("categories")
        val categories = if (rawCategories.isEmpty()) {
            PoiLayerConfig.ALL_CATEGORIES
        } else {
            rawCategories.map { it?.toString()?.trim()?.lowercase()?.takeIf(String::isNotEmpty) ?: error("Null POI category") }
        }
        val icon = (settings.optStr("icon") ?: PoiLayerConfig.defaultIconFor(categories)).lowercase()
        val color = (settings.optStr("color") ?: PoiLayerConfig.defaultColorFor(categories, icon)).trim()
        return PoiLayerConfig(
            categories = categories,
            icon = icon,
            color = color,
            showLabels = settings.optBool("show_labels") ?: true,
        )
    }

    override fun validate(id: String, config: MapLayerConfig) {
        val poi = config as PoiLayerConfig
        require(poi.categories.isNotEmpty()) { "POI layer '$id' needs at least one category" }
        poi.categories.forEach { category ->
            require(category.isNotBlank()) { "POI layer '$id' has a blank category" }
        }
        require(poi.icon in PoiLayerConfig.ICON_KEYS) { "POI layer '$id' has unknown icon '${poi.icon}'" }
        require(PoiLayerConfig.COLOR_PATTERN.matches(poi.color)) { "POI layer '$id' color must be #RRGGBB" }
    }

    override fun defaultConfig(profile: SportProfile): PoiLayerConfig = PoiLayerConfig(
        categories = profile.poiCategories.takeIf { it.isNotEmpty() }?.map { it.key } ?: PoiLayerConfig.ALL_CATEGORIES,
    )

    override fun subtitle(config: MapLayerConfig): String {
        val poi = config as PoiLayerConfig
        val label = if (poi.categories == PoiLayerConfig.ALL_CATEGORIES) {
            "all categories"
        } else {
            poi.categories.joinToString { it.replace('_', ' ') }
        }
        return "POIs · $label"
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val poi = config as PoiLayerConfig
        return buildMap {
            put("categories", poi.categories)
            put("icon", poi.icon)
            put("color", poi.color)
            put("show_labels", poi.showLabels)
        }
    }
}
