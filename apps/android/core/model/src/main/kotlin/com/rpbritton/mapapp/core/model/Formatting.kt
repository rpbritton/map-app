package com.rpbritton.mapapp.core.model

import java.util.Locale
import kotlin.math.abs

/** Human-friendly formatting shared by cards, charts, detail screens and the offline UI. */
object RouteFormat {
    fun distance(metres: Double): String =
        if (metres >= 1000) String.format(Locale.US, "%.1f km", metres / 1000.0)
        else "${metres.toInt()} m"

    fun elevation(metres: Double?): String = if (metres == null) "—" else "${Math.round(metres)} m"

    fun ascent(metres: Double): String =
        if (abs(metres) >= 1000) String.format(Locale.US, "%.0f m", metres) else "${metres.toInt()} m"

    fun bytes(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
        bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }
}
