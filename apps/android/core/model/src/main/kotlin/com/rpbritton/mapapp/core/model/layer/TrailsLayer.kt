package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Trail rendering driven by an asset style fragment and the active (auto) difficulty mapping. */
@Serializable
@SerialName("trails")
data class TrailsLayerConfig(
    val styleAsset: String,
    val showLabels: Boolean = true,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.TRAILS
}

object TrailsLayerType : MapLayerType {
    override val kind = MapLayerKind.TRAILS
    override val defaultTitle = "Trails"

    override fun parse(id: String, settings: YamlMap): TrailsLayerConfig = TrailsLayerConfig(
        styleAsset = settings.str("style_asset"),
        showLabels = settings.optBool("show_labels") ?: true,
    )

    override fun validate(id: String, config: MapLayerConfig) {
        val trails = config as TrailsLayerConfig
        require(trails.styleAsset.isNotBlank()) { "Trail layer '$id' needs a style_asset" }
    }

    override fun defaultConfig(profile: SportProfile): TrailsLayerConfig = TrailsLayerConfig(
        styleAsset = profile.layers.firstNotNullOfOrNull { (it.config as? TrailsLayerConfig)?.styleAsset }
            ?: "map_style/profile_mtb.json",
    )

    override fun subtitle(config: MapLayerConfig): String {
        val trails = config as TrailsLayerConfig
        return "Trails · ${trails.styleAsset.substringAfterLast('/').removeSuffix(".json")}"
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val trails = config as TrailsLayerConfig
        return mapOf(
            "style_asset" to trails.styleAsset,
            "show_labels" to trails.showLabels,
        )
    }
}
