package com.rpbritton.mapapp.core.map

import com.google.common.truth.Truth.assertThat
import com.rpbritton.mapapp.core.model.GpxWaypoint
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.TrailSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.double
import org.junit.Test

class MapGeoJsonTest {
    private val json = Json

    @Test
    fun `routes geojson encodes lon lat order and painting properties`() {
        val doc = json.parseToJsonElement(
            MapGeoJson.routes(
                listOf(
                    MapRouteLine(
                        id = "demo-malbun-ridge",
                        name = "Malbun Ridge Loop",
                        points = listOf(LatLng(47.1081234, 9.6123456), LatLng(47.11, 9.62)),
                        selected = true,
                        offline = true,
                    ),
                ),
            ),
        ).jsonObject
        assertThat(doc["type"]!!.jsonPrimitive.content).isEqualTo("FeatureCollection")
        val feature = doc["features"]!!.jsonArray.single().jsonObject
        val props = feature["properties"]!!.jsonObject
        assertThat(props["id"]!!.jsonPrimitive.content).isEqualTo("demo-malbun-ridge")
        assertThat(props["selected"]!!.jsonPrimitive.int).isEqualTo(1)
        assertThat(props["offline"]!!.jsonPrimitive.int).isEqualTo(1)
        val coords = feature["geometry"]!!.jsonObject["coordinates"]!!.jsonArray
        assertThat(feature["geometry"]!!.jsonObject["type"]!!.jsonPrimitive.content).isEqualTo("LineString")
        val first = coords.first().jsonArray
        assertThat(first[0].jsonPrimitive.double).isWithin(1e-6).of(9.612346) // lon
        assertThat(first[1].jsonPrimitive.double).isWithin(1e-6).of(47.108123) // lat
        assertThat(coords).hasSize(2)
    }

    @Test
    fun `hints geojson includes bearing and empty collections are valid`() {
        val hint = TrailSegment(
            id = "way-1-0",
            points = listOf(LatLng(47.0, 9.0), LatLng(47.0, 9.1)),
            name = "Flow",
        )
        val doc = json.parseToJsonElement(MapGeoJson.segments(listOf(hint))).jsonObject
        val feature = doc["features"]!!.jsonArray.single().jsonObject
        val props = feature["properties"]!!.jsonObject
        assertThat(props["id"]!!.jsonPrimitive.content).isEqualTo("way-1-0")
        assertThat(props["name"]!!.jsonPrimitive.content).isEqualTo("Flow")
        assertThat(props["bearing"]!!.jsonPrimitive.double).isWithin(0.5).of(90.0)

        val empty = json.parseToJsonElement(MapGeoJson.routes(emptyList())).jsonObject
        assertThat(empty["features"]!!.jsonArray).isEmpty()
        val emptyHints = json.parseToJsonElement(MapGeoJson.segments(emptyList())).jsonObject
        assertThat(emptyHints["features"]!!.jsonArray).isEmpty()
    }

    @Test
    fun `selected trail, scrub marker and user location geojson carry colours and points`() {
        val geometry = """{"type":"LineString","coordinates":[[-70.3,43.75],[-70.31,43.76]]}"""
        val trail = json.parseToJsonElement(MapGeoJson.selectedTrail(geometry, "#148CF0")).jsonObject
        val feature = trail["features"]!!.jsonArray.single().jsonObject
        assertThat(feature["properties"]!!.jsonObject["color"]!!.jsonPrimitive.content).isEqualTo("#148CF0")
        assertThat(feature["geometry"]!!.jsonObject["type"]!!.jsonPrimitive.content).isEqualTo("LineString")

        val point = json.parseToJsonElement(MapGeoJson.point(LatLng(43.75, -70.3))).jsonObject
        val coords = point["features"]!!.jsonArray.single().jsonObject["geometry"]!!.jsonObject["coordinates"]!!.jsonArray
        assertThat(coords[0].jsonPrimitive.double).isWithin(1e-6).of(-70.3)
        assertThat(coords[1].jsonPrimitive.double).isWithin(1e-6).of(43.75)
        assertThat(json.parseToJsonElement(MapGeoJson.point(null)).jsonObject["features"]!!.jsonArray).isEmpty()
        assertThat(MapGeoJson.lineString(listOf(LatLng(1.0, 2.0)))).isNull()
    }

    @Test
    fun `waypoints geojson encodes labels metadata and lon lat`() {
        val doc = json.parseToJsonElement(
            MapGeoJson.waypoints(
                listOf(
                    GpxWaypoint(
                        lat = 43.777564,
                        lon = -70.325337,
                        name = "Trailhead",
                        description = "Start and finish",
                        type = "Trailhead",
                        sym = "Trail Head",
                        ele = 111.1,
                    ),
                    GpxWaypoint(lat = 43.78, lon = -70.32, type = "Water"),
                ),
            ),
        ).jsonObject
        val features = doc["features"]!!.jsonArray
        assertThat(features).hasSize(2)
        val first = features[0].jsonObject
        val props = first["properties"]!!.jsonObject
        assertThat(props.containsKey("label")).isFalse()
        assertThat(props["name"]!!.jsonPrimitive.content).isEqualTo("Trailhead")
        assertThat(props.containsKey("description")).isFalse()
        assertThat(props["sprite"]!!.jsonPrimitive.content).isEqualTo("wpt-bike_trail")
        assertThat(props["ele"]!!.jsonPrimitive.double).isWithin(0.01).of(111.1)
        val coords = first["geometry"]!!.jsonObject["coordinates"]!!.jsonArray
        assertThat(coords[0].jsonPrimitive.double).isWithin(1e-6).of(-70.325337)
        assertThat(coords[1].jsonPrimitive.double).isWithin(1e-6).of(43.777564)
        val secondProps = features[1].jsonObject["properties"]!!.jsonObject
        assertThat(secondProps["type"]!!.jsonPrimitive.content).isEqualTo("Water")
        assertThat(secondProps["sprite"]!!.jsonPrimitive.content).isEqualTo("wpt-drinking_water")
        val empty = json.parseToJsonElement(MapGeoJson.waypoints(emptyList())).jsonObject
        assertThat(empty["features"]!!.jsonArray).isEmpty()
    }
}
