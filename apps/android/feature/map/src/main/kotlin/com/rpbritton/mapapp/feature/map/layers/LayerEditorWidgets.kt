package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt

@Composable
internal fun OpacityAndSpacing(
    opacity: Double,
    onOpacity: (Double) -> Unit,
    spacing: Int? = null,
    onSpacing: ((Int) -> Unit)? = null,
) {
    var localOpacity by remember { mutableFloatStateOf(opacity.toFloat()) }
    LaunchedEffect(opacity) { localOpacity = opacity.toFloat() }
    Text("Opacity", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Slider(
        value = localOpacity,
        onValueChange = { localOpacity = it },
        onValueChangeFinished = { onOpacity(localOpacity.toDouble()) },
        valueRange = 0.05f..1f,
    )
    if (onSpacing != null) {
        var localSpacing by remember { mutableFloatStateOf((spacing ?: 65).toFloat()) }
        LaunchedEffect(spacing) { localSpacing = (spacing ?: 65).toFloat() }
        Text("Spacing · ${localSpacing.roundToInt()} px", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = localSpacing,
            onValueChange = { localSpacing = it },
            onValueChangeFinished = { onSpacing(localSpacing.roundToInt()) },
            valueRange = 20f..160f,
        )
    }
}
