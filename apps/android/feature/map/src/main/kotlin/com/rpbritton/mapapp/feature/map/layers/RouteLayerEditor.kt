package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.RouteLayerConfig

object RouteLayerEditor : LayerEditor {
    override val kind = MapLayerKind.ROUTE
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as RouteLayerConfig
        val onConfig: (RouteLayerConfig) -> Unit = { scope.onConfig(it) }
        SettingSwitchRow(
            icon = Icons.Rounded.Refresh,
            title = "Direction arrows",
            subtitle = "Chevrons along the selected route",
            checked = config.showArrows,
            onCheckedChange = { onConfig(config.copy(showArrows = it)) },
        )
        OpacityAndSpacing(
            opacity = config.opacity,
            onOpacity = { onConfig(config.copy(opacity = it)) },
            opacityLabel = "Route opacity",
        )
        OpacityAndSpacing(
            opacity = config.dimmedOpacity,
            onOpacity = { onConfig(config.copy(dimmedOpacity = it)) },
            opacityLabel = "Unselected opacity",
        )
        Text("LINE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HexColorField("Route colour", config.color, onChange = { onConfig(config.copy(color = it)) })
        NumberSettingField(
            label = "Width scale",
            value = config.widthScale,
            integer = false,
            onChange = { onConfig(config.copy(widthScale = it.coerceIn(0.25, 4.0))) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("ARROWS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HexColorField("Arrow colour", config.arrowColor, onChange = { onConfig(config.copy(arrowColor = it)) })
        HexColorField("Arrow outline", config.arrowOutlineColor, onChange = { onConfig(config.copy(arrowOutlineColor = it)) })
        NumberSettingField(
            label = "Arrow spacing (px)",
            value = config.arrowSpacingPx.toDouble(),
            integer = true,
            onChange = { onConfig(config.copy(arrowSpacingPx = it.toInt().coerceAtLeast(1))) },
            modifier = Modifier.fillMaxWidth(),
        )
        OpacityAndSpacing(
            opacity = config.arrowOpacity,
            onOpacity = { onConfig(config.copy(arrowOpacity = it)) },
            opacityLabel = "Arrow opacity",
        )
        NumberSettingField(
            label = "Arrow size scale",
            value = config.arrowSizeScale,
            integer = false,
            onChange = { onConfig(config.copy(arrowSizeScale = it.coerceIn(0.25, 4.0))) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("ROUTE PREVIEW", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HexColorField("Casing colour", config.casingColor, onChange = { onConfig(config.copy(casingColor = it)) })
        NumberPairRow(
            leftLabel = "Casing width",
            left = config.casingWidth,
            rightLabel = "Preview width",
            right = config.previewWidth,
            integer = false,
            onLeft = { onConfig(config.copy(casingWidth = it.coerceIn(0.0, 32.0))) },
            onRight = { onConfig(config.copy(previewWidth = it.coerceIn(0.0, 16.0))) },
        )
    }
}
