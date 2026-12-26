package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WaypointIconsTest {
    @Test
    fun `gpx studio symbols map to their sprite pins`() {
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor(null, "Drinking Water", null)))
            .isEqualTo("wpt-drinking_water")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Parking Area", null, null)))
            .isEqualTo("wpt-parking_area")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Scenic Area", null, null)))
            .isEqualTo("wpt-scenic_area")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Ground Transportation", null, null)))
            .isEqualTo("wpt-ground_transportation")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Bike Trail", null, null)))
            .isEqualTo("wpt-bike_trail")
    }

    @Test
    fun `common trail and waypoint aliases resolve`() {
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor(null, "Trailhead", null)))
            .isEqualTo("wpt-bike_trail")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor(null, "Waypoint", "Park Exit")))
            .isEqualTo("wpt-exit")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Warning", null, null)))
            .isEqualTo("wpt-alert")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Bike Repair", null, null)))
            .isEqualTo("wpt-car_repair")
    }

    @Test
    fun `gpx studio symbols without a glyph and unknown names use the generic pin`() {
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Bridge", null, null)))
            .isEqualTo("waypoint-pin")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Tunnel", null, null)))
            .isEqualTo("waypoint-pin")
        assertThat(WaypointIcons.spriteName(WaypointIcons.keyFor("Flag, Blue", "Waypoint", "Midpoint")))
            .isEqualTo("waypoint-pin")
    }
}
