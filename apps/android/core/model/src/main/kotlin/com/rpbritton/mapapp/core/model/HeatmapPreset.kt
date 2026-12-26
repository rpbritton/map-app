package com.rpbritton.mapapp.core.model

/**
 * A profile-defined heatmap colour preset. Strava-like palettes are approximated on raster
 * overlays with MapLibre's raster colour filters while [colors] supplies the UI swatch gradient.
 */
data class HeatmapPreset(
    val key: String,
    val title: String,
    /** Gradient stops shown in the layer settings swatch (light/start to dark/end). */
    val colors: List<String>,
    val hueRotate: Double = 0.0,
    val saturation: Double = 0.0,
    val contrast: Double = 0.0,
)

object HeatmapPresets {
    /** Fallback presets for imported/older profiles that do not declare `heatmap_presets`. */
    val DEFAULTS: List<HeatmapPreset> = listOf(
        HeatmapPreset(
            key = "orange",
            title = "Orange",
            colors = listOf("#FFE08A", "#FF9F1C", "#E63946"),
            hueRotate = 0.0,
            saturation = 0.10,
            contrast = 0.05,
        ),
        HeatmapPreset(
            key = "blue",
            title = "Blue",
            colors = listOf("#D6E9FF", "#3B82F6", "#0B2E6F"),
            hueRotate = 215.0,
            saturation = 0.35,
            contrast = 0.10,
        ),
        HeatmapPreset(
            key = "purple",
            title = "Purple",
            colors = listOf("#E9D5FF", "#9333EA", "#3B0764"),
            hueRotate = 270.0,
            saturation = 0.25,
            contrast = 0.10,
        ),
        HeatmapPreset(
            key = "sunset",
            title = "Sunset",
            colors = listOf("#FDE68A", "#FB7185", "#7C3AED"),
            hueRotate = 330.0,
            saturation = 0.20,
            contrast = 0.05,
        ),
        HeatmapPreset(
            key = "pink",
            title = "Pink",
            colors = listOf("#FCE7F3", "#EC4899", "#831843"),
            hueRotate = 300.0,
            saturation = 0.15,
            contrast = 0.05,
        ),
        HeatmapPreset(
            key = "contrast",
            title = "Contrast",
            colors = listOf("#FFFFFF", "#2563EB", "#020617"),
            hueRotate = 200.0,
            saturation = -0.35,
            contrast = 0.35,
        ),
    )
}
