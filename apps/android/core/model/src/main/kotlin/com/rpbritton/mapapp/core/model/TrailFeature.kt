package com.rpbritton.mapapp.core.model

/** Difficulty grade resolved for a trail, ready to render as a badge. */
data class TrailDifficultyBadge(
    val title: String,
    val label: String,
    val colorHex: String,
)

/** OSM SAC hiking scale (`sac_scale`) mapped to the numeric T1..T6 grades used by sport legends. */
object SacScale {
    fun level(sac: String?): Int? = when (sac) {
        "hiking" -> 1
        "mountain_hiking" -> 2
        "demanding_mountain_hiking" -> 3
        "alpine_hiking" -> 4
        "demanding_alpine_hiking" -> 5
        "difficult_alpine_hiking" -> 6
        else -> null
    }
}

/**
 * Attributes of a rendered trail feature tapped on the map. Pure data so trail inspection is
 * unit-testable without MapLibre; [difficultyBadges] resolves grades through any sport profile's
 * legend, so every tagged difficulty is shown regardless of the active sport profile.
 */
data class TrailFeature(
    val name: String? = null,
    val trailClass: String? = null,
    val surface: String? = null,
    val mtbScale: Int? = null,
    val imba: Int? = null,
    val sac: String? = null,
    val oneway: Int? = null,
    val incline: String? = null,
    val visibility: String? = null,
) {
    fun displayName(): String = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Unnamed trail"

    fun classLabel(): String? = when (trailClass) {
        "path" -> "Path"
        "footway" -> "Footway"
        "track" -> "Track"
        "bridleway" -> "Bridleway"
        "steps" -> "Steps"
        "cycleway" -> "Cycleway"
        "pedestrian" -> "Pedestrian"
        else -> trailClass?.replace('_', ' ')
    }

    fun subtitle(): String = listOfNotNull(
        classLabel(),
        surface?.replace('_', ' ')?.takeIf { it.isNotBlank() },
    ).joinToString(" · ").ifBlank { "Trail" }

    fun difficultyBadges(
        catalog: SportProfileCatalog,
        mapping: DifficultyMapping = catalog.defaultDifficultyMapping,
        fallbackColorHex: String = FALLBACK_GRADE_COLOR,
    ): List<TrailDifficultyBadge> = buildList {
        mtbScale?.let { level ->
            val cls = mapping.classFor("mtb_scale", level.toString())
            val grade = catalog.gradeFor("mtb_scale", level)
            add(
                TrailDifficultyBadge(
                    title = "STS",
                    label = cls?.label ?: grade?.label ?: "S$level",
                    colorHex = cls?.colorHex ?: grade?.colorHex ?: fallbackColorHex,
                ),
            )
        }
        imba?.let { level ->
            val cls = mapping.classFor("imba", level.toString())
            val grade = catalog.gradeFor("imba", level)
            add(
                TrailDifficultyBadge(
                    title = "IMBA",
                    label = cls?.label ?: grade?.label ?: "Level $level",
                    colorHex = cls?.colorHex ?: grade?.colorHex ?: fallbackColorHex,
                ),
            )
        }
        val sacLevel = SacScale.level(sac)
        if (sac != null && sacLevel != null) {
            val cls = mapping.classFor("sac", sac)
            val grade = catalog.gradeFor("sac", sacLevel)
            add(
                TrailDifficultyBadge(
                    title = "SAC",
                    label = cls?.label ?: grade?.label ?: visibleAlternateSacLabel(sac),
                    colorHex = cls?.colorHex ?: grade?.colorHex ?: fallbackColorHex,
                ),
            )
        }
    }

    private fun visibleAlternateSacLabel(sac: String?): String =
        sac?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Unrated"

    companion object {
        private const val FALLBACK_GRADE_COLOR = "#6B7280"
    }
}
