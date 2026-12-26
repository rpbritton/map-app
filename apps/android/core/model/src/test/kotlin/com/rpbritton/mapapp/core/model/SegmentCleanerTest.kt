package com.rpbritton.mapapp.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SegmentCleanerTest {
    private fun line(
        startLat: Double,
        startLon: Double,
        points: Int = 14,
        latStep: Double = 0.00018,
        lonStep: Double = 0.00012,
    ): List<LatLng> = List(points) { i -> LatLng(startLat + i * latStep, startLon + i * lonStep) }

    @Test
    fun `reverse duplicate becomes one bidirectional segment`() {
        val points = line(43.777, -70.325)
        val forward = TrailSegment("forward", points, "Greenline Trail")
        val reverse = TrailSegment("reverse", points.reversed(), "Greenline Return")
        val cleaned = SegmentCleaner.clean(listOf(forward, reverse))
        assertThat(cleaned).hasSize(1)
        assertThat(cleaned.single().id).isEqualTo("forward")
        assertThat(cleaned.single().name).isEqualTo("Greenline Trail")
        assertThat(cleaned.single().bidirectional).isTrue()
    }

    @Test
    fun `six overlapping DH traces collapse to the longest geometry`() {
        val base = line(43.778, -70.322, points = 20)
        val segments = listOf(TrailSegment("base", base, "Raven Trail")) + listOf(
            TrailSegment("dh-1", base.subList(1, 18).map { p -> LatLng(p.lat + 0.000015, p.lon) }, "Raven DH 1"),
            TrailSegment("dh-2", base.subList(2, 17).map { p -> LatLng(p.lat - 0.000015, p.lon) }, "Raven DH 2"),
            TrailSegment("dh-3", base.subList(0, 15).map { p -> LatLng(p.lat + 0.000025, p.lon + 0.00001) }, "Raven DH 3"),
            TrailSegment("dh-4", base.subList(3, 20).map { p -> LatLng(p.lat, p.lon - 0.00002) }, "Raven DH 4"),
            TrailSegment("dh-5", base.subList(2, 18).map { p -> LatLng(p.lat + 0.00001, p.lon) }, "Raven DH 5"),
            TrailSegment("other", line(43.790, -70.330, points = 12), "Flow Creek"),
        )
        val cleaned = SegmentCleaner.clean(segments)
        assertThat(cleaned.map { it.name }).containsExactly("Raven Trail", "Flow Creek").inOrder()
        assertThat(cleaned.first().id).isEqualTo("base")
        assertThat(cleaned.first().bidirectional).isFalse()
    }

    @Test
    fun `cleanup removes tiny fragments and duplicate points`() {
        val dense = line(43.777, -70.325, points = 12).flatMap { listOf(it, it) }
        val tiny = TrailSegment("tiny", listOf(LatLng(43.777, -70.325), LatLng(43.77701, -70.325)), "Tiny")
        val cleaned = SegmentCleaner.clean(
            listOf(TrailSegment("dense", dense, "Dense"), tiny),
            cleanup = true,
            dedupe = true,
        )
        assertThat(cleaned.map { it.id }).containsExactly("dense")
        val points = cleaned.single().points
        assertThat(points.zipWithNext().all { (a, b) -> a != b }).isTrue()
    }

    @Test
    fun `dedupe can be disabled while cleanup remains active`() {
        val points = line(43.777, -70.325)
        val segments = listOf(
            TrailSegment("a", points, "Trail"),
            TrailSegment("b", points.reversed(), "Trail"),
        )
        val cleaned = SegmentCleaner.clean(segments, cleanup = true, dedupe = false)
        assertThat(cleaned.map { it.id }).containsExactly("a", "b").inOrder()
        assertThat(cleaned.any { it.bidirectional }).isFalse()
    }
}
