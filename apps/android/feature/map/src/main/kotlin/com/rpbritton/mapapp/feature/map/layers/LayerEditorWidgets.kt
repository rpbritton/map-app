package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import kotlin.math.roundToInt

@Composable
internal fun OpacityAndSpacing(
    opacity: Double,
    onOpacity: (Double) -> Unit,
    opacityLabel: String = "Opacity",
    spacing: Int? = null,
    onSpacing: ((Int) -> Unit)? = null,
    spacingDefault: Int = 65,
) {
    var localOpacity by remember { mutableFloatStateOf(opacity.toFloat()) }
    LaunchedEffect(opacity) { localOpacity = opacity.toFloat() }
    Text(opacityLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Slider(
        value = localOpacity,
        onValueChange = { localOpacity = it },
        onValueChangeFinished = { onOpacity(localOpacity.toDouble()) },
        valueRange = 0.05f..1f,
    )
    if (onSpacing != null) {
        var localSpacing by remember { mutableFloatStateOf((spacing ?: spacingDefault).toFloat()) }
        LaunchedEffect(spacing) { localSpacing = (spacing ?: spacingDefault).toFloat() }
        Text("Spacing · ${localSpacing.roundToInt()} px", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = localSpacing,
            onValueChange = { localSpacing = it },
            onValueChangeFinished = { onSpacing(localSpacing.roundToInt()) },
            valueRange = 20f..160f,
        )
    }
}

@Composable
internal fun HexColorField(
    label: String,
    hex: String,
    onChange: (String) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    var text by remember(hex) { mutableStateOf(hex.uppercase()) }
    val focusManager = LocalFocusManager.current
    fun valid(value: String): Boolean = PoiLayerConfig.COLOR_PATTERN.matches(value.trim())
    fun commit() {
        val trimmed = text.trim().uppercase()
        if (valid(trimmed) && trimmed != hex.uppercase()) onChange(trimmed)
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        isError = !valid(text),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused && valid(text)) {
                    val trimmed = text.trim().uppercase()
                    if (trimmed != hex.uppercase()) onChange(trimmed)
                }
            },
    )
    Text(
        "Tap to pick a colour",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 6.dp)
            .then(Modifier.clickableNoRipple { showPicker = true }),
    )
    if (showPicker) {
        ColorPickerDialog(
            initialHex = hex,
            onDismiss = { showPicker = false },
            onConfirm = { picked ->
                text = picked.uppercase()
                onChange(picked.uppercase())
                showPicker = false
            },
        )
    }
}

@Composable
internal fun NumberSettingField(
    label: String,
    value: Double,
    integer: Boolean,
    onChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    fun format(number: Double): String = if (integer) number.roundToInt().toString() else number.toString()
    var text by remember(value) { mutableStateOf(format(value)) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = {
            text.trim().toDoubleOrNull()?.let(onChange)
            focusManager.clearFocus()
        }),
        modifier = modifier
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused) {
                    text.trim().toDoubleOrNull()?.let { parsed ->
                        if (format(parsed) != format(value)) onChange(parsed)
                    }
                }
            },
    )
}

@Composable
internal fun NumberPairRow(
    leftLabel: String,
    left: Double,
    rightLabel: String,
    right: Double,
    integer: Boolean = true,
    onLeft: (Double) -> Unit,
    onRight: (Double) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NumberSettingField(leftLabel, left, integer, onLeft, Modifier.weight(1f))
        NumberSettingField(rightLabel, right, integer, onRight, Modifier.weight(1f))
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = null,
        indication = null,
        onClick = onClick,
    )
