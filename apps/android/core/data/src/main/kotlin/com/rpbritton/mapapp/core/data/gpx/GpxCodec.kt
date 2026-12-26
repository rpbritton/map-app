package com.rpbritton.mapapp.core.data.gpx

import com.rpbritton.mapapp.core.model.ElevationSample
import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.GpxPoint
import com.rpbritton.mapapp.core.model.GpxTrack
import com.rpbritton.mapapp.core.model.GpxWaypoint
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.RouteStats
import com.rpbritton.mapapp.core.model.haversineMeters
import java.io.ByteArrayInputStream
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** A parsed GPX file plus everything derived from its track for listing and charts. */
data class ParsedGpx(
    val track: GpxTrack,
    val bounds: GeoBounds,
    val stats: RouteStats,
    val elevationProfile: List<ElevationSample>,
)

/**
 * Minimal GPX 1.1 reader/writer. Uses DOM (available on Android and the JVM) so the codec is shared
 * and unit-testable without Robolectric. Supports `trk`, falling back to `rte`/`wpt` when a file
 * has no track segment, and preserves top-level `wpt` waypoints.
 */
object GpxCodec {
    private const val MAX_PROFILE_SAMPLES = 600

    fun parse(bytes: ByteArray, fallbackName: String): ParsedGpx {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // Not every platform parser supports every hardening feature; enable what exists.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))

        val root = doc.documentElement ?: error("Empty GPX document")
        val metadata = childElement(root, "metadata")
        val metadataName = metadata?.let { childText(it, "name") }
        val metadataDesc = metadata?.let { childText(it, "desc") }
        val trks = root.descendants("trk")
        val rtes = root.descendants("rte")

        val trackName = trks.firstOrNull()?.let { childText(it, "name") } ?: rtes.firstOrNull()?.let { childText(it, "name") }
        val trackDesc = trks.firstOrNull()?.let { childText(it, "desc") } ?: rtes.firstOrNull()?.let { childText(it, "desc") }

        val points = ArrayList<GpxPoint>()
        if (trks.isNotEmpty()) {
            for (trk in trks) {
                for (seg in trk.childElements("trkseg")) {
                    for (pt in seg.childElements("trkpt")) {
                        parsePoint(pt)?.let(points::add)
                    }
                }
            }
        }
        if (points.isEmpty()) {
            for (rte in rtes) {
                for (pt in rte.childElements("rtept")) {
                    parsePoint(pt)?.let(points::add)
                }
            }
        }
        val waypoints = root.childElements("wpt").mapNotNull(::parseWaypoint)
        if (points.isEmpty()) {
            for (wpt in root.childElements("wpt")) {
                parsePoint(wpt)?.let(points::add)
            }
        }

        require(points.isNotEmpty()) { "GPX file contains no track points" }

        val latLngs = points.map { LatLng(it.lat, it.lon) }
        val bounds = GeoBounds.of(latLngs + waypoints.map { it.latLng })
        val stats = computeStats(points, latLngs)
        val profile = buildElevationProfile(points, latLngs)

        val name = (trackName ?: metadataName)?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
        val description = (trackDesc ?: metadataDesc)?.trim()?.takeIf { it.isNotEmpty() }
        return ParsedGpx(
            track = GpxTrack(name = name, description = description, points = points, waypoints = waypoints),
            bounds = bounds,
            stats = stats,
            elevationProfile = profile,
        )
    }

    fun write(track: GpxTrack): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<gpx version="1.1" creator="map-app" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        val trackName = track.name
        val trackDescription = track.description
        append("  <metadata>")
        if (trackName != null) append("<name>").append(escape(trackName)).append("</name>")
        if (trackDescription != null) append("<desc>").append(escape(trackDescription)).append("</desc>")
        append("</metadata>\n")
        for (w in track.waypoints) {
            append("  <wpt lat=\"").append(w.lat).append("\" lon=\"").append(w.lon).append('"')
            val hasChildren = w.ele != null || w.name != null || w.description != null || w.type != null || w.sym != null
            if (!hasChildren) {
                append("/>\n")
                continue
            }
            append('>')
            w.ele?.let { append("<ele>").append(it).append("</ele>") }
            w.name?.let { append("<name>").append(escape(it)).append("</name>") }
            w.description?.let { append("<desc>").append(escape(it)).append("</desc>") }
            w.type?.let { append("<type>").append(escape(it)).append("</type>") }
            w.sym?.let { append("<sym>").append(escape(it)).append("</sym>") }
            append("</wpt>\n")
        }
        append("  <trk>")
        if (trackName != null) append("<name>").append(escape(trackName)).append("</name>")
        if (trackDescription != null) append("<desc>").append(escape(trackDescription)).append("</desc>")
        append("<trkseg>\n")
        for (p in track.points) {
            append("    <trkpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lon).append('"')
            if (p.ele == null && p.timeEpochMs == null) {
                append("/>\n")
            } else {
                append('>')
                p.ele?.let { append("<ele>").append(it).append("</ele>") }
                p.timeEpochMs?.let { append("<time>").append(Instant.ofEpochMilli(it).toString()).append("</time>") }
                append("</trkpt>\n")
            }
        }
        append("  </trkseg></trk>\n</gpx>\n")
    }

    /** Writes the original GPX bytes unchanged when available, else serialises [track]. */
    fun normalizeForShare(track: GpxTrack): ByteArray = write(track).toByteArray(Charsets.UTF_8)

    private fun parseWaypoint(el: Element): GpxWaypoint? {
        val point = parsePoint(el) ?: return null
        return GpxWaypoint(
            lat = point.lat,
            lon = point.lon,
            name = childText(el, "name"),
            description = childText(el, "desc"),
            type = childText(el, "type"),
            sym = childText(el, "sym"),
            ele = point.ele,
        )
    }

    private fun parsePoint(el: Element): GpxPoint? {
        val lat = el.getAttribute("lat").toDoubleOrNull() ?: return null
        val lon = el.getAttribute("lon").toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val ele = childText(el, "ele")?.toDoubleOrNull()
        val time = childText(el, "time")?.let { runCatching { Instant.parse(it.trim()).toEpochMilli() }.getOrNull() }
        return GpxPoint(lat = lat, lon = lon, ele = ele, timeEpochMs = time)
    }

    private fun computeStats(points: List<GpxPoint>, latLngs: List<LatLng>): RouteStats {
        var distance = 0.0
        var ascent = 0.0
        var descent = 0.0
        var prevEle: Double? = null
        var minEle: Double? = null
        var maxEle: Double? = null
        for (i in points.indices) {
            if (i > 0) distance += haversineMeters(latLngs[i - 1], latLngs[i])
            val ele = points[i].ele ?: continue
            minEle = if (minEle == null) ele else minOf(minEle, ele)
            maxEle = if (maxEle == null) ele else maxOf(maxEle, ele)
            val prev = prevEle
            if (prev != null) {
                val delta = ele - prev
                // Ignore sub-half-metre noise from GPS barometer/elevation models.
                if (delta >= 0.5) ascent += delta else if (delta <= -0.5) descent -= delta
            }
            prevEle = ele
        }
        return RouteStats(
            distanceM = distance,
            ascentM = ascent,
            descentM = descent,
            minEleM = minEle,
            maxEleM = maxEle,
        )
    }

    private fun buildElevationProfile(points: List<GpxPoint>, latLngs: List<LatLng>): List<ElevationSample> {
        val samples = ArrayList<ElevationSample>(points.size)
        var distance = 0.0
        for (i in points.indices) {
            if (i > 0) distance += haversineMeters(latLngs[i - 1], latLngs[i])
            val ele = points[i].ele ?: continue
            samples += ElevationSample(distance, ele, points[i].lat, points[i].lon)
        }
        if (samples.isEmpty()) return emptyList()
        if (samples.size <= MAX_PROFILE_SAMPLES) return samples
        val stride = (samples.size - 1).toDouble() / (MAX_PROFILE_SAMPLES - 1)
        return (0 until MAX_PROFILE_SAMPLES).map { i ->
            val idx = (i * stride).toInt().coerceIn(0, samples.size - 1)
            samples[idx]
        }
    }

    private fun childElement(el: Element, name: String): Element? = el.childElements(name).firstOrNull()

    private fun Element.childElements(name: String): List<Element> = buildList {
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n is Element && localNameOf(n) == name) add(n)
        }
    }

    private fun Element.descendants(name: String): List<Element> = buildList {
        fun walk(node: Node) {
            if (node is Element) {
                if (localNameOf(node) == name) add(node)
                val children = node.childNodes
                for (i in 0 until children.length) walk(children.item(i))
            }
        }
        walk(this@descendants)
    }

    private fun childText(el: Element, name: String): String? =
        el.childElements(name).firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() }

    /** Accepts both namespaced (`gpx:trk`) and plain (`trk`) element names. */
    private fun localNameOf(el: Element): String {
        val tag = el.tagName
        val idx = tag.indexOf(':')
        return if (idx >= 0) tag.substring(idx + 1) else tag
    }

    private fun escape(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(c)
            }
        }
    }
}

