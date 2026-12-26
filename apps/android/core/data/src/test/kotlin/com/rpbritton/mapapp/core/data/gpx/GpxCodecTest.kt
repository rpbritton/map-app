package com.rpbritton.mapapp.core.data.gpx

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.data.db.RouteMapper
import com.rpbritton.mapapp.core.data.db.RouteMapper.toDomain
import com.rpbritton.mapapp.core.model.ElevationSample
import com.rpbritton.mapapp.core.model.GpxPoint
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.GpxWaypoint
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.OfflineState
import com.rpbritton.mapapp.core.model.RouteSourceKind
import org.junit.Test

class GpxCodecTest {

    private val sample = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="unit-test" xmlns="http://www.topografix.com/GPX/1/1">
          <metadata><name>Metadata Name</name><desc>Metadata desc</desc></metadata>
          <trk>
            <name>Track Name</name>
            <desc>Track description</desc>
            <trkseg>
              <trkpt lat="47.100000" lon="9.600000"><ele>1000.0</ele><time>2026-01-02T03:04:05Z</time></trkpt>
              <trkpt lat="47.101000" lon="9.600000"><ele>1010.0</ele></trkpt>
              <trkpt lat="47.102000" lon="9.600000"><ele>1005.0</ele></trkpt>
              <trkpt lat="47.103000" lon="9.600000"><ele>1030.4</ele></trkpt>
            </trkseg>
          </trk>
        </gpx>
    """.trimIndent()

    @Test
    fun `parses track name, points, bounds, stats and elevation profile`() {
        val parsed = GpxCodec.parse(sample.toByteArray(), "fallback")
        assertThat(parsed.track.name).isEqualTo("Track Name")
        assertThat(parsed.track.description).isEqualTo("Track description")
        assertThat(parsed.track.points).hasSize(4)
        val first = parsed.track.points.first()
        assertThat(first.ele).isEqualTo(1000.0)
        assertThat(first.timeEpochMs).isEqualTo(1_767_323_045_000L)

        assertThat(parsed.bounds.south).isEqualTo(47.1)
        assertThat(parsed.bounds.north).isEqualTo(47.103)
        assertThat(parsed.bounds.west).isEqualTo(9.6)
        assertThat(parsed.bounds.east).isEqualTo(9.6)

        assertThat(parsed.stats.distanceM).isWithin(5.0).of(333.6) // ~3 x 111.2 m
        assertThat(parsed.stats.ascentM).isWithin(0.01).of(10.0 + 25.4) // 1005 -> 1030.4
        assertThat(parsed.stats.descentM).isWithin(0.01).of(5.0) // 1010 -> 1005
        assertThat(parsed.stats.minEleM).isEqualTo(1000.0)
        assertThat(parsed.stats.maxEleM).isEqualTo(1030.4)

        assertThat(parsed.elevationProfile).hasSize(4)
        assertThat(parsed.elevationProfile.first().distanceM).isEqualTo(0.0)
        assertThat(parsed.elevationProfile.last().distanceM).isWithin(5.0).of(parsed.stats.distanceM)
    }

    @Test
    fun `parses top-level waypoints alongside a track`() {
        val xml = """
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">
              <wpt lat="47.0" lon="9.0"><ele>1200</ele><name>Trailhead</name><desc>Start</desc><type>Trailhead</type><sym>Trail Head</sym></wpt>
              <wpt lat="47.002" lon="9.001"><name>Water</name></wpt>
              <wpt lat="999" lon="9.0"><name>Invalid</name></wpt>
              <trk><name>Loop</name><trkseg>
                <trkpt lat="47.0" lon="9.0"/><trkpt lat="47.001" lon="9.0"/>
              </trkseg></trk>
            </gpx>
        """.trimIndent()
        val parsed = GpxCodec.parse(xml.toByteArray(), "fallback")
        assertThat(parsed.track.points).hasSize(2)
        assertThat(parsed.track.waypoints).hasSize(2)
        val first = parsed.track.waypoints[0]
        assertThat(first.name).isEqualTo("Trailhead")
        assertThat(first.description).isEqualTo("Start")
        assertThat(first.type).isEqualTo("Trailhead")
        assertThat(first.sym).isEqualTo("Trail Head")
        assertThat(first.ele).isEqualTo(1200.0)
        assertThat(first.label).isEqualTo("Trailhead")
        assertThat(parsed.track.waypoints[1].label).isEqualTo("Water")
    }

    @Test
    fun `write and parse round trip preserves waypoints`() {
        val track = GpxTrack(
            name = "Loop",
            description = null,
            points = listOf(GpxPoint(47.0, 9.0), GpxPoint(47.001, 9.0)),
            waypoints = listOf(
                GpxWaypoint(47.0, 9.0, name = "Start & Finish", description = "Parking", type = "Trailhead", sym = "Parking", ele = 100.0),
                GpxWaypoint(47.001, 9.0),
            ),
        )
        val parsed = GpxCodec.parse(GpxCodec.write(track).toByteArray(), "fallback")
        assertThat(parsed.track.waypoints).isEqualTo(track.waypoints)
    }

    @Test
    fun `falls back to metadata name and route points when no track exists`() {
        val rte = """
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">
              <metadata><name>Route Only</name></metadata>
              <rte><rtept lat="47.0" lon="9.0"/><rtept lat="47.001" lon="9.0"/></rte>
            </gpx>
        """.trimIndent()
        val parsed = GpxCodec.parse(rte.toByteArray(), "fallback")
        assertThat(parsed.track.name).isEqualTo("Route Only")
        assertThat(parsed.track.points).hasSize(2)
        assertThat(parsed.stats.minEleM).isNull()
        assertThat(parsed.elevationProfile).isEmpty()
    }

    @Test
    fun `rejects files without points and ignores invalid coordinates`() {
        val empty = """<gpx version="1.1"><trk><name>x</name><trkseg/></trk></gpx>"""
        var threw = false
        try {
            GpxCodec.parse(empty.toByteArray(), "empty")
        } catch (e: IllegalArgumentException) {
            threw = true
            assertThat(e).hasMessageThat().contains("no track points")
        }
        assertThat(threw).isTrue()

        val badPoint = """<gpx version="1.1"><trk><trkseg>
            <trkpt lat="999" lon="9.0"><ele>1</ele></trkpt>
            <trkpt lat="47.0"><ele>1</ele></trkpt>
            <trkpt lat="47.0" lon="9.0"><ele>1</ele></trkpt>
        </trkseg></trk></gpx>"""
        val parsed = GpxCodec.parse(badPoint.toByteArray(), "bad")
        assertThat(parsed.track.points).hasSize(1)
    }

    @Test
    fun `write and parse round trip preserves name, points and elevations`() {
        val track = GpxTrack(
            name = "Flow & <Fun>",
            description = "Rocks \"quoted\"",
            points = listOf(
                GpxPoint(47.0, 9.0, 1200.0),
                GpxPoint(47.001, 9.001, 1205.5),
                GpxPoint(47.002, 9.001, null),
            ),
        )
        val xml = GpxCodec.write(track)
        assertThat(xml).contains("creator=\"map-app\"")
        val parsed = GpxCodec.parse(xml.toByteArray(), "fallback")
        assertThat(parsed.track.name).isEqualTo("Flow & <Fun>")
        assertThat(parsed.track.description).isEqualTo("Rocks \"quoted\"")
        assertThat(parsed.track.points).hasSize(3)
        assertThat(parsed.track.points[1].ele).isEqualTo(1205.5)
        assertThat(parsed.track.points[2].ele).isNull()
        assertThat(parsed.track.points[0].latLng).isEqualTo(LatLng(47.0, 9.0))
    }

    @Test
    fun `elevation profile is downsampled for very long tracks`() {
        val points = (0 until 5000).map { i -> GpxPoint(47.0 + i * 0.00001, 9.0, 1000.0 + i * 0.1) }
        val parsed = GpxCodec.parse(GpxCodec.write(GpxTrack("long", null, points)).toByteArray(), "long")
        assertThat(parsed.elevationProfile.size).isAtMost(600)
        assertThat(parsed.elevationProfile.first().eleM).isEqualTo(1000.0)
        assertThat(parsed.elevationProfile.last().eleM).isWithin(1.0).of(1499.9)
    }

    @Test
    fun `route mapper round trips elevation profile and offline fields`() {
        val profile = listOf(ElevationSample(0.0, 1000.0), ElevationSample(1234.5, 1100.25))
        val encoded = RouteMapper.encodeProfile(profile)
        assertThat(RouteMapper.decodeProfile(encoded)).isEqualTo(profile)
        assertThat(RouteMapper.decodeProfile("not json")).isEmpty()

        val entity = RouteMapper.entity(
            id = "id-1",
            name = "Test",
            description = "Desc",
            source = RouteSourceKind.SAMPLE,
            localPath = "/tmp/x.gpx",
            bounds = com.rpbritton.mapapp.core.model.GeoBounds(47.0, 9.0, 47.1, 9.1),
            stats = com.rpbritton.mapapp.core.model.RouteStats(1000.0, 50.0, 20.0, 900.0, 1000.0),
            profile = profile,
            createdAtEpochMs = 42L,
            offlineRequested = true,
            offlineState = OfflineState.QUEUED,
            hintsCached = true,
        )
        val domain = entity.toDomain()
        assertThat(domain.id).isEqualTo("id-1")
        assertThat(domain.source).isEqualTo(RouteSourceKind.SAMPLE)
        assertThat(domain.bounds).isEqualTo(com.rpbritton.mapapp.core.model.GeoBounds(47.0, 9.0, 47.1, 9.1))
        assertThat(domain.stats.ascentM).isEqualTo(50.0)
        assertThat(domain.elevationProfile).isEqualTo(profile)
        assertThat(domain.offlineState).isEqualTo(OfflineState.QUEUED)
        assertThat(domain.hintsCached).isTrue()
    }
}
