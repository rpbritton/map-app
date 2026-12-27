package com.rpbritton.mapapp.core.map

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.LatLng
import org.junit.Test

class TrailGeometryStitcherTest {
    private val a = LatLng(43.7500, -70.3000)
    private val b = LatLng(43.7520, -70.3000)
    private val c = LatLng(43.7540, -70.3000)
    private val d = LatLng(43.7560, -70.3000)

    @Test
    fun `joins tile-clipped segments in both directions and drops the duplicate seed`() {
        val seed = listOf(b, c)
        val left = listOf(a, b)
        val right = listOf(d, c) // clipped tile stores it reversed
        val merged = TrailGeometryStitcher.stitch(seed, listOf(seed, left, right))
        assertThat(merged.first()).isEqualTo(a)
        assertThat(merged.last()).isEqualTo(d)
        assertThat(merged).containsExactly(a, b, c, d).inOrder()
    }

    @Test
    fun `ignores disconnected pieces and keeps only the connected component`() {
        val seed = listOf(b, c)
        val connected = listOf(c, d)
        val farAway = listOf(LatLng(43.80, -70.25), LatLng(43.805, -70.25))
        val merged = TrailGeometryStitcher.stitch(seed, listOf(connected, farAway))
        assertThat(merged).containsExactly(b, c, d).inOrder()
    }

    @Test
    fun `duplicate segments with reversed orientation are collapsed`() {
        val seed = listOf(a, b)
        val merged = TrailGeometryStitcher.stitch(seed, listOf(listOf(b, a), listOf(b, a)))
        assertThat(merged).containsExactly(a, b).inOrder()
    }

    @Test
    fun `same named access road and singletrack are not stitched together`() {
        assertThat(
            TrailGeometryStitcher.isRelated(
                selectedOsmId = 1320775104L,
                selectedName = "purple",
                selectedClass = "track",
                candidateOsmId = 1320775112L,
                candidateName = "purple",
                candidateClass = "path",
            ),
        ).isFalse()
        assertThat(
            TrailGeometryStitcher.isRelated(
                selectedOsmId = 1320775104L,
                selectedName = "purple",
                selectedClass = "track",
                candidateOsmId = 1320775105L,
                candidateName = "purple",
                candidateClass = "track",
            ),
        ).isTrue()
    }

    @Test
    fun `openmaptiles unnamed pieces match by class when neither has an id`() {
        assertThat(
            TrailGeometryStitcher.isRelated(
                selectedOsmId = null,
                selectedName = null,
                selectedClass = "path",
                candidateOsmId = null,
                candidateName = null,
                candidateClass = "path",
            ),
        ).isTrue()
        assertThat(
            TrailGeometryStitcher.isRelated(
                selectedOsmId = null,
                selectedName = null,
                selectedClass = "path",
                candidateOsmId = null,
                candidateName = null,
                candidateClass = "track",
            ),
        ).isFalse()
    }

    @Test
    fun `multi-part feature picks only the component nearest the tap`() {
        val near = listOf(b, c)
        val far = listOf(LatLng(43.80, -70.25), LatLng(43.805, -70.25))
        val chosen = TrailGeometryStitcher.nearestComponent(listOf(far, near), b)
        assertThat(chosen).containsExactly(b, c).inOrder()
    }

    @Test
    fun `multi-part geojson never creates connectors between disconnected components`() {
        val geometry = """
            {"type":"MultiLineString","coordinates":[
              [[-70.3000,43.7500],[-70.3000,43.7520],[-70.3000,43.7540]],
              [[-70.2500,43.8000],[-70.2500,43.8050]]
            ]}
        """.trimIndent()
        val components = TrailGeometryStitcher.parseComponents(geometry)
        assertThat(components).hasSize(2)
        val seed = TrailGeometryStitcher.nearestComponent(components, b)
        val merged = TrailGeometryStitcher.stitch(seed, components)
        assertThat(merged).containsExactly(a, b, c).inOrder()
    }

    @Test
    fun `tile clipped pieces of the same OSM way always match`() {
        assertThat(
            TrailGeometryStitcher.isRelated(
                selectedOsmId = 42L,
                selectedName = "Flow Creek",
                selectedClass = "path",
                candidateOsmId = 42L,
                candidateName = null,
                candidateClass = null,
            ),
        ).isTrue()
        assertThat(
            TrailGeometryStitcher.isRelated(
                selectedOsmId = null,
                selectedName = null,
                selectedClass = "path",
                candidateOsmId = 99L,
                candidateName = null,
                candidateClass = "path",
            ),
        ).isFalse()
    }
}
