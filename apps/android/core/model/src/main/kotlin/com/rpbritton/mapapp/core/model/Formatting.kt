package com.rpbritton.mapapp.core.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Distance/elevation display units chosen per profile. */
enum class DistanceUnits(val key: String) {
    METRIC("metric"),
    IMPERIAL("imperial");

    companion object {
        fun parse(raw: String?): DistanceUnits? = when (raw?.trim()?.lowercase()) {
            "metric", "km", "kilometers", "kilometres" -> METRIC
            "imperial", "mi", "miles", "feet", "ft" -> IMPERIAL
            else -> null
        }
    }
}

/** Human-friendly formatting shared by cards, charts, detail screens and the offline UI. */
object RouteFormat {
    fun distance(metres: Double, units: DistanceUnits = DistanceUnits.METRIC): String =
        if (units == DistanceUnits.IMPERIAL) {
            val miles = metres / 1609.344
            if (miles >= 0.1) String.format(Locale.US, "%.2f mi", miles)
            else "${(metres * 3.28084).roundToInt()} ft"
        } else if (metres >= 1000) {
            String.format(Locale.US, "%.1f km", metres / 1000.0)
        } else {
            "${metres.roundToInt()} m"
        }

    fun elevation(metres: Double?, units: DistanceUnits = DistanceUnits.METRIC): String = when {
        metres == null -> "—"
        units == DistanceUnits.IMPERIAL -> "${(metres * 3.28084).roundToInt()} ft"
        else -> "${Math.round(metres)} m"
    }

    fun ascent(metres: Double, units: DistanceUnits = DistanceUnits.METRIC): String =
        if (units == DistanceUnits.IMPERIAL) {
            "${(metres * 3.28084).roundToInt()} ft"
        } else if (abs(metres) >= 1000) {
            String.format(Locale.US, "%.0f m", metres)
        } else {
            "${metres.roundToInt()} m"
        }

    /** Signed gain/loss pair, e.g. `+120 m / −80 m` or `+394 ft / −262 ft`. */
    fun elevationChange(ascentM: Double, descentM: Double, units: DistanceUnits = DistanceUnits.METRIC): String {
        val up = ascentM.coerceAtLeast(0.0)
        val down = descentM.coerceAtLeast(0.0)
        return if (units == DistanceUnits.IMPERIAL) {
            "+${(up * 3.28084).roundToInt()} ft / −${(down * 3.28084).roundToInt()} ft"
        } else {
            "+${up.roundToInt()} m / −${down.roundToInt()} m"
        }
    }

    fun bytes(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
        bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }
}
