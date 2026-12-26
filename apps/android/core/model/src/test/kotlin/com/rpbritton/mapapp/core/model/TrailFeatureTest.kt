package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class TrailFeatureTest {
    private val catalog: SportProfileCatalog by lazy { loadSpecCatalog() }

    @Test
    fun `display name and subtitle fall back cleanly for sparse trails`() {
        val unnamed = TrailFeature(trailClass = "path", surface = "loose_gravel")
        assertThat(unnamed.displayName()).isEqualTo("Unnamed trail")
        assertThat(unnamed.subtitle()).isEqualTo("Path · loose gravel")

        val blank = TrailFeature(name = "   ", trailClass = "bridleway")
        assertThat(blank.displayName()).isEqualTo("Unnamed trail")
        assertThat(blank.subtitle()).isEqualTo("Bridleway")

        assertThat(TrailFeature().subtitle()).isEqualTo("Trail")
        assertThat(TrailFeature(name = "Flow").displayName()).isEqualTo("Flow")
    }

    @Test
    fun `difficulty badges resolve STS IMBA and SAC grades from any profile legend`() {
        val trail = TrailFeature(mtbScale = 2, imba = 4, sac = "demanding_mountain_hiking")
        val badges = trail.difficultyBadges(catalog)

        assertThat(badges.map { it.title }).containsExactly("STS", "IMBA", "SAC").inOrder()
        assertThat(badges[0].label).isEqualTo("Dark blue · Intermediate")
        assertThat(badges[0].colorHex).isEqualTo("#1B5FA8")
        assertThat(badges[1].label).isEqualTo("Double black · Severe")
        assertThat(badges[1].colorHex).isEqualTo("#222428")
        assertThat(badges[2].label).isEqualTo("Dark blue · Intermediate")
        assertThat(badges[2].colorHex).isEqualTo("#1B5FA8")
    }

    @Test
    fun `only tagged difficulties are shown and unknown values fall back to a neutral badge`() {
        assertThat(TrailFeature().difficultyBadges(catalog)).isEmpty()
        assertThat(TrailFeature(sac = "not_a_scale").difficultyBadges(catalog)).isEmpty()

        val unknown = TrailFeature(mtbScale = 9, sac = "hiking").difficultyBadges(catalog)
        assertThat(unknown.map { it.title }).containsExactly("STS", "SAC").inOrder()
        assertThat(unknown[0].label).isEqualTo("S9")
        assertThat(unknown[0].colorHex).isEqualTo("#6B7280")
        assertThat(unknown[1].label).isEqualTo("Green · Easiest")
        assertThat(unknown[1].colorHex).isEqualTo("#4FAF38")

        // Local mapping changes the badge without changing the raw OSM tags.
        val us = catalog.difficultyMappingOrNull("us")!!
        val usBadges = TrailFeature(mtbScale = 2, imba = 4, sac = "demanding_mountain_hiking").difficultyBadges(catalog, us)
        assertThat(usBadges.map { it.title }).containsExactly("STS", "IMBA", "SAC").inOrder()
        assertThat(usBadges[0].label).isEqualTo("Blue · Intermediate")
        assertThat(usBadges[0].colorHex).isEqualTo("#148CF0")
        assertThat(usBadges[1].label).isEqualTo("Double black · Expert")
        assertThat(usBadges[1].colorHex).isEqualTo("#000000")
        assertThat(usBadges[2].label).isEqualTo("Blue · Intermediate")
    }

    @Test
    fun `sac scale maps to T1 through T6 and unknown strings to null`() {
        val expected = listOf(
            "hiking" to 1,
            "mountain_hiking" to 2,
            "demanding_mountain_hiking" to 3,
            "alpine_hiking" to 4,
            "demanding_alpine_hiking" to 5,
            "difficult_alpine_hiking" to 6,
        )
        for ((sac, level) in expected) assertThat(SacScale.level(sac)).isEqualTo(level)
        assertThat(SacScale.level(null)).isNull()
        assertThat(SacScale.level("casual_walk")).isNull()
    }

}
