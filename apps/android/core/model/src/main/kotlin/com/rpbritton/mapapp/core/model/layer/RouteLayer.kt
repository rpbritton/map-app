package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The selected route highlight; its stack position decides whether trails draw over it. */
@Serializable
@SerialName("route")
data class RouteLayerConfig(
    val opacity: Double = 0.82,
    val showArrows: Boolean = true,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.ROUTE
}

object RouteLayerType : MapLayerType {
    override val kind = MapLayerKind.ROUTE
    override val defaultTitle = "Route"

    override fun parse(id: String, settings: YamlMap): RouteLayerConfig = RouteLayerConfig(
        opacity = (settings.optNumber("opacity") ?: 0.82).toDouble(),
        showArrows = settings.optBool("show_arrows") ?: true,
    )

    override fun validate(id: String, config: MapLayerConfig) {
        val route = config as RouteLayerConfig
        require(route.opacity in 0.0..1.0) { "Route layer '$id' opacity must be between 0 and 1" }
    }

    override fun defaultConfig(profile: SportProfile): RouteLayerConfig = RouteLayerConfig()

    override fun subtitle(config: MapLayerConfig): String = "Route highlight & arrows"

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val route = config as RouteLayerConfig
        return mapOf(
            "opacity" to route.opacity,
            "show_arrows" to route.showArrows,
        )
    }
}
