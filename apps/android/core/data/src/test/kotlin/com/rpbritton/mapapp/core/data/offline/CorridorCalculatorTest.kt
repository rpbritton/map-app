package com.rpbritton.mapapp.core.data.offline

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.SlippyTiles
import com.rpbritton.mapapp.core.model.TileCatalog
import org.junit.Test

class CorridorCalculatorTest {
    private val route = GeoBounds(south = 47.10, west = 9.60, north = 47.11, east = 9.62) // ~1.1 x 1.5 km

    @Test
    fun `buffer expands bounds and is reflected in spec`() {
        val spec = CorridorCalculator.spec(route, bufferKm = 3)
        val expected = route.expandByKm(3.0)
        assertThat(spec.bounds).isEqualTo(expected)
        assertThat(spec.bufferKm).isEqualTo(3.0)
        assertThat(spec.bounds.latitudeSpan).isGreaterThan(route.latitudeSpan + 0.05)
    }

    @Test
    fun `spec contains each core source with its offline zoom range`() {
        val spec = CorridorCalculator.spec(route, bufferKm = 2)
        assertThat(spec.ranges.map { it.source })
            .containsExactly(
                TileCatalog.SOURCE_BASEMAP,
                TileCatalog.SOURCE_OSM,
                TileCatalog.SOURCE_TERRAIN,
                TileCatalog.SOURCE_CONTOURS,
            ).inOrder()
        val base = spec.ranges.first { it.source == TileCatalog.SOURCE_BASEMAP }
        assertThat(base.minZoom).isEqualTo(10)
        assertThat(base.maxZoom).isEqualTo(14)
        val osm = spec.ranges.first { it.source == TileCatalog.SOURCE_OSM }
        assertThat(osm.minZoom).isAtLeast(10)
        assertThat(osm.maxZoom).isAtLeast(14)
        val terrain = spec.ranges.first { it.source == TileCatalog.SOURCE_TERRAIN }
        assertThat(terrain.minZoom).isEqualTo(9)
        assertThat(terrain.maxZoom).isEqualTo(13)
        val contours = spec.ranges.first { it.source == TileCatalog.SOURCE_CONTOURS }
        assertThat(contours.minZoom).isEqualTo(11)
        assertThat(contours.maxZoom).isEqualTo(14)
    }

    @Test
    fun `overlay source is only included when requested`() {
        val plain = CorridorCalculator.keys(CorridorCalculator.spec(route, 3))
        assertThat(plain.any { TileCatalog.isOverlay(it.source) }).isFalse()

        val overlaySource = TileCatalog.overlaySource("provider-1", "https://example.com/weekly/{z}/{x}/{y}.png")
        val withOverlay = CorridorCalculator.keys(CorridorCalculator.spec(route, 3, listOf(overlaySource)))
        assertThat(withOverlay.any { it.source == overlaySource }).isTrue()
        assertThat(withOverlay.count { it.source == overlaySource })
            .isEqualTo((CorridorCalculator.OVERLAY_MIN_ZOOM..CorridorCalculator.OVERLAY_MAX_ZOOM).sumOf { SlippyTiles.tileCount(route.expandByKm(3.0), it) })
    }

    @Test
    fun `keys are unique and match per-source tile counts`() {
        val spec = CorridorCalculator.spec(route, bufferKm = 3)
        val keys = CorridorCalculator.keys(spec)
        assertThat(keys).hasSize(keys.toSet().size)
        for (range in spec.ranges) {
            val expected = (range.minZoom..range.maxZoom).sumOf { SlippyTiles.tileCount(spec.bounds, it) }
            assertThat(keys.count { it.source == range.source }).isEqualTo(expected)
        }
        // Corridor around a small track must stay small enough to cache interactively.
        assertThat(keys.size).isIn(com.google.common.collect.Range.closed(100, 400))
        assertThat(keys.all { it.source in TileCatalog.coreSources }).isTrue()
    }

    @Test
    fun `zooming in adds tiles and larger buffers grow the estimate`() {
        val z13 = SlippyTiles.tileCount(route.expandByKm(3.0), 13)
        val z14 = SlippyTiles.tileCount(route.expandByKm(3.0), 14)
        assertThat(z14).isGreaterThan(z13)

        val e2 = CorridorCalculator.estimate(route, bufferKm = 2)
        val e5 = CorridorCalculator.estimate(route, bufferKm = 5)
        assertThat(e5.tileCount).isGreaterThan(e2.tileCount)
        assertThat(e5.estimatedBytes).isGreaterThan(e2.estimatedBytes)
        assertThat(e2.bufferKm).isEqualTo(2)
        assertThat(e2.tileCount).isEqualTo(CorridorCalculator.keys(CorridorCalculator.spec(route, 2)).size)
    }

    @Test
    fun `negative buffer is clamped to the route bounds`() {
        val spec = CorridorCalculator.spec(route, bufferKm = -4)
        assertThat(spec.bufferKm).isEqualTo(0.0)
        assertThat(spec.bounds).isEqualTo(route)
    }

    @Test
    fun `overlay and core zoom ranges can be overridden per profile and layer`() {
        val source = TileCatalog.overlaySource(null, "https://example.com/{z}/{x}/{y}.png")
        val core = mapOf(
            TileCatalog.SOURCE_BASEMAP to 8..12,
            TileCatalog.SOURCE_OSM to 9..13,
            TileCatalog.SOURCE_TERRAIN to 7..11,
            TileCatalog.SOURCE_CONTOURS to 9..12,
        )
        val spec = CorridorCalculator.spec(
            routeBounds = route,
            bufferKm = 2,
            extraOverlaySources = listOf(source),
            overlayZoomRanges = mapOf(source to 9..17),
            coreZoomRanges = core,
        )
        assertThat(spec.ranges.first { it.source == TileCatalog.SOURCE_BASEMAP }.minZoom).isEqualTo(8)
        assertThat(spec.ranges.first { it.source == TileCatalog.SOURCE_BASEMAP }.maxZoom).isEqualTo(12)
        assertThat(spec.ranges.first { it.source == source }.minZoom).isEqualTo(9)
        assertThat(spec.ranges.first { it.source == source }.maxZoom).isEqualTo(17)
        val overlayTiles = CorridorCalculator.keys(spec).count { it.source == source }
        val low = CorridorCalculator.estimate(
            route,
            bufferKm = 2,
            extraOverlaySources = listOf(source),
            overlayZoomRanges = mapOf(source to 9..17),
            coreZoomRanges = core,
            overlayBytesPerTile = 25_000,
        )
        val high = CorridorCalculator.estimate(
            route,
            bufferKm = 2,
            extraOverlaySources = listOf(source),
            overlayZoomRanges = mapOf(source to 9..17),
            coreZoomRanges = core,
            overlayBytesPerTile = 40_000,
        )
        assertThat(high.estimatedBytes - low.estimatedBytes).isEqualTo(overlayTiles * 15_000L)
    }
}
