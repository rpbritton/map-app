package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ElevationProfileTest {
    private val samples = listOf(
        ElevationSample(0.0, 100.0, 43.75, -70.30),
        ElevationSample(100.0, 120.0, 43.76, -70.30),
        ElevationSample(200.0, 110.0, 43.77, -70.31),
    )

    @Test
    fun `sampleAt interpolates elevation and coordinates between samples`() {
        val mid = ElevationProfile.sampleAt(samples, 50.0)!!
        assertThat(mid.eleM).isWithin(0.001).of(110.0)
        assertThat(mid.lat).isWithin(1e-9).of(43.755)
        assertThat(mid.lon).isWithin(1e-9).of(-70.30)
        assertThat(ElevationProfile.sampleAt(samples, -5.0)!!.distanceM).isEqualTo(0.0)
        assertThat(ElevationProfile.sampleAt(samples, 999.0)!!.distanceM).isEqualTo(200.0)
        assertThat(ElevationProfile.sampleAt(emptyList(), 10.0)).isNull()
    }

    @Test
    fun `visibleSamples slices a zoomed window with interpolated edges`() {
        val visible = ElevationProfile.visibleSamples(samples, 25.0, 175.0)
        assertThat(visible.first().distanceM).isWithin(1e-9).of(25.0)
        assertThat(visible.last().distanceM).isWithin(1e-9).of(175.0)
        assertThat(visible.map { it.distanceM }).containsExactly(25.0, 100.0, 175.0).inOrder()
        assertThat(ElevationProfile.visibleSamples(samples, 50.0, 50.0)).isEmpty()
        // A narrow window between two samples still produces a drawable 2-point line.
        assertThat(ElevationProfile.visibleSamples(samples, 20.0, 80.0)).hasSize(2)
    }

    @Test
    fun `waypointMarkers projects waypoints onto the profile line`() {
        val markers = ElevationProfile.waypointMarkers(
            samples,
            listOf(
                GpxWaypoint(43.755, -70.30, name = "Midpoint"),
                GpxWaypoint(43.76, -70.30, name = "On route"),
                GpxWaypoint(43.765, -70.305, name = "Off route"),
            ),
        )
        assertThat(markers).hasSize(3)
        assertThat(markers[0].distanceM).isWithin(0.5).of(50.0)
        assertThat(markers[0].eleM).isWithin(0.001).of(110.0)
        assertThat(markers[1].distanceM).isWithin(0.5).of(100.0)
        assertThat(markers[1].eleM).isWithin(0.001).of(120.0)
        assertThat(markers[2].distanceM).isWithin(0.5).of(150.0)
        // No coordinates on synthetic samples -> no markers.
        val synthetic = listOf(ElevationSample(0.0, 10.0), ElevationSample(100.0, 20.0))
        assertThat(ElevationProfile.waypointMarkers(synthetic, listOf(GpxWaypoint(43.75, -70.30)))).isEmpty()
    }
}
