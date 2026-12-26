package com.rpbritton.mapapp.core.model

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

/** Typed accessors over one parsed YAML mapping; malformed field types fail with a clear message. */
class YamlMap(val raw: Map<String, Any?>) {
    fun str(key: String): String = optStr(key) ?: error("Missing required field '$key'")
    fun optStr(key: String): String? = raw[key]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    fun number(key: String): Number = raw[key] as? Number ?: error("Field '$key' must be a number")
    fun optNumber(key: String): Number? = raw[key]?.let { it as? Number ?: error("Field '$key' must be a number") }
    fun optBool(key: String): Boolean? = raw[key]?.let { it as? Boolean ?: error("Field '$key' must be true or false") }
    fun optMap(key: String): YamlMap = raw[key]?.let { asYamlMap(it, key) } ?: YamlMap(emptyMap())
    fun optList(key: String): List<Any?> = raw[key]?.let { asYamlList(it, key) } ?: emptyList()
    fun optStringMap(key: String): Map<String, String> = optMap(key).raw.mapValues { (name, value) ->
        value?.toString() ?: error("Null value for '$name'")
    }
}

fun loadYamlMap(raw: String, label: String = "document"): YamlMap {
    val loaded = Yaml(SafeConstructor(LoaderOptions())).load<Any?>(raw) ?: error("Empty YAML document")
    return asYamlMap(loaded, label)
}

fun asYamlMap(raw: Any?, label: String): YamlMap {
    @Suppress("UNCHECKED_CAST")
    val map = raw as? Map<String, Any?> ?: error("Expected a mapping for $label")
    return YamlMap(map)
}

fun asYamlList(raw: Any?, label: String): List<Any?> =
    raw as? List<Any?> ?: error("Expected a list for $label")
