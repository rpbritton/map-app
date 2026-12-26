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
    val color: String = "#FFB300",
    val dimmedOpacity: Double = 0.65,
    val widthScale: Double = 1.0,
    val arrowSpacingPx: Int = 60,
    val arrowColor: String = "#7A7F85",
    val arrowOutlineColor: String = "#3F4247",
    val arrowOpacity: Double = 0.62,
    val arrowSizeScale: Double = 1.0,
    val casingColor: String = "#FFFFFF",
    val casingWidth: Double = 8.0,
    val casingOpacity: Double = 0.9,
    val previewWidth: Double = 4.5,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.ROUTE
}

/** Config of the first route layer in the stack, or defaults when the profile has none. */
fun List<MapLayerInstance>.activeRouteConfig(): RouteLayerConfig =
    firstNotNullOfOrNull { it.config as? RouteLayerConfig } ?: RouteLayerConfig()

object RouteLayerType : MapLayerType {
    override val kind = MapLayerKind.ROUTE
    override val defaultTitle = "Route"
    private val colorPattern = Regex("^#[0-9A-Fa-f]{6}$")

    override fun parse(id: String, settings: YamlMap): RouteLayerConfig = RouteLayerConfig(
        opacity = (settings.optNumber("opacity") ?: 0.82).toDouble(),
        showArrows = settings.optBool("show_arrows") ?: true,
        color = settings.optStr("color") ?: "#FFB300",
        dimmedOpacity = (settings.optNumber("dimmed_opacity") ?: 0.65).toDouble(),
        widthScale = (settings.optNumber("width_scale") ?: 1.0).toDouble(),
        arrowSpacingPx = settings.optNumber("arrow_spacing_px")?.toInt() ?: 60,
        arrowColor = settings.optStr("arrow_color") ?: "#7A7F85",
        arrowOutlineColor = settings.optStr("arrow_outline_color") ?: "#3F4247",
        arrowOpacity = (settings.optNumber("arrow_opacity") ?: 0.62).toDouble(),
        arrowSizeScale = (settings.optNumber("arrow_size_scale") ?: 1.0).toDouble(),
        casingColor = settings.optStr("casing_color") ?: "#FFFFFF",
        casingWidth = (settings.optNumber("casing_width") ?: 8.0).toDouble(),
        casingOpacity = (settings.optNumber("casing_opacity") ?: 0.9).toDouble(),
        previewWidth = (settings.optNumber("preview_width") ?: 4.5).toDouble(),
    )

    override fun validate(id: String, config: MapLayerConfig) {
        val route = config as RouteLayerConfig
        require(route.opacity in 0.0..1.0) { "Route layer '$id' opacity must be between 0 and 1" }
        require(route.dimmedOpacity in 0.0..1.0) { "Route layer '$id' dimmed_opacity must be between 0 and 1" }
        require(route.arrowOpacity in 0.0..1.0) { "Route layer '$id' arrow_opacity must be between 0 and 1" }
        require(colorPattern.matches(route.color)) { "Route layer '$id' color must be #RRGGBB" }
        require(colorPattern.matches(route.arrowColor)) { "Route layer '$id' arrow_color must be #RRGGBB" }
        require(colorPattern.matches(route.arrowOutlineColor)) { "Route layer '$id' arrow_outline_color must be #RRGGBB" }
        require(colorPattern.matches(route.casingColor)) { "Route layer '$id' casing_color must be #RRGGBB" }
        require(route.casingWidth in 0.0..32.0) { "Route layer '$id' casing_width must be 0..32" }
        require(route.casingOpacity in 0.0..1.0) { "Route layer '$id' casing_opacity must be between 0 and 1" }
        require(route.previewWidth in 0.0..16.0) { "Route layer '$id' preview_width must be 0..16" }
        require(route.widthScale in 0.25..4.0) { "Route layer '$id' width_scale must be 0.25..4" }
        require(route.arrowSizeScale in 0.25..4.0) { "Route layer '$id' arrow_size_scale must be 0.25..4" }
        require(route.arrowSpacingPx > 0) { "Route layer '$id' arrow_spacing_px must be positive" }
    }

    override fun defaultConfig(profile: SportProfile): RouteLayerConfig = RouteLayerConfig()

    override fun subtitle(config: MapLayerConfig): String = "Route highlight & arrows"

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val route = config as RouteLayerConfig
        return buildMap {
            put("opacity", route.opacity)
            put("show_arrows", route.showArrows)
            if (route.color != "#FFB300") put("color", route.color)
            if (route.dimmedOpacity != 0.65) put("dimmed_opacity", route.dimmedOpacity)
            if (route.widthScale != 1.0) put("width_scale", route.widthScale)
            if (route.arrowSpacingPx != 60) put("arrow_spacing_px", route.arrowSpacingPx)
            if (route.arrowColor != "#7A7F85") put("arrow_color", route.arrowColor)
            if (route.arrowOutlineColor != "#3F4247") put("arrow_outline_color", route.arrowOutlineColor)
            if (route.arrowOpacity != 0.62) put("arrow_opacity", route.arrowOpacity)
            if (route.arrowSizeScale != 1.0) put("arrow_size_scale", route.arrowSizeScale)
            if (route.casingColor != "#FFFFFF") put("casing_color", route.casingColor)
            if (route.casingWidth != 8.0) put("casing_width", route.casingWidth)
            if (route.casingOpacity != 0.9) put("casing_opacity", route.casingOpacity)
            if (route.previewWidth != 4.5) put("preview_width", route.previewWidth)
        }
    }
}
