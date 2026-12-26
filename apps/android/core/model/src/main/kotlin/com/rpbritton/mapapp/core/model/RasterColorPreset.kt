package com.rpbritton.mapapp.core.model

/** One stop in an intensity-to-color ramp used to colorize grayscale raster tiles. */
data class RasterColorStop(
    val offset: Double,
    val colorHex: String,
    /** Alpha at this stop, 0..1. */
    val alpha: Double = 1.0,
)

/**
 * Pure interpolation for grayscale raster colorization. Tile pixels carry intensity in the red
 * channel (0..255); the ramp maps that to an ARGB colour including alpha. Kept free of Android
 * types so the gradient math is unit-testable.
 */
object RasterGradient {
    data class Stop(
        val offset: Double,
        val red: Double,
        val green: Double,
        val blue: Double,
        val alpha: Double,
    )

    /** Pre-parsed ramp; reuse this across all pixels of a tile to avoid per-pixel allocations. */
    class Prepared(stops: List<RasterColorStop>) {
        private val stops: List<Stop> = stops.sortedBy { it.offset }.map { stop ->
            val value = hex(stop.colorHex)
            Stop(
                offset = stop.offset,
                red = ((value shr 16) and 0xFF).toDouble(),
                green = ((value shr 8) and 0xFF).toDouble(),
                blue = (value and 0xFF).toDouble(),
                alpha = stop.alpha.coerceIn(0.0, 1.0),
            )
        }

        fun argb(intensity: Double): Int {
            if (stops.isEmpty()) return 0
            val t = intensity.coerceIn(0.0, 1.0)
            if (t <= stops.first().offset) return toArgb(stops.first())
            if (t >= stops.last().offset) return toArgb(stops.last())
            var index = 0
            while (index < stops.lastIndex - 1 && t > stops[index + 1].offset) index++
            val a = stops[index]
            val b = stops[index + 1]
            val span = (b.offset - a.offset).takeIf { it > 1e-9 } ?: 1.0
            val f = ((t - a.offset) / span).coerceIn(0.0, 1.0)
            val r = (a.red + (b.red - a.red) * f).roundToInt().coerceIn(0, 255)
            val g = (a.green + (b.green - a.green) * f).roundToInt().coerceIn(0, 255)
            val bl = (a.blue + (b.blue - a.blue) * f).roundToInt().coerceIn(0, 255)
            val alpha = (a.alpha + (b.alpha - a.alpha) * f).coerceIn(0.0, 1.0)
            return (alpha * 255.0).roundToInt().coerceIn(0, 255).shl(24) or
                (r shl 16) or (g shl 8) or bl
        }

        private fun toArgb(stop: Stop): Int {
            val alpha = (stop.alpha * 255.0).roundToInt().coerceIn(0, 255)
            return (alpha shl 24) or
                (stop.red.roundToInt().coerceIn(0, 255) shl 16) or
                (stop.green.roundToInt().coerceIn(0, 255) shl 8) or
                stop.blue.roundToInt().coerceIn(0, 255)
        }
    }

    fun prepare(stops: List<RasterColorStop>): Prepared = Prepared(stops)

    fun argb(stops: List<RasterColorStop>, intensity: Double): Int = Prepared(stops).argb(intensity)

    private fun hex(hex: String): Int {
        val clean = hex.trim().removePrefix("#")
        return if (clean.length < 6) 0 else clean.substring(0, 6).toIntOrNull(16) ?: 0
    }

    private fun Double.roundToInt(): Int = kotlin.math.round(this).toInt()
}

/**
 * A profile-defined raster color preset. MapLibre filters (hue/saturation/contrast) approximate
 * the palette while [colors] supplies the UI swatch gradient. A non-empty [gradient] instead
 * colorizes grayscale intensity tiles client-side in the tile server (e.g. Strava weekly heatmaps).
 */
data class RasterColorPreset(
    val key: String,
    val title: String,
    /** Gradient stops shown in the layer settings swatch (light/start to dark/end). */
    val colors: List<String>,
    val hueRotate: Double = 0.0,
    val saturation: Double = 0.0,
    val contrast: Double = 0.0,
    /** Optional intensity ramp for grayscale PNG tiles; empty leaves tiles unchanged. */
    val gradient: List<RasterColorStop> = emptyList(),
)

object RasterColorPresets {
    /** Fallback presets for imported/older profiles that do not declare `raster_presets`. */
    val DEFAULTS: List<RasterColorPreset> = listOf(
        RasterColorPreset(
            key = "orange",
            title = "Orange",
            colors = listOf("#FFE08A", "#FF9F1C", "#E63946"),
            hueRotate = 0.0,
            saturation = 0.10,
            contrast = 0.05,
        ),
        RasterColorPreset(
            key = "blue",
            title = "Blue",
            colors = listOf("#D6E9FF", "#3B82F6", "#0B2E6F"),
            hueRotate = 215.0,
            saturation = 0.35,
            contrast = 0.10,
        ),
        RasterColorPreset(
            key = "purple",
            title = "Purple",
            colors = listOf("#E9D5FF", "#9333EA", "#3B0764"),
            hueRotate = 270.0,
            saturation = 0.25,
            contrast = 0.10,
        ),
        RasterColorPreset(
            key = "sunset",
            title = "Sunset",
            colors = listOf("#FDE68A", "#FB7185", "#7C3AED"),
            hueRotate = 330.0,
            saturation = 0.20,
            contrast = 0.05,
        ),
        RasterColorPreset(
            key = "pink",
            title = "Pink",
            colors = listOf("#FCE7F3", "#EC4899", "#831843"),
            hueRotate = 300.0,
            saturation = 0.15,
            contrast = 0.05,
        ),
        RasterColorPreset(
            key = "contrast",
            title = "Contrast",
            colors = listOf("#FFFFFF", "#2563EB", "#020617"),
            hueRotate = 200.0,
            saturation = -0.35,
            contrast = 0.35,
        ),
        RasterColorPreset(
            key = "weekly",
            title = "Weekly rainbow",
            colors = listOf("#0033A0", "#00EEFF", "#44FF67", "#FFE100", "#FF2700"),
            hueRotate = 0.0,
            saturation = 0.0,
            contrast = 0.0,
            gradient = weeklyRainbowStops(),
        ),
    )

    /** Strava's weekly heatmap intensity ramp (transparent low end to red high end). */
    fun weeklyRainbowStops(): List<RasterColorStop> = listOf(
        RasterColorStop(0.0, "#FFFFFF", 0.0),
        RasterColorStop(0.125, "#0000AB", 28.0 / 255.0),
        RasterColorStop(0.251, "#0050FF", 82.0 / 255.0),
        RasterColorStop(0.376, "#00EEFF", 152.0 / 255.0),
        RasterColorStop(0.502, "#44FF67", 161.0 / 255.0),
        RasterColorStop(0.627, "#FFE100", 161.0 / 255.0),
        RasterColorStop(0.753, "#FF2700", 161.0 / 255.0),
        RasterColorStop(0.878, "#FF0000", 161.0 / 255.0),
        RasterColorStop(0.941, "#F40000", 161.0 / 255.0),
        RasterColorStop(1.0, "#DF0000", 161.0 / 255.0),
    )
}
