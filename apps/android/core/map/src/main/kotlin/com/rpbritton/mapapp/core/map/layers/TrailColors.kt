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

    /**
     * Maps the profile legend attribute names (`mtb_scale`, `imba`, `sac`, `class`) to the
     * Sourdough `highways` fields that carry them. Keeping this mapping here means profile
     * legends and difficulty mappings remain source-agnostic.
     */
    private fun sourceField(attribute: String): String = when (attribute) {
        "mtb_scale" -> "mtb:scale"
        "imba" -> "mtb:scale:imba"
        "sac" -> "sac_scale"
        "class" -> "highway"
        else -> attribute
    }

    private fun colorExpression(profile: SportProfile, mapping: DifficultyMapping, labels: Boolean): JsonElement {
        val attributes = profile.legends
            .map { it.attribute }
            .filter { it != "class" && !mapping.grades[it].isNullOrEmpty() }

        // Purple is Access Road/Trail; unrated paths stay neutral gray (profile map colours).
        val accessColor = if (labels) profile.mapTheme.trailAccessLabelColor else profile.mapTheme.trailAccessColor
        val neutral = if (labels) profile.mapTheme.trailNeutralLabelColor else profile.mapTheme.trailNeutralColor
        val classLegend = profile.legends.firstOrNull { it.attribute == "class" }

        fun get(attribute: String): JsonElement = buildJsonArray {
            add(JsonPrimitive("get"))
            add(JsonPrimitive(sourceField(attribute)))
        }

        fun attributeValue(attribute: String): JsonElement = if (attribute == "mtb_scale" || attribute == "imba") {
            buildJsonArray {
                add(JsonPrimitive("to-number"))
                add(get(attribute))
                add(JsonPrimitive(-1))
            }
        } else {
            get(attribute)
        }

        fun classFallback(): JsonElement = buildJsonArray {
            add(JsonPrimitive("match"))
            add(get("class"))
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
                add(attributeValue(attribute))
                for ((raw, classKey) in grades) {
                    val color = mapping.classesByKey[classKey]?.colorHex ?: continue
                    add(if (numeric) raw.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(raw) else JsonPrimitive(raw))
                    add(JsonPrimitive(color))
                }
                add(next)
            }
            return buildJsonArray {
                add(JsonPrimitive("case"))
                add(buildJsonArray { add(JsonPrimitive("has")); add(JsonPrimitive(sourceField(attribute))) })
                add(match)
                add(next)
            }
        }
        if (classLegend != null) {
            return buildJsonArray {
                add(JsonPrimitive("match"))
                add(get("class"))
                for (grade in classLegend.grades) {
                    val value = grade.value ?: grade.label.lowercase().replace(' ', '_')
                    add(JsonPrimitive(value))
                    add(JsonPrimitive(if (labels) grade.labelColorHex ?: grade.colorHex else grade.colorHex))
                }
                add(JsonPrimitive(neutral))
            }
        }
        return buildJsonArray {
            add(JsonPrimitive("case"))
            add(buildJsonArray {
                add(JsonPrimitive("=="))
                add(get("class"))
                add(JsonPrimitive("track"))
            })
            add(JsonPrimitive(accessColor))
            add(build(0))
        }
    }
}
