package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.toColorOrNull
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import kotlin.math.roundToInt

/**
 * HSV color picker with direct raw-hex entry. Sliders and the hex field stay synchronized; both
 * accept `#RRGGBB` (the `#` is optional while typing).
 */
@Composable
internal fun ColorPickerDialog(
    initialHex: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val initialColor = initialHex.toColorOrNull() ?: Color(0xFF40566A)
    val initialHsv = remember(initialHex) { initialColor.toHsv() }
    var hue by remember(initialHex) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(initialHex) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(initialHex) { mutableFloatStateOf(initialHsv[2]) }
    var hex by remember(initialHex) { mutableStateOf(initialHex.uppercase()) }
    val parsed = remember(hex) { normalizeHex(hex) }
    val preview = if (parsed != null) parsed.toColorOrNull() ?: initialColor else hsv(hue, saturation, value)

    fun updateFromHsv(h: Float, s: Float, v: Float) {
        hue = h
        saturation = s
        value = v
        hex = hsv(h, s, v).toHexRgb()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pick color") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(preview, CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { text ->
                            hex = text.uppercase()
                            normalizeHex(text)?.toColorOrNull()?.let { color ->
                                val next = color.toHsv()
                                hue = next[0]
                                saturation = next[1]
                                value = next[2]
                            }
                        },
                        label = { Text("Hex") },
                        placeholder = { Text("#40566A") },
                        isError = parsed == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { parsed?.let(onConfirm) }),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("Hue · ${hue.roundToInt()}°", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = hue,
                    onValueChange = { updateFromHsv(it, saturation, value) },
                    valueRange = 0f..360f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Saturation · ${(saturation * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = saturation,
                    onValueChange = { updateFromHsv(hue, it, value) },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Brightness · ${(value * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = value,
                    onValueChange = { updateFromHsv(hue, saturation, it) },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = parsed != null && PoiLayerConfig.COLOR_PATTERN.matches(parsed ?: ""),
            ) { Text("Use color") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun normalizeHex(raw: String): String? {
    val digits = raw.trim().removePrefix("#")
    return if (digits.length == 6 && digits.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
        "#${digits.uppercase()}"
    } else {
        null
    }
}

private fun Color.toHexRgb(): String = String.format("#%06X", toArgb() and 0xFFFFFF)

private fun Color.toHsv(): FloatArray {
    val arsc = android.graphics.Color.argb(alpha, red, green, blue)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(arsc, hsv)
    return hsv
}

private fun hsv(h: Float, s: Float, v: Float): Color =
    Color(android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))))
