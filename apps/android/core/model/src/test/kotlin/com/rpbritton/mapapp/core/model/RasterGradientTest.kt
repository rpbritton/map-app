package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RasterGradientTest {
    @Test
    fun `weekly gradient is transparent at zero and colored red at full intensity`() {
        val stops = RasterColorPresets.weeklyRainbowStops()
        assertThat(RasterGradient.argb(stops, 0.0) ushr 24).isEqualTo(0)
        assertThat(RasterGradient.argb(stops, 1.0)).isEqualTo(0xA1DF0000.toInt())
    }

    @Test
    fun `gradient interpolates color and alpha between stops`() {
        val stops = listOf(
            RasterColorStop(0.0, "#000000", 0.0),
            RasterColorStop(1.0, "#FFFFFF", 1.0),
        )
        val mid = RasterGradient.argb(stops, 0.5)
        assertThat(mid ushr 24).isEqualTo(128)
        assertThat((mid shr 16) and 0xFF).isEqualTo(128)
        assertThat((mid shr 8) and 0xFF).isEqualTo(128)
        assertThat(mid and 0xFF).isEqualTo(128)
    }
}
