package com.rpbritton.mapapp.core.model

import com.rpbritton.mapapp.core.model.layer.MapLayerInstance
import com.rpbritton.mapapp.core.model.layer.MapLayerTypes
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml

/** Writes the single `profiles.yaml` document (`profiles:` list plus shared presets). */
object ProfilesYaml {
    fun encode(profiles: List<SportProfile>, defaultKey: String? = null): String {
        val sharedPresets = profiles.map { it.heatmapPresets }.distinct().singleOrNull()
        val root = linkedMapOf<String, Any?>(
            "version" to 1,
            "default" to defaultKey,
            "heatmap_presets" to sharedPresets?.map(::presetToMap),
            "profiles" to profiles.map { profileToMap(it, includePresets = sharedPresets == null) },
        ).filterValues { it != null }
        val options = DumperOptions().apply {
            defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
            isPrettyFlow = true
            indent = 2
        }
        return Yaml(options).dump(root)
    }

    private fun profileToMap(profile: SportProfile, includePresets: Boolean): Map<String, Any?> = linkedMapOf(
        "key" to profile.key,
        "title" to profile.title,
        "tagline" to profile.tagline.takeIf { it.isNotBlank() },
        "icon" to profile.icon,
        "map_hint" to profile.mapHint.takeIf { it.isNotBlank() },
        "heatmap_presets" to if (includePresets) profile.heatmapPresets.map(::presetToMap) else null,
        "layers" to profile.layers.map(::layerToMap),
        "legends" to profile.legends.map(::legendToMap),
    ).filterValues { it != null }

    private fun layerToMap(layer: MapLayerInstance): Map<String, Any?> = linkedMapOf(
        "id" to layer.id,
        "kind" to layer.kind.key,
        "title" to layer.title,
        "enabled" to layer.enabled,
        "settings" to MapLayerTypes.encode(layer.config),
    )

    private fun legendToMap(legend: SportLegend): Map<String, Any?> = mapOf(
        "title" to legend.title,
        "attribute" to legend.attribute,
        "grades" to legend.grades.map { grade ->
            linkedMapOf(
                "level" to grade.level,
                "label" to grade.label,
                "color_hex" to grade.colorHex,
                "description" to grade.description,
            )
        },
    )

    private fun presetToMap(preset: HeatmapPreset): Map<String, Any?> = mapOf(
        "key" to preset.key,
        "title" to preset.title,
        "colors" to preset.colors,
        "hue_rotate" to preset.hueRotate,
        "saturation" to preset.saturation,
        "contrast" to preset.contrast,
    )
}
