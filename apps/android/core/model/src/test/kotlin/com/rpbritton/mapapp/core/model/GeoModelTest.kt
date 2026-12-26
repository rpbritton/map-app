package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GeoModelTest {

    @Test
    fun `expandByKm pads latitude and cos-corrected longitude`() {
        val bounds = GeoBounds(south = 47.0, west = 9.5, north = 47.2, east = 9.7)
        val expanded = bounds.expandByKm(3.0)
        val expectedLatPad = 3.0 / 111.32
        val expectedLonPad = 3.0 / (111.32 * kotlin.math.cos(Math.toRadians(47.1)))
        assertThat(expanded.south).isWithin(1e-9).of(bounds.south - expectedLatPad)
        assertThat(expanded.north).isWithin(1e-9).of(bounds.north + expectedLatPad)
        assertThat(expanded.west).isWithin(1e-9).of(bounds.west - expectedLonPad)
        assertThat(expanded.east).isWithin(1e-9).of(bounds.east + expectedLonPad)
        // Longitude padding must exceed latitude padding at this latitude.
        assertThat(expanded.east - bounds.east).isGreaterThan(expanded.north - bounds.north)
    }

    @Test
    fun `expandByKm clamps to mercator limits and rejects negatives`() {
        val polar = GeoBounds(84.9, -180.0, 85.0, 180.0).expandByKm(50.0)
        assertThat(polar.north).isAtMost(85.05112878)
        assertThat(polar.west).isEqualTo(-180.0)
        assertThat(polar.east).isEqualTo(180.0)
        var threw = false
        try {
            GeoBounds(47.0, 9.0, 47.1, 9.1).expandByKm(-1.0)
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertThat(threw).isTrue()
    }

    @Test
    fun `bounds of points captures extremes and union merges`() {
        val a = GeoBounds.of(listOf(LatLng(47.0, 9.0), LatLng(47.2, 9.4), LatLng(47.1, 9.1)))
        assertThat(a).isEqualTo(GeoBounds(47.0, 9.0, 47.2, 9.4))
        val b = GeoBounds(46.9, 9.3, 47.0, 9.8)
        val union = a.union(b)
        assertThat(union).isEqualTo(GeoBounds(46.9, 9.0, 47.2, 9.8))
        assertThat(union.center).isEqualTo(LatLng(47.05, 9.4))
        assertThat(a.intersects(b)).isTrue()
        assertThat(a.intersects(GeoBounds(10.0, 10.0, 11.0, 11.0))).isFalse()
    }

    @Test
    fun `haversine and bearing match known values`() {
        // One degree of latitude is ~111.2 km.
        val d = haversineMeters(LatLng(47.0, 9.0), LatLng(48.0, 9.0))
        assertThat(d).isWithin(500.0).of(111_195.0)
        assertThat(haversineMeters(LatLng(47.0, 9.0), LatLng(47.0, 9.0))).isEqualTo(0.0)
        // Due north / due east.
        assertThat(initialBearingDegrees(LatLng(47.0, 9.0), LatLng(47.1, 9.0))).isWithin(0.5).of(0.0)
        assertThat(initialBearingDegrees(LatLng(47.0, 9.0), LatLng(47.0, 9.1))).isWithin(0.5).of(90.0)
    }

    @Test
    fun `slippy tile math round-trips tile corners`() {
        val z = 14
        val coord = TileCoord(z, 8625, 10625)
        val bounds = SlippyTiles.tileBounds(coord)
        // Corners sit exactly on tile boundaries; nudge inside to avoid float rounding to the neighbour.
        assertThat(SlippyTiles.lonToTileX(bounds.west + 1e-6, z)).isEqualTo(coord.x)
        assertThat(SlippyTiles.lonToTileX(bounds.east - 1e-6, z)).isEqualTo(coord.x)
        assertThat(SlippyTiles.latToTileY(bounds.north - 1e-6, z)).isEqualTo(coord.y)
        assertThat(SlippyTiles.latToTileY(bounds.south + 1e-6, z)).isEqualTo(coord.y)
        // TMS row is inverted.
        assertThat(coord.tmsY).isEqualTo((1 shl z) - 1 - coord.y)
        // Independent reference: Liechtenstein centre at z14.
        assertThat(SlippyTiles.lonToTileX(9.55, 14)).isEqualTo((((9.55 + 180.0) / 360.0) * 16384).toInt())
        assertThat(SlippyTiles.tilesCovering(GeoBounds(47.0, 9.0, 47.2, 9.2), 12).size)
            .isEqualTo(SlippyTiles.tileCount(GeoBounds(47.0, 9.0, 47.2, 9.2), 12))
    }

    @Test
    fun `tilesCovering clamps to valid tile indices`() {
        val world = GeoBounds(-89.0, -180.0, 89.0, 180.0)
        val z1 = SlippyTiles.tilesCovering(world, 1)
        assertThat(z1).containsExactly(
            TileCoord(1, 0, 0),
            TileCoord(1, 1, 0),
            TileCoord(1, 0, 1),
            TileCoord(1, 1, 1),
        )
    }

    @Test
    fun `offline spec zoom ranges cover expected sources`() {
        val spec = OfflineSpec(GeoBounds(47.0, 9.0, 47.1, 9.1), 3.0, listOf(OfflineSourceRange(TileCatalog.SOURCE_BASE, 13, 13)))
        assertThat(TileCatalog.offlineZoomRanges[TileCatalog.SOURCE_BASE]).isEqualTo(10..15)
        assertThat(TileCatalog.offlineZoomRanges[TileCatalog.SOURCE_TERRAIN]).isEqualTo(9..13)
        assertThat(TileCatalog.offlineZoomRanges[TileCatalog.SOURCE_CONTOURS]).isEqualTo(11..14)
        assertThat(TileCatalog.isOverlay(TileCatalog.overlaySource("abc", "weekly", "https://example.com/{z}/{x}/{y}.png"))).isTrue()
        assertThat(TileCatalog.isOverlay(spec.ranges.first().source)).isFalse()
    }

    @Test
    fun `tile data gzip detection`() {
        assertThat(TileData.isGzip(byteArrayOf(0x1F, 0x8B.toByte(), 0x08))).isTrue()
        assertThat(TileData.isGzip(byteArrayOf(0x78, 0x9C.toByte()))).isFalse()
        assertThat(TileData.isGzip(byteArrayOf(0x1F))).isFalse()
    }
}
