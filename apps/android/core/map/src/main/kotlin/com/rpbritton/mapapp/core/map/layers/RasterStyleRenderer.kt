package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.TileCatalog
import com.rpbritton.mapapp.core.model.heatmapAuthProviderId
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.RasterLayerConfig
import com.rpbritton.mapapp.core.model.layer.missingUrlVariables
import com.rpbritton.mapapp.core.model.layer.rasterPresetFor
import com.rpbritton.mapapp.core.model.layer.resolvedTileUrl
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Generic XYZ raster overlay with optional cookie auth and color-preset filters. */
object RasterStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.RASTER

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val raster = config as RasterLayerConfig
        if (raster.tileUrl.isBlank() || raster.missingUrlVariables().isNotEmpty()) return
        val srcId = "raster-${layer.id}"
        val providerId = heatmapAuthProviderId(raster.loginUrl, raster.cookieDomain)
        val overlayPath = TileCatalog.overlayTilePath(providerId, raster.resolvedTileUrl())
        context.sources[srcId] = buildJsonObject {
            put("type", "raster")
            put(
                "tiles",
                buildJsonArray {
                    add(JsonPrimitive("${context.tiles}/overlay/$overlayPath/{z}/{x}/{y}.png"))
                },
            )
            put("minzoom", raster.minZoom)
            put("maxzoom", raster.maxZoom)
            put("tileSize", raster.tileSize)
        }
        val preset = context.profile.rasterPresetFor(raster)
        val template = context.templates["raster-overlay"] ?: return
        context.dataLayers += context.rewriteLayer(template, "${layer.id}-raster", srcId) { obj ->
            val paint = obj["paint"]?.jsonObject ?: JsonObject(emptyMap())
            val updatedPaint = LinkedHashMap<String, JsonElement>(paint)
            updatedPaint["raster-opacity"] = JsonPrimitive(raster.opacity.coerceIn(0.0, 1.0))
            if (preset != null) {
                updatedPaint["raster-hue-rotate"] = JsonPrimitive(preset.hueRotate)
                updatedPaint["raster-saturation"] = JsonPrimitive(preset.saturation)
                updatedPaint["raster-contrast"] = JsonPrimitive(preset.contrast)
            }
            JsonObject(obj + ("paint" to JsonObject(updatedPaint)))
        }
    }
}
