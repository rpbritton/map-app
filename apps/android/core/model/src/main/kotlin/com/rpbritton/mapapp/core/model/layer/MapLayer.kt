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

@Serializable
sealed interface MapLayerConfig {
    val kind: MapLayerKind
}

enum class MapLayerKind(val key: String, val title: String) {
    TOPO("topo", "Topo map"),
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
        TopoLayerType,
        TrailsLayerType,
        PoiLayerType,
        RasterLayerType,
        SegmentsLayerType,
        RouteLayerType,
        ArrowsLayerType,
    )

    private val byKind: Map<MapLayerKind, MapLayerType> = all.associateBy { it.kind }

    fun type(kind: MapLayerKind): MapLayerType = byKind[kind] ?: error("No layer type for ${kind.key}")

    fun parse(id: String, kindKey: String, settings: YamlMap): MapLayerConfig {
        val legacyRaster = kindKey == "heatmap"
        val kind = if (legacyRaster) {
            MapLayerKind.RASTER
        } else {
            MapLayerKind.entries.firstOrNull { it.key == kindKey }
                ?: error("Layer '$id' has unknown kind '$kindKey'")
        }
        if (kind == MapLayerKind.ARROWS && settings.optStr("source") == SegmentsLayerType.LEGACY_TRAIL_HINTS) {
            return SegmentsLayerType.parse(id, settings)
        }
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
