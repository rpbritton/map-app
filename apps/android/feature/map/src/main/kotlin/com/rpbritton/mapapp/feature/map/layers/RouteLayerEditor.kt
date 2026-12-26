package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig

object RouteLayerEditor : LayerEditor {
    override val kind = MapLayerKind.ROUTE
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as RouteLayerConfig
        SettingSwitchRow(
            icon = Icons.Rounded.Refresh,
            title = "Direction arrows",
            subtitle = "Chevrons along the selected route",
            checked = config.showArrows,
            onCheckedChange = { scope.onConfig(config.copy(showArrows = it)) },
        )
        OpacityAndSpacing(
            opacity = config.opacity,
            onOpacity = { scope.onConfig(config.copy(opacity = it)) },
        )
    }
}
