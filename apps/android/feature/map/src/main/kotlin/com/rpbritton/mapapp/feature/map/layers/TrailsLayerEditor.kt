package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import com.rpbritton.mapapp.core.designsystem.components.SettingSwitchRow
import com.rpbritton.mapapp.core.model.layer.MapLayerKind
import com.rpbritton.mapapp.core.model.layer.TrailsLayerConfig

object TrailsLayerEditor : LayerEditor {
    override val kind = MapLayerKind.TRAILS
    override val icon = Icons.Rounded.AltRoute

    @Composable
    override fun Content(scope: LayerEditorScope) {
        val config = scope.config as TrailsLayerConfig
        val onConfig: (TrailsLayerConfig) -> Unit = { scope.onConfig(it) }
        SettingSwitchRow(
            icon = Icons.Rounded.AltRoute,
            title = "Trail labels",
            checked = config.showLabels,
            onCheckedChange = { onConfig(config.copy(showLabels = it)) },
        )
        StyleAssetField(config.styleAsset) { onConfig(config.copy(styleAsset = it)) }
    }
}

@Composable
private fun StyleAssetField(value: String, onChange: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    var text by remember(value) { mutableStateOf(value) }
    fun commit() {
        val trimmed = text.trim()
        if (trimmed.isNotEmpty() && trimmed != value) onChange(trimmed)
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("Style asset") },
        placeholder = { Text("map_style/profile_mtb.json") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier.fillMaxWidth(),
    )
}
