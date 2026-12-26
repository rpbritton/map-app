package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Line-placed direction chevrons for OSM one-way trail attributes. */
@Serializable
@SerialName("arrows")
data class ArrowsLayerConfig(
    val source: String = SOURCE_OSM_ONEWAY,
    val opacity: Double = 0.62,
    val spacingPx: Int? = null,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.ARROWS

    companion object {
        const val SOURCE_OSM_ONEWAY = "osm_oneway"
    }
}

object ArrowsLayerType : MapLayerType {
    override val kind = MapLayerKind.ARROWS
    override val defaultTitle = "OSM arrows"

    override fun parse(id: String, settings: YamlMap): ArrowsLayerConfig = ArrowsLayerConfig(
        source = settings.optStr("source") ?: ArrowsLayerConfig.SOURCE_OSM_ONEWAY,
        opacity = (settings.optNumber("opacity") ?: 0.62).toDouble(),
        spacingPx = settings.optNumber("spacing_px")?.toInt(),
    )

    override fun validate(id: String, config: MapLayerConfig) {
        val arrows = config as ArrowsLayerConfig
        require(arrows.source == ArrowsLayerConfig.SOURCE_OSM_ONEWAY) {
            "Arrow layer '$id' has unknown source '${arrows.source}'"
        }
        require(arrows.opacity in 0.0..1.0) { "Arrow layer '$id' opacity must be between 0 and 1" }
        arrows.spacingPx?.let { require(it > 0) { "Arrow layer '$id' spacing_px must be positive" } }
    }

    override fun defaultConfig(profile: SportProfile): ArrowsLayerConfig = ArrowsLayerConfig()

    override fun subtitle(config: MapLayerConfig): String = "OSM one-way arrows"

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val arrows = config as ArrowsLayerConfig
        return buildMap {
            put("source", arrows.source)
            put("opacity", arrows.opacity)
            arrows.spacingPx?.let { put("spacing_px", it) }
        }
    }
}
