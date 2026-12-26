package com.rpbritton.mapapp.core.model.layer

import com.rpbritton.mapapp.core.model.GeoBounds
import com.rpbritton.mapapp.core.model.SegmentCleanupOptions
import com.rpbritton.mapapp.core.model.SportProfile
import com.rpbritton.mapapp.core.model.YamlMap
import com.rpbritton.mapapp.core.model.isValidHttpUrl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Trail segments rendered as translucent lines with direction chevrons. Overlapping and
 * bidirectional entries are cleaned/deduplicated by the app before display. Without
 * [segmentsUrl] the configured bundled demo GeoJSON is used; a live GeoJSON endpoint may use
 * `{west}/{south}/{east}/{north}/{bbox}` placeholders and optional shared sign-in fields.
 */
@Serializable
@SerialName("segments")
data class SegmentsLayerConfig(
    val source: String = SOURCE_DEMO,
    val segmentsUrl: String? = null,
    val loginUrl: String? = null,
    val cookieDomain: String? = null,
    val opacity: Double = 0.62,
    val spacingPx: Int? = 65,
    val cleanup: Boolean = true,
    val dedupe: Boolean = true,
    val lineColor: String = "#5F6670",
    val chevronColor: String = "#7A7F85",
    val chevronOutlineColor: String = "#3F4247",
    val lineOpacity: Double = 0.34,
    val widthScale: Double = 1.0,
    val chevronSizeScale: Double = 1.0,
    val minZoom: Int = 11,
    val demoAsset: String = DEFAULT_DEMO_ASSET,
    val boundsExpandKm: Double = 2.0,
    /** `[west, south, east, north]` fallback fetch bounds when no route is selected. */
    val defaultBounds: List<Double>? = null,
    val requestIntervalMs: Long = 80L,
    val requestHeaders: Map<String, String> = emptyMap(),
    val minPointSpacingMeters: Double = 1.5,
    val minSegmentLengthMeters: Double = 12.0,
    val simplifyToleranceMeters: Double = 2.0,
    val sampleStepMeters: Double = 12.0,
    val matchToleranceMeters: Double = 18.0,
    val overlapThreshold: Double = 0.85,
) : MapLayerConfig {
    override val kind: MapLayerKind get() = MapLayerKind.SEGMENTS

    val usesLiveSource: Boolean get() = !segmentsUrl.isNullOrBlank()

    val cleanupOptions: SegmentCleanupOptions
        get() = SegmentCleanupOptions(
            minPointSpacingMeters = minPointSpacingMeters,
            minSegmentLengthMeters = minSegmentLengthMeters,
            simplifyToleranceMeters = simplifyToleranceMeters,
            sampleStepMeters = sampleStepMeters,
            matchToleranceMeters = matchToleranceMeters,
            overlapThreshold = overlapThreshold,
        )

    val defaultBoundsGeo: GeoBounds?
        get() = defaultBounds?.takeIf { it.size == 4 }?.let { b ->
            GeoBounds(south = b[1], west = b[0], north = b[3], east = b[2])
        }

    companion object {
        const val SOURCE_DEMO = "demo"
        const val DEFAULT_DEMO_ASSET = "demo/segments.geojson"
    }
}

object SegmentsLayerType : MapLayerType {
    override val kind = MapLayerKind.SEGMENTS
    override val defaultTitle = "Segments"

    const val LEGACY_TRAIL_HINTS = "trail_hints"
    private val colorPattern = Regex("^#[0-9A-Fa-f]{6}$")
    private val demoAssetPattern = Regex("^[A-Za-z0-9_./-]+$")

    override fun parse(id: String, settings: YamlMap): SegmentsLayerConfig {
        val source = settings.optStr("source")?.takeIf { it != LEGACY_TRAIL_HINTS } ?: SegmentsLayerConfig.SOURCE_DEMO
        return SegmentsLayerConfig(
            source = source,
            segmentsUrl = settings.optStr("segments_url"),
            loginUrl = settings.optStr("login_url"),
            cookieDomain = settings.optStr("cookie_domain"),
            opacity = (settings.optNumber("opacity") ?: 0.62).toDouble(),
            spacingPx = settings.optNumber("spacing_px")?.toInt() ?: 65,
            cleanup = settings.optBool("cleanup") ?: true,
            dedupe = settings.optBool("dedupe") ?: true,
            lineColor = settings.optStr("line_color") ?: "#5F6670",
            chevronColor = settings.optStr("chevron_color") ?: "#7A7F85",
            chevronOutlineColor = settings.optStr("chevron_outline_color") ?: "#3F4247",
            lineOpacity = (settings.optNumber("line_opacity") ?: 0.34).toDouble(),
            widthScale = (settings.optNumber("width_scale") ?: 1.0).toDouble(),
            chevronSizeScale = (settings.optNumber("chevron_size_scale") ?: 1.0).toDouble(),
            minZoom = settings.optNumber("min_zoom")?.toInt() ?: 11,
            demoAsset = settings.optStr("demo_asset") ?: SegmentsLayerConfig.DEFAULT_DEMO_ASSET,
            boundsExpandKm = (settings.optNumber("bounds_expand_km") ?: 2.0).toDouble(),
            defaultBounds = settings.optList("default_bounds").map { (it as Number).toDouble() }.takeIf { it.isNotEmpty() },
            requestIntervalMs = settings.optNumber("request_interval_ms")?.toLong() ?: 80L,
            requestHeaders = settings.optMap("request_headers").raw.entries.associate { (key, value) ->
                key.trim() to (value?.toString()?.trim().orEmpty())
            }.filter { (key, value) -> key.isNotEmpty() && value.isNotEmpty() },
            minPointSpacingMeters = (settings.optNumber("min_point_spacing_m") ?: 1.5).toDouble(),
            minSegmentLengthMeters = (settings.optNumber("min_segment_length_m") ?: 12.0).toDouble(),
            simplifyToleranceMeters = (settings.optNumber("simplify_tolerance_m") ?: 2.0).toDouble(),
            sampleStepMeters = (settings.optNumber("sample_step_m") ?: 12.0).toDouble(),
            matchToleranceMeters = (settings.optNumber("match_tolerance_m") ?: 18.0).toDouble(),
            overlapThreshold = (settings.optNumber("overlap_threshold") ?: 0.85).toDouble(),
        )
    }

    override fun validate(id: String, config: MapLayerConfig) {
        val segments = config as SegmentsLayerConfig
        require(segments.source.isNotBlank()) { "Segments layer '$id' source must not be blank" }
        segments.segmentsUrl?.let { url ->
            require(isValidHttpUrl(url)) { "Segments layer '$id' segments_url must be an http(s) URL" }
        }
        segments.loginUrl?.let { url ->
            require(isValidHttpUrl(url)) { "Segments layer '$id' login_url must be an http(s) URL" }
        }
        require(segments.opacity in 0.0..1.0) { "Segments layer '$id' opacity must be between 0 and 1" }
        require(segments.lineOpacity in 0.0..1.0) { "Segments layer '$id' line_opacity must be between 0 and 1" }
        require(segments.spacingPx?.let { it > 0 } ?: true) { "Segments layer '$id' spacing_px must be positive" }
        require(colorPattern.matches(segments.lineColor)) { "Segments layer '$id' line_color must be #RRGGBB" }
        require(colorPattern.matches(segments.chevronColor)) { "Segments layer '$id' chevron_color must be #RRGGBB" }
        require(colorPattern.matches(segments.chevronOutlineColor)) { "Segments layer '$id' chevron_outline_color must be #RRGGBB" }
        require(segments.widthScale in 0.25..4.0) { "Segments layer '$id' width_scale must be 0.25..4" }
        require(segments.chevronSizeScale in 0.25..4.0) { "Segments layer '$id' chevron_size_scale must be 0.25..4" }
        require(segments.minZoom in 0..22) { "Segments layer '$id' min_zoom must be 0..22" }
        require(demoAssetPattern.matches(segments.demoAsset) && !segments.demoAsset.contains("..")) {
            "Segments layer '$id' demo_asset must be a bundled asset path"
        }
        require(segments.boundsExpandKm >= 0.0) { "Segments layer '$id' bounds_expand_km must be non-negative" }
        segments.defaultBounds?.let { b ->
            require(b.size == 4 && b[0] <= b[2] && b[1] <= b[3]) {
                "Segments layer '$id' default_bounds must be [west, south, east, north]"
            }
        }
        require(segments.requestIntervalMs >= 0) { "Segments layer '$id' request_interval_ms must be non-negative" }
        segments.requestHeaders.forEach { (key, value) ->
            require(key.isNotBlank() && value.isNotBlank() && '\n' !in key && '\r' !in key && '\n' !in value && '\r' !in value) {
                "Segments layer '$id' request_headers must contain non-blank single-line values"
            }
        }
        require(segments.minPointSpacingMeters > 0.0) { "Segments layer '$id' min_point_spacing_m must be positive" }
        require(segments.minSegmentLengthMeters >= 0.0) { "Segments layer '$id' min_segment_length_m must be non-negative" }
        require(segments.simplifyToleranceMeters >= 0.0) { "Segments layer '$id' simplify_tolerance_m must be non-negative" }
        require(segments.sampleStepMeters > 0.0) { "Segments layer '$id' sample_step_m must be positive" }
        require(segments.matchToleranceMeters > 0.0) { "Segments layer '$id' match_tolerance_m must be positive" }
        require(segments.overlapThreshold in 0.0..1.0) { "Segments layer '$id' overlap_threshold must be 0..1" }
    }

    override fun defaultConfig(profile: SportProfile): SegmentsLayerConfig = SegmentsLayerConfig()

    override fun subtitle(config: MapLayerConfig): String {
        val segments = config as SegmentsLayerConfig
        val host = segments.segmentsUrl?.substringAfter("://")?.substringBefore('/')
        return if (host.isNullOrBlank()) "Segment lines & chevrons" else "Segments · $host"
    }

    override fun encode(config: MapLayerConfig): Map<String, Any?> {
        val segments = config as SegmentsLayerConfig
        return buildMap {
            put("source", segments.source)
            segments.segmentsUrl?.let { put("segments_url", it) }
            segments.loginUrl?.let { put("login_url", it) }
            segments.cookieDomain?.let { put("cookie_domain", it) }
            put("opacity", segments.opacity)
            segments.spacingPx?.let { put("spacing_px", it) }
            put("cleanup", segments.cleanup)
            put("dedupe", segments.dedupe)
            if (segments.lineColor != "#5F6670") put("line_color", segments.lineColor)
            if (segments.chevronColor != "#7A7F85") put("chevron_color", segments.chevronColor)
            if (segments.chevronOutlineColor != "#3F4247") put("chevron_outline_color", segments.chevronOutlineColor)
            if (segments.lineOpacity != 0.34) put("line_opacity", segments.lineOpacity)
            if (segments.widthScale != 1.0) put("width_scale", segments.widthScale)
            if (segments.chevronSizeScale != 1.0) put("chevron_size_scale", segments.chevronSizeScale)
            if (segments.minZoom != 11) put("min_zoom", segments.minZoom)
            if (segments.demoAsset != SegmentsLayerConfig.DEFAULT_DEMO_ASSET) put("demo_asset", segments.demoAsset)
            if (segments.boundsExpandKm != 2.0) put("bounds_expand_km", segments.boundsExpandKm)
            segments.defaultBounds?.let { put("default_bounds", it) }
            if (segments.requestIntervalMs != 80L) put("request_interval_ms", segments.requestIntervalMs)
            if (segments.requestHeaders.isNotEmpty()) put("request_headers", segments.requestHeaders)
            if (segments.minPointSpacingMeters != 1.5) put("min_point_spacing_m", segments.minPointSpacingMeters)
            if (segments.minSegmentLengthMeters != 12.0) put("min_segment_length_m", segments.minSegmentLengthMeters)
            if (segments.simplifyToleranceMeters != 2.0) put("simplify_tolerance_m", segments.simplifyToleranceMeters)
            if (segments.sampleStepMeters != 12.0) put("sample_step_m", segments.sampleStepMeters)
            if (segments.matchToleranceMeters != 18.0) put("match_tolerance_m", segments.matchToleranceMeters)
            if (segments.overlapThreshold != 0.85) put("overlap_threshold", segments.overlapThreshold)
        }
    }
}
