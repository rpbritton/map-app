package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Trail segments rendered as translucent gray lines with direction chevrons. Overlapping and
 * bidirectional entries are cleaned/deduplicated by the app before display.
 */
@Serializable
@SerialName("segments")
data class SegmentsLayerConfig(
    val source: String = SOURCE_DEMO,
    val opacity: Double = 0.62,
    val spacingPx: Int? = 65,
    val cleanup: Boolean = true,
    val dedupe: Boolean = true,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.SEGMENTS

    companion object {
        const val SOURCE_DEMO = "demo"
    }
}

object SegmentsLayerType : MapLayerType {
    override val kind = MapLayerKind.SEGMENTS
    override val defaultTitle = "Segments"

    const val LEGACY_TRAIL_HINTS = "trail_hints"

    override fun parse(id: String, settings: YamlMap): SegmentsLayerConfig {
        val source = settings.optStr("source")?.takeIf { it != LEGACY_TRAIL_HINTS } ?: SegmentsLayerConfig.SOURCE_DEMO
        return SegmentsLayerConfig(
            source = source,
            opacity = (settings.optNumber("opacity") ?: 0.62).toDouble(),
            spacingPx = settings.optNumber("spacing_px")?.toInt() ?: 65,
            cleanup = settings.optBool("cleanup") ?: true,
            dedupe = settings.optBool("dedupe") ?: true,
        )
    }

    override fun validate(id: String, config: MapLayerConfig) {
        val segments = config as SegmentsLayerConfig
        require(segments.source == SegmentsLayerConfig.SOURCE_DEMO) {
            "Segments layer '$id' has unknown source '${segments.source}'"
        }
        require(segments.opacity in 0.0..1.0) { "Segments layer '$id' opacity must be between 0 and 1" }
        segments.spacingPx?.let { require(it > 0) { "Segments layer '$id' spacing_px must be positive" } }
    }

    override fun defaultConfig(profile: SportProfile): SegmentsLayerConfig = SegmentsLayerConfig()

    override fun subtitle(config: MapLayerConfig): String = "Segment lines & chevrons"

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val segments = config as SegmentsLayerConfig
        return buildMap {
            put("source", segments.source)
            put("opacity", segments.opacity)
            segments.spacingPx?.let { put("spacing_px", it) }
            put("cleanup", segments.cleanup)
            put("dedupe", segments.dedupe)
        }
    }
}
