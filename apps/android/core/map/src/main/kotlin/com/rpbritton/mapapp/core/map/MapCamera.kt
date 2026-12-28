package com.rpbritton.mapapp.core.map

import kotlin.math.abs

/** Pure camera helpers shared by the controller and unit tests. */
data class HillshadeSettings(
    val flat: Float = MapCamera.HILLSHADE_FLAT,
    val tilted: Float = MapCamera.HILLSHADE_TILTED,
    val referenceTilt: Float = MapCamera.REFERENCE_TILT.toFloat(),
)

object MapCamera {
    /** Tilt at which hillshade relief reaches its saturated maximum. */
    const val REFERENCE_TILT = 55.0

    /** Maximum pitch allowed by the map (kept just under MapLibre's default 60). */
    const val MAX_TILT = 58.0

    /** Hillshade exaggeration on a flat map (matches base.json). */
    const val HILLSHADE_FLAT = 0.18f

    /** Stronger relief used when tilted to [REFERENCE_TILT] and beyond. */
    const val HILLSHADE_TILTED = 0.78f

    /** Degrees within this tolerance of north count as "north up". */
    const val NORTH_TOLERANCE = 1f

    /** Maps any angle to (-180, 180]. */
    fun normalizeBearing(degrees: Double): Float {
        val wrapped = ((degrees + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return if (wrapped == -180.0) 180f else wrapped.toFloat()
    }

    fun isRotated(bearing: Float, tolerance: Float = NORTH_TOLERANCE): Boolean =
        abs(normalizeBearing(bearing.toDouble())) > tolerance

    /** Scales hillshade relief from the quiet flat level up as the user tilts the map. */
    fun hillshadeExaggeration(tilt: Float): Float =
        hillshadeExaggeration(tilt, HillshadeSettings())

    /** Uses profile-configured flat/tilted relief values and reference tilt. */
    fun hillshadeExaggeration(tilt: Float, settings: HillshadeSettings): Float {
        val reference = settings.referenceTilt.coerceAtLeast(1f)
        val fraction = (tilt / reference).coerceIn(0f, 1f)
        return settings.flat + (settings.tilted - settings.flat) * fraction
    }
}
