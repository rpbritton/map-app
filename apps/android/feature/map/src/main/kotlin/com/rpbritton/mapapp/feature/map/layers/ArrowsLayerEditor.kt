package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import com.rpbritton.mapapp.core.model.layer.ArrowsLayerConfig
import com.rpbritton.mapapp.core.model.layer.MapLayerKind

object ArrowsLayerEditor : LayerEditor {
    override val kind = MapLayerKind.ARROWS
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as ArrowsLayerConfig
        val onConfig: (ArrowsLayerConfig) -> Unit = { scope.onConfig(it) }
        Text(
            "DIRECTION ARROWS",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextValueField("Vector source layer", config.vectorLayer) { onConfig(config.copy(vectorLayer = it)) }
        TextValueField("One-way attribute", config.attribute) { onConfig(config.copy(attribute = it)) }
        HexColorField("Arrow colour", config.color, onChange = { onConfig(config.copy(color = it)) })
        HexColorField("Arrow outline", config.outlineColor, onChange = { onConfig(config.copy(outlineColor = it)) })
        OpacityAndSpacing(
            opacity = config.opacity,
            onOpacity = { onConfig(config.copy(opacity = it)) },
            spacing = config.spacingPx,
            onSpacing = { onConfig(config.copy(spacingPx = it)) },
            spacingDefault = 70,
        )
        NumberSettingField(
            label = "Arrow size scale",
            value = config.iconSizeScale,
            integer = false,
            onChange = { onConfig(config.copy(iconSizeScale = it.coerceIn(0.25, 4.0))) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TextValueField(label: String, value: String, onChange: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
            val trimmed = text.trim()
            if (trimmed.isNotEmpty() && trimmed != value) onChange(trimmed)
            focusManager.clearFocus()
        }),
        modifier = Modifier.fillMaxWidth(),
    )
}
