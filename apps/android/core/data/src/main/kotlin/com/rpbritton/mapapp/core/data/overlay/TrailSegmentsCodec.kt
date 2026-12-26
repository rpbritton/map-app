package com.rpbritton.mapapp.core.data.overlay

import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.TrailSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * GeoJSON codec for trail segments. Each feature is a LineString; the line's point order is the
 * direction of travel (rendered as translucent gray lines with chevrons along the line).
 */
object TrailSegmentsCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String, bounds: GeoBounds? = null): List<TrailSegment> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return emptyList()
        val features = root["features"] as? JsonArray ?: return emptyList()
        val out = ArrayList<TrailSegment>(features.size)
        features.forEachIndexed { index, element ->
            val feature = element as? JsonObject ?: return@forEachIndexed
            val geometry = feature["geometry"] as? JsonObject ?: return@forEachIndexed
            val props = feature["properties"] as? JsonObject
            val id = (props?.get("id") as? JsonPrimitive)?.contentOrNull
                ?: (feature["id"] as? JsonPrimitive)?.contentOrNull
                ?: (props?.get("name") as? JsonPrimitive)?.contentOrNull
                ?: "segment-$index"
            val name = (props?.get("name") as? JsonPrimitive)?.contentOrNull
            val bidirectional = when (val raw = props?.get("bidirectional")) {
                null -> false
                is JsonPrimitive -> raw.contentOrNull == "true" || raw.contentOrNull == "1"
                else -> false
            }
            when ((geometry["type"] as? JsonPrimitive)?.contentOrNull) {
                "LineString" -> {
                    val points = parseLine(geometry["coordinates"] as? JsonArray) ?: return@forEachIndexed
                    TrailSegment.fromLine(id, points, name, bidirectional)?.let(out::add)
                }
                "MultiLineString" -> {
                    val lines = geometry["coordinates"] as? JsonArray ?: return@forEachIndexed
                    lines.forEachIndexed { lineIndex, line ->
                        val points = parseLine(line as? JsonArray) ?: return@forEachIndexed
                        TrailSegment.fromLine("$id-$lineIndex", points, name, bidirectional)?.let(out::add)
                    }
                }
            }
        }
        return if (bounds == null) out else out.filter { it.bounds.intersects(bounds) }
    }

    fun encode(segments: List<TrailSegment>): String {
        val collection = buildJsonObject {
            put("type", "FeatureCollection")
            put(
                "features",
                buildJsonArray {
                    for (s in segments) {
                        add(
                            buildJsonObject {
                                put("type", "Feature")
                                put("id", s.id)
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("id", s.id)
                                        s.name?.let { put("name", it) }
                                        put("bearing", s.bearingDegrees)
                                        put("bidirectional", s.bidirectional)
                                    },
                                )
                                put(
                                    "geometry",
                                    buildJsonObject {
                                        put("type", "LineString")
                                        put(
                                            "coordinates",
                                            buildJsonArray {
                                                for (p in s.points) {
                                                    add(JsonArray(listOf(JsonPrimitive(p.lon), JsonPrimitive(p.lat))))
                                                }
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }
        return collection.toString()
    }

    private fun parseLine(coords: JsonArray?): List<LatLng>? {
        if (coords == null || coords.size < 2) return null
        val points = ArrayList<LatLng>(coords.size)
        for (c in coords) {
            val pair = c as? JsonArray ?: continue
            val lon = pair.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: continue
            val lat = pair.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: continue
            points += LatLng(lat, lon)
        }
        return if (points.size >= 2) points else null
    }
}
