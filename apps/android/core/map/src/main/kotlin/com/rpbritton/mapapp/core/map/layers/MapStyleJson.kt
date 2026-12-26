package com.rpbritton.mapapp.core.map.layers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

internal object MapStyleJson {
    private val json = Json { prettyPrint = false }

    fun parseObject(raw: String): JsonObject = json.parseToJsonElement(raw).jsonObject

    /** Multiplies numeric outputs of a zoom interpolation by [factor], leaving zoom stops intact. */
    fun scaleZoomInterpolate(element: JsonElement, factor: Double): JsonElement {
        if (factor == 1.0) return element
        val array = element as? JsonArray ?: return scaleNumeric(element, factor)
        val op = (array.firstOrNull() as? JsonPrimitive)?.content
        if (op != "interpolate") return element
        val out = ArrayList<JsonElement>(array.size)
        out += array[0]
        out += array[1]
        out += array[2]
        var i = 3
        while (i < array.size) {
            out += array[i] // zoom stop
            if (i + 1 < array.size) out += scaleNumeric(array[i + 1], factor)
            i += 2
        }
        return JsonArray(out)
    }

    private fun scaleNumeric(element: JsonElement, factor: Double): JsonElement = when (element) {
        is JsonPrimitive -> {
            val value = element.doubleOrNull
            if (value != null) JsonPrimitive(value * factor) else element
        }
        is JsonArray -> {
            val op = (element.firstOrNull() as? JsonPrimitive)?.content
            if (op == "case" && (element.size - 2) % 2 == 0) {
                val out = ArrayList<JsonElement>(element.size)
                out += element[0]
                var i = 1
                while (i < element.size - 1) {
                    out += element[i] // condition
                    out += scaleNumeric(element[i + 1], factor)
                    i += 2
                }
                out += scaleNumeric(element.last(), factor)
                JsonArray(out)
            } else {
                element
            }
        }
        else -> element
    }
}
