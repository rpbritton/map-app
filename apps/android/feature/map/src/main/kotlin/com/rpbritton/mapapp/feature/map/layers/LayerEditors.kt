package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.rpbritton.mapapp.core.model.HeatmapPreset
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.layer.MapLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.feature.map.ProviderLoginTarget

data class LayerEditorScope(
    val config: MapLayerConfig,
    val presets: List<HeatmapPreset>,
    val authStates: Map<String, OverlayAuthState>,
    val sharedCounts: Map<String, Int>,
    val onConfig: (MapLayerConfig) -> Unit,
    val onLogin: (ProviderLoginTarget) -> Unit,
    val onClearSession: (providerId: String, cookieDomain: String) -> Unit,
)

interface LayerEditor {
    val kind: MapLayerKind
    val icon: ImageVector
    @Composable fun Content(scope: LayerEditorScope)
}

object LayerEditors {
    val all: List<LayerEditor> = listOf(
        TopoLayerEditor,
        TrailsLayerEditor,
        PoiLayerEditor,
        HeatmapLayerEditor,
        SegmentsLayerEditor,
        RouteLayerEditor,
        ArrowsLayerEditor,
    )
    private val byKind = all.associateBy { it.kind }
    fun forKind(kind: MapLayerKind): LayerEditor =
        byKind[kind] ?: error("No layer editor for ${kind.key}")
}
