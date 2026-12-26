package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.HeatmapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Inline URL-template raster overlay with colour-preset filters. */
object HeatmapStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.HEATMAP

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val heatmap = config as HeatmapLayerConfig
        if (heatmap.tileUrl.isBlank()) return
        val srcId = "heatmap-${layer.id}"
        val providerId = heatmapAuthProviderId(heatmap.loginUrl, heatmap.cookieDomain)
        val overlayPath = TileCatalog.overlayTilePath(providerId, heatmap.urlKey, heatmap.tileUrl)
        context.sources[srcId] = buildJsonObject {
            put("type", "raster")
            put(
                "tiles",
                buildJsonArray {
                    add(JsonPrimitive("${context.tiles}/overlay/$overlayPath/{z}/{x}/{y}.png"))
                },
            )
            put("minzoom", 10)
            // Strava and the bundled mock tiles end at zoom 15; MapLibre overzooms them above that.
            put("maxzoom", 15)
            put("tileSize", 256)
        }
        val presetKey = heatmap.colorPreset ?: context.profile.heatmapPresets.firstOrNull()?.key
        val preset = context.profile.heatmapPresets.firstOrNull { it.key == presetKey }
            ?: context.profile.heatmapPresets.firstOrNull()
        val template = context.templates["heatmap-weekly-raster"] ?: return
        context.dataLayers += context.rewriteLayer(template, "${layer.id}-raster", srcId) { obj ->
            val paint = obj["paint"]?.jsonObject ?: JsonObject(emptyMap())
            val updatedPaint = LinkedHashMap<String, JsonElement>(paint)
            updatedPaint["raster-opacity"] = JsonPrimitive(heatmap.opacity.coerceIn(0.0, 1.0))
            if (preset != null) {
                updatedPaint["raster-hue-rotate"] = JsonPrimitive(preset.hueRotate)
                updatedPaint["raster-saturation"] = JsonPrimitive(preset.saturation)
                updatedPaint["raster-contrast"] = JsonPrimitive(preset.contrast)
            }
            JsonObject(obj + ("paint" to JsonObject(updatedPaint)))
        }
    }
}
