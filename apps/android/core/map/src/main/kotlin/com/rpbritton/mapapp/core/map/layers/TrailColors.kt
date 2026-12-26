package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.DifficultyMapping
import com.rpbritton.mapapp.core.model.SportProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

/** Resolves trail colour placeholders into MapLibre expressions for the active mapping. */
object TrailColorTokens {
    const val TRAIL_COLOR = "__TRAIL_COLOR__"
    const val TRAIL_LABEL_COLOR = "__TRAIL_LABEL_COLOR__"

    fun resolve(
        element: JsonElement,
        profile: SportProfile,
        mapping: DifficultyMapping,
        labels: Boolean = false,
    ): JsonElement = when (element) {
        is JsonPrimitive -> when {
            element.isString && element.content == TRAIL_COLOR ->
                colorExpression(profile, mapping, labels = false)
            element.isString && element.content == TRAIL_LABEL_COLOR ->
                colorExpression(profile, mapping, labels = true)
            else -> element
        }
        is JsonObject -> JsonObject(element.mapValues { (_, value) ->
            resolve(value, profile, mapping, labels)
        })
        is JsonArray -> JsonArray(element.map { resolve(it, profile, mapping, labels) })
    }

    private fun colorExpression(profile: SportProfile, mapping: DifficultyMapping, labels: Boolean): JsonElement {
        val attributes = profile.legends
            .map { it.attribute }
            .filter { it != "class" && !mapping.grades[it].isNullOrEmpty() }

        // Purple is Access Road/Trail; unrated paths stay neutral gray.
        val accessColor = if (labels) "#6B3D6D" else "#854E85"
        val neutral = if (labels) "#6F7480" else "#9AA3AA"

        fun classFallback(): JsonElement = buildJsonArray {
            add(JsonPrimitive("match"))
            add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("class")) })
            add(JsonPrimitive("track"))
            add(JsonPrimitive(accessColor))
            add(JsonPrimitive(neutral))
        }

        fun build(index: Int): JsonElement {
            if (index >= attributes.size) return classFallback()
            val attribute = attributes[index]
            val grades = mapping.grades[attribute].orEmpty()
            val next = build(index + 1)
            if (grades.isEmpty()) return next
            val numeric = attribute == "mtb_scale" || attribute == "imba"
            val match = buildJsonArray {
                add(JsonPrimitive("match"))
                add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive(attribute)) })
                for ((raw, classKey) in grades) {
                    val color = mapping.classesByKey[classKey]?.colorHex ?: continue
                    add(if (numeric) raw.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(raw) else JsonPrimitive(raw))
                    add(JsonPrimitive(color))
                }
                add(next)
            }
            return buildJsonArray {
                add(JsonPrimitive("case"))
                add(buildJsonArray { add(JsonPrimitive("has")); add(JsonPrimitive(attribute)) })
                add(match)
                add(next)
            }
        }
        return buildJsonArray {
            add(JsonPrimitive("case"))
            add(buildJsonArray {
                add(JsonPrimitive("=="))
                add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("class")) })
                add(JsonPrimitive("track"))
            })
            add(JsonPrimitive(accessColor))
            add(build(0))
        }
    }
}
