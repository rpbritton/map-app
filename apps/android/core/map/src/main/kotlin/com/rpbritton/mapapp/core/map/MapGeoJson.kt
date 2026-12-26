package com.rpbritton.mapapp.core.map

import com.rpbritton.mapapp.core.model.GpxWaypoint
import com.rpbritton.mapapp.core.model.LatLng
import com.rpbritton.mapapp.core.model.TrailSegment
import com.rpbritton.mapapp.core.model.WaypointIcons
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Builders for the GeoJSON documents pushed into the `routes` and `segments` map sources. */
object MapGeoJson {
    fun routes(routes: List<MapRouteLine>): String {
        val features = buildJsonArray {
            for (r in routes) {
                add(
                    buildJsonObject {
                        put("type", "Feature")
                        put("id", r.id)
                        put(
                            "properties",
                            buildJsonObject {
                                put("id", r.id)
                                put("name", r.name)
                                put("selected", if (r.selected) 1 else 0)
                                put("offline", if (r.offline) 1 else 0)
                            },
                        )
                        put(
                            "geometry",
                            buildJsonObject {
                                put("type", "LineString")
                                put("coordinates", coordinates(r.points))
                            },
                        )
                    },
                )
            }
        }
        return buildJsonObject {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    /** Selected trail highlight with its original difficulty colour plus translucent halo. */
    fun selectedTrail(geometryJson: String?, colorHex: String): String {
        val geometry = geometryJson?.takeIf { it.isNotBlank() } ?: return EMPTY_FEATURE_COLLECTION
        return buildJsonObject {
            put("type", "FeatureCollection")
            put("features", buildJsonArray {
                add(
                    buildJsonObject {
                        put("type", "Feature")
                        put("properties", buildJsonObject { put("color", colorHex) })
                        put("geometry", Json.parseToJsonElement(geometry))
                    },
                )
            })
        }.toString()
    }

    fun point(latLng: LatLng?): String {
        if (latLng == null) return EMPTY_FEATURE_COLLECTION
        return buildJsonObject {
            put("type", "FeatureCollection")
            put("features", buildJsonArray {
                add(
                    buildJsonObject {
                        put("type", "Feature")
                        put("properties", buildJsonObject {})
                        put(
                            "geometry",
                            buildJsonObject {
                                put("type", "Point")
                                put("coordinates", JsonArray(listOf(JsonPrimitive(round(latLng.lon, 6)), JsonPrimitive(round(latLng.lat, 6)))))
                            },
                        )
                    },
                )
            })
        }.toString()
    }

    /** GPX waypoints for the selected route, with display labels and metadata. */
    fun waypoints(waypoints: List<GpxWaypoint>): String {
        val features = buildJsonArray {
            for ((index, w) in waypoints.withIndex()) {
                add(
                    buildJsonObject {
                        put("type", "Feature")
                        put("id", "waypoint-$index")
                        put(
                            "properties",
                            buildJsonObject {
                                put("index", index)
                                put("sprite", WaypointIcons.spriteFor(w))
                                w.name?.let { put("name", it) }
                                w.type?.let { put("type", it) }
                                w.sym?.let { put("sym", it) }
                                w.ele?.let { put("ele", round(it, 1)) }
                            },
                        )
                        put(
                            "geometry",
                            buildJsonObject {
                                put("type", "Point")
                                put(
                                    "coordinates",
                                    JsonArray(listOf(JsonPrimitive(round(w.lon, 6)), JsonPrimitive(round(w.lat, 6)))),
                                )
                            },
                        )
                    },
                )
            }
        }
        return buildJsonObject {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    fun lineString(points: List<LatLng>): String? {
        if (points.size < 2) return null
        return buildJsonObject {
            put("type", "LineString")
            put("coordinates", coordinates(points))
        }.toString()
    }

    fun segments(segments: List<TrailSegment>): String {
        val features = buildJsonArray {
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
                                put("bearing", round(s.bearingDegrees, 2))
                                put("bidirectional", if (s.bidirectional) 1 else 0)
                            },
                        )
                        put(
                            "geometry",
                            buildJsonObject {
                                put("type", "LineString")
                                put("coordinates", coordinates(s.points))
                            },
                        )
                    },
                )
            }
        }
        return buildJsonObject {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    private fun coordinates(points: List<LatLng>) = buildJsonArray {
        for (p in points) {
            add(JsonArray(listOf(JsonPrimitive(round(p.lon, 6)), JsonPrimitive(round(p.lat, 6)))))
        }
    }

    private fun round(value: Double, decimals: Int): Double {
        val factor = Math.pow(10.0, decimals.toDouble())
        return Math.round(value * factor) / factor
    }
}

private const val EMPTY_FEATURE_COLLECTION = """{"type":"FeatureCollection","features":[]}"""
