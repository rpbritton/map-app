package com.rpbritton.mapapp.core.map.layers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

internal object MapStyleJson {
    private val json = Json { prettyPrint = false }

    fun parseObject(raw: String): JsonObject = json.parseToJsonElement(raw).jsonObject
}
