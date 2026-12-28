package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FormattingTest {
    @Test
    fun `metric formatting keeps km and metres`() {
        assertThat(RouteFormat.distance(249.0, DistanceUnits.METRIC)).isEqualTo("249 m")
        assertThat(RouteFormat.distance(12_450.0, DistanceUnits.METRIC)).isEqualTo("12.5 km")
        assertThat(RouteFormat.elevation(812.6, DistanceUnits.METRIC)).isEqualTo("813 m")
        assertThat(RouteFormat.ascent(1_240.0, DistanceUnits.METRIC)).isEqualTo("1240 m")
    }

    @Test
    fun `imperial formatting uses miles and feet`() {
        assertThat(RouteFormat.distance(1_609.344, DistanceUnits.IMPERIAL)).isEqualTo("1.00 mi")
        assertThat(RouteFormat.distance(249.0, DistanceUnits.IMPERIAL)).isEqualTo("0.15 mi")
        assertThat(RouteFormat.distance(20.0, DistanceUnits.IMPERIAL)).isEqualTo("66 ft")
        assertThat(RouteFormat.elevation(100.0, DistanceUnits.IMPERIAL)).isEqualTo("328 ft")
        assertThat(RouteFormat.elevationChange(100.0, 50.0, DistanceUnits.IMPERIAL))
            .isEqualTo("+328 ft / −164 ft")
    }

    @Test
    fun `units parse accepts common aliases and rejects unknown values`() {
        assertThat(DistanceUnits.parse("metric")).isEqualTo(DistanceUnits.METRIC)
        assertThat(DistanceUnits.parse("miles")).isEqualTo(DistanceUnits.IMPERIAL)
        assertThat(DistanceUnits.parse("weird")).isNull()
    }
}
