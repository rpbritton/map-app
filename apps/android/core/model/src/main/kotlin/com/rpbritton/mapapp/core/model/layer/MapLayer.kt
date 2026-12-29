package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.Serializable

/** A rendered map layer instance. The order of a stack is the draw order, bottom to top. */
@Serializable
data class MapLayerInstance(
    val id: String,
    val title: String,
    val enabled: Boolean = true,
    val config: MapLayerConfig,
) {
    val kind: MapLayerKind get() = config.kind
    val kindKey: String get() = kind.key
}

/**
 * Adds bundled layers introduced by an app update to a previously saved stack without changing
 * the user's existing layer order/settings. New bundled layers are inserted immediately before
 * the next bundled layer that follows them in [bundled]; layers the user removed are not
 * distinguished here, so callers should run this only once per app schema migration.
 */
fun mergeMissingLayers(
    saved: List<MapLayerInstance>,
    bundled: List<MapLayerInstance>,
): List<MapLayerInstance> {
    val savedIds = saved.mapTo(HashSet()) { it.id }
    if (bundled.all { it.id in savedIds }) return saved
    val bundledOrder = bundled.withIndex().associate { (index, layer) -> layer.id to index }
    val added = HashSet<String>()
    val result = ArrayList<MapLayerInstance>(saved.size + bundled.size)

    fun addBundledBefore(index: Int) {
        for ((bundleIndex, layer) in bundled.withIndex()) {
            if (bundleIndex >= index) break
            if (layer.id in savedIds || !added.add(layer.id)) continue
            result += layer
        }
    }

    for (layer in saved) {
        bundledOrder[layer.id]?.let(::addBundledBefore)
        result += layer
    }
    for (layer in bundled) {
        if (layer.id in savedIds || !added.add(layer.id)) continue
        result += layer
    }
    return result
}

@Serializable
sealed interface MapLayerConfig {
    val kind: MapLayerKind
}

enum class MapLayerKind(val key: String, val title: String) {
    BASEMAP("basemap", "Basemap"),
    TRAILS("trails", "Trails"),
    POIS("pois", "POIs"),
    RASTER("raster", "Raster tiles"),
    SEGMENTS("segments", "Segments"),
    ROUTE("route", "Route"),
    ARROWS("arrows", "OSM arrows"),
}

/**
 * One map layer kind: YAML parsing, validation, default config and display metadata live beside
 * the config class. Map-style rendering and layer-settings UI have matching per-kind modules.
 */
interface MapLayerType {
    val kind: MapLayerKind
    val defaultTitle: String
    fun parse(id: String, settings: YamlMap): MapLayerConfig
    fun validate(id: String, config: MapLayerConfig) {}
    fun defaultConfig(profile: SportProfile): MapLayerConfig
    fun subtitle(config: MapLayerConfig): String
    fun encode(config: MapLayerConfig): Map<String, Any?>
}

object MapLayerTypes {
    val all: List<MapLayerType> = listOf(
        BasemapLayerType,
        TrailsLayerType,
        PoiLayerType,
        RasterLayerType,
        RouteLayerType,
        ArrowsLayerType,
    )

    private val byKind: Map<MapLayerKind, MapLayerType> = all.associateBy { it.kind }

    fun type(kind: MapLayerKind): MapLayerType = byKind[kind] ?: error("No layer type for ${kind.key}")

    fun parse(id: String, kindKey: String, settings: YamlMap): MapLayerConfig {
        val normalizedKey = when (kindKey) {
            "heatmap" -> "raster"
            "topo" -> "basemap"
            else -> kindKey
        }
        val kind = MapLayerKind.entries.firstOrNull { it.key == normalizedKey }
            ?: error("Layer '$id' has unknown kind '$kindKey'")
        require(kind in byKind) { "Layer '$id' kind '${kind.key}' is disabled" }
        return type(kind).parse(id, settings)
    }

    fun validate(layer: MapLayerInstance) = type(layer.kind).validate(layer.id, layer.config)

    fun defaultConfig(kind: MapLayerKind, profile: SportProfile): MapLayerConfig =
        type(kind).defaultConfig(profile)

    fun subtitle(config: MapLayerConfig): String = type(config.kind).subtitle(config)

    fun encode(config: MapLayerConfig): Map<String, Any?> = type(config.kind).encode(config)

    fun defaultTitle(kind: MapLayerKind, existing: List<MapLayerInstance>): String {
        val base = type(kind).defaultTitle
        if (existing.none { it.title == base }) return base
        var n = 2
        while (existing.any { it.title == "$base $n" }) n++
        return "$base $n"
    }

    fun uniqueId(seed: String, existing: Set<String>): String {
        val base = seed.lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-').ifBlank { "layer" }
        if (base !in existing) return base
        var n = 2
        while ("$base-$n" in existing) n++
        return "$base-$n"
    }
}
