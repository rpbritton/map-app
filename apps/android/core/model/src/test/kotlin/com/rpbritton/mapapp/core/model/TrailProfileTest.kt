package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrailProfileTest {
    @Test
    fun `sampleLine spaces points along the polyline and keeps both endpoints`() {
        val points = listOf(LatLng(43.750, -70.300), LatLng(43.760, -70.300))
        val sampled = TrailProfileBuilder.sampleLine(points, spacingM = 100.0, maxSamples = 100)
        assertThat(sampled.size).isGreaterThan(5)
        assertThat(sampled.first().distanceM).isEqualTo(0.0)
        assertThat(sampled.last().latLng).isEqualTo(points.last())
        assertThat(sampled.last().distanceM).isWithin(0.5).of(haversineMeters(points[0], points[1]))
        for (i in 1 until sampled.size) {
            assertThat(sampled[i].distanceM - sampled[i - 1].distanceM).isWithin(5.0).of(100.0)
        }
    }

    @Test
    fun `build computes ascent descent min max and preserves distance without elevation`() {
        val sampled = TrailProfileBuilder.sampleLine(
            listOf(LatLng(43.750, -70.300), LatLng(43.760, -70.300)),
            spacingM = 100.0,
            maxSamples = 100,
        )
        val elevations = sampled.indices.map { i ->
            when {
                i <= sampled.lastIndex / 2 -> 100.0 + i * 10.0
                else -> 100.0 + (sampled.lastIndex - i) * 10.0
            }
        }
        val profile = TrailProfileBuilder.build(sampled, elevations)!!
        assertThat(profile.distanceM).isWithin(0.5).of(haversineMeters(sampled.first().latLng, sampled.last().latLng))
        assertThat(profile.ascentM).isGreaterThan(0.0)
        assertThat(profile.descentM).isWithin(0.5).of(profile.ascentM)
        assertThat(profile.minEleM).isEqualTo(100.0)
        assertThat(profile.maxEleM).isEqualTo(profile.samples.maxOf { it.eleM })
        assertThat(profile.hasElevation).isTrue()

        val missing = TrailProfileBuilder.build(sampled, sampled.map { null })!!
        assertThat(missing.distanceM).isWithin(0.5).of(profile.distanceM)
        assertThat(missing.hasElevation).isFalse()
        assertThat(missing.minEleM).isNull()
    }

    @Test
    fun `profile ignores tiny elevation noise and rejects degenerate polylines`() {
        val points = listOf(LatLng(43.750, -70.300), LatLng(43.760, -70.300))
        val noisy = TrailProfileBuilder.profile(points) { 100.0 }
        assertThat(noisy!!.ascentM).isEqualTo(0.0)
        assertThat(noisy.descentM).isEqualTo(0.0)
        assertThat(TrailProfileBuilder.sampleLine(listOf(LatLng(1.0, 2.0)))).isEmpty()
        assertThat(TrailProfileBuilder.sampleLine(listOf(LatLng(1.0, 2.0), LatLng(1.0, 2.0)))).isEmpty()
    }
}
