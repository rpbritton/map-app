package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Line-placed direction chevrons for one-way vector attributes (OSM trails by default). */
@Serializable
@SerialName("arrows")
data class ArrowsLayerConfig(
    val source: String = SOURCE_OSM_ONEWAY,
    val opacity: Double = 0.62,
    val spacingPx: Int? = null,
    val vectorLayer: String = "trail",
    val attribute: String = "oneway",
    val color: String = "#7A7F85",
    val outlineColor: String = "#3F4247",
    val iconSizeScale: Double = 1.0,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.ARROWS

    companion object {
        const val SOURCE_OSM_ONEWAY = "osm_oneway"
    }
}

object ArrowsLayerType : MapLayerType {
    override val kind = MapLayerKind.ARROWS
    override val defaultTitle = "OSM arrows"
    private val colorPattern = Regex("^#[0-9A-Fa-f]{6}$")

    override fun parse(id: String, settings: YamlMap): ArrowsLayerConfig = ArrowsLayerConfig(
        source = settings.optStr("source") ?: ArrowsLayerConfig.SOURCE_OSM_ONEWAY,
        opacity = (settings.optNumber("opacity") ?: 0.62).toDouble(),
        spacingPx = settings.optNumber("spacing_px")?.toInt(),
        vectorLayer = settings.optStr("vector_layer") ?: "trail",
        attribute = settings.optStr("attribute") ?: "oneway",
        color = settings.optStr("color") ?: "#7A7F85",
        outlineColor = settings.optStr("outline_color") ?: "#3F4247",
        iconSizeScale = (settings.optNumber("icon_size_scale") ?: 1.0).toDouble(),
    )

    override fun validate(id: String, config: MapLayerConfig) {
        val arrows = config as ArrowsLayerConfig
        require(arrows.source == ArrowsLayerConfig.SOURCE_OSM_ONEWAY) {
            "Arrow layer '$id' has unknown source '${arrows.source}'"
        }
        require(arrows.opacity in 0.0..1.0) { "Arrow layer '$id' opacity must be between 0 and 1" }
        arrows.spacingPx?.let { require(it > 0) { "Arrow layer '$id' spacing_px must be positive" } }
        require(arrows.vectorLayer.isNotBlank()) { "Arrow layer '$id' vector_layer must not be blank" }
        require(arrows.attribute.isNotBlank()) { "Arrow layer '$id' attribute must not be blank" }
        require(colorPattern.matches(arrows.color)) { "Arrow layer '$id' color must be #RRGGBB" }
        require(colorPattern.matches(arrows.outlineColor)) { "Arrow layer '$id' outline_color must be #RRGGBB" }
        require(arrows.iconSizeScale in 0.25..4.0) { "Arrow layer '$id' icon_size_scale must be 0.25..4" }
    }

    override fun defaultConfig(profile: SportProfile): ArrowsLayerConfig = ArrowsLayerConfig()

    override fun subtitle(config: MapLayerConfig): String {
        val arrows = config as ArrowsLayerConfig
        return "One-way arrows · ${arrows.vectorLayer}.${arrows.attribute}"
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val arrows = config as ArrowsLayerConfig
        return buildMap {
            put("source", arrows.source)
            put("opacity", arrows.opacity)
            arrows.spacingPx?.let { put("spacing_px", it) }
            if (arrows.vectorLayer != "trail") put("vector_layer", arrows.vectorLayer)
            if (arrows.attribute != "oneway") put("attribute", arrows.attribute)
            if (arrows.color != "#7A7F85") put("color", arrows.color)
            if (arrows.outlineColor != "#3F4247") put("outline_color", arrows.outlineColor)
            if (arrows.iconSizeScale != 1.0) put("icon_size_scale", arrows.iconSizeScale)
        }
    }
}
