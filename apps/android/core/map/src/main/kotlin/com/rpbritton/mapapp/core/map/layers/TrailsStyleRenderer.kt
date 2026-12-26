package com.rpbritton.mapapp.core.map.layers

import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.TrailsLayerConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Trail fragment from a profile style asset, coloured by the active automatic mapping. */
object TrailsStyleRenderer : MapLayerStyleRenderer {
    override val kind = MapLayerKind.TRAILS

    override fun render(context: LayerStyleContext, layer: MapLayerInstance, config: MapLayerConfig) {
        val trails = config as TrailsLayerConfig
        context.ensureSelectedTrailHighlight()
        val fragment = TrailColorTokens.resolve(
            context.source.assetJson(trails.styleAsset).let { MapStyleJson.parseObject(it) },
            context.profile,
            context.mapping,
        ) as JsonObject
        fragment["layers"]?.jsonArray?.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val orig = obj["id"]?.let(context::stringContent) ?: "layer"
            context.dataLayers += context.rename(obj, "${layer.id}-$orig")
        }
        if (trails.showLabels) {
            fragment["labels"]?.let { it as? JsonArray }?.forEach { element ->
                val obj = element as? JsonObject ?: return@forEach
                val orig = obj["id"]?.let(context::stringContent) ?: "labels"
                context.trailLabels += context.rename(obj, "${layer.id}-$orig")
            }
        }
    }
}
