package com.rpbritton.mapapp.core.map

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MapCameraTest {
    @Test
    fun `bearing normalization wraps into the shortest signed angle`() {
        assertThat(MapCamera.normalizeBearing(0.0)).isEqualTo(0f)
        assertThat(MapCamera.normalizeBearing(370.0)).isEqualTo(10f)
        assertThat(MapCamera.normalizeBearing(-10.0)).isEqualTo(-10f)
        assertThat(MapCamera.normalizeBearing(350.0)).isEqualTo(-10f)
        assertThat(MapCamera.normalizeBearing(180.0)).isEqualTo(180f)
        assertThat(MapCamera.normalizeBearing(-180.0)).isEqualTo(180f)
        assertThat(MapCamera.normalizeBearing(720.0)).isEqualTo(0f)
    }

    @Test
    fun `rotation tolerance treats near-north as north up`() {
        assertThat(MapCamera.isRotated(0f)).isFalse()
        assertThat(MapCamera.isRotated(0.5f)).isFalse()
        assertThat(MapCamera.isRotated(-0.8f)).isFalse()
        assertThat(MapCamera.isRotated(1.6f)).isTrue()
        assertThat(MapCamera.isRotated(-15f)).isTrue()
        assertThat(MapCamera.isRotated(359f)).isFalse() // -1° is within tolerance
        assertThat(MapCamera.isRotated(358f)).isTrue()
    }

    @Test
    fun `reference tilt stays below the map pitch limit`() {
        assertThat(MapCamera.REFERENCE_TILT).isLessThan(MapCamera.MAX_TILT)
    }

    @Test
    fun `hillshade relief scales with tilt and clamps`() {
        assertThat(MapCamera.hillshadeExaggeration(0f)).isWithin(0.001f).of(MapCamera.HILLSHADE_FLAT)
        assertThat(MapCamera.hillshadeExaggeration(MapCamera.REFERENCE_TILT.toFloat()))
            .isWithin(0.001f).of(MapCamera.HILLSHADE_TILTED)
        val mid = MapCamera.hillshadeExaggeration(MapCamera.REFERENCE_TILT.toFloat() / 2f)
        assertThat(mid).isGreaterThan(MapCamera.HILLSHADE_FLAT)
        assertThat(mid).isLessThan(MapCamera.HILLSHADE_TILTED)
        assertThat(MapCamera.hillshadeExaggeration(90f)).isEqualTo(MapCamera.HILLSHADE_TILTED)
    }
}
