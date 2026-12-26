package com.rpbritton.mapapp.feature.map.layers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rpbritton.mapapp.core.designsystem.components.StatusChip
import com.rpbritton.mapapp.core.model.OverlayAuthState
import com.rpbritton.mapapp.core.model.isValidHttpUrl
import com.rpbritton.mapapp.core.model.layer.RasterLayerType

@Composable
internal fun LoginUrlField(
    loginUrl: String?,
    onChange: (String?) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(loginUrl) { mutableStateOf(loginUrl.orEmpty()) }
    fun valid(text: String): Boolean = text.isBlank() || isValidHttpUrl(text.trim())
    fun commit() {
        val next = value.trim().ifEmpty { null }
        if (next != loginUrl) onChange(next)
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text("Login URL (optional)") },
        placeholder = { Text("https://example.com/login") },
        isError = !valid(value),
        supportingText = { Text("Layers with the same cookie domain share one sign-in") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused && valid(value)) {
                    val next = value.trim().ifEmpty { null }
                    if (next != loginUrl) onChange(next)
                }
            },
    )
}

@Composable
internal fun CookieDomainField(
    cookieDomain: String?,
    onChange: (String?) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var value by remember(cookieDomain) { mutableStateOf(cookieDomain.orEmpty()) }
    fun valid(text: String): Boolean = text.isBlank() || RasterLayerType.COOKIE_DOMAIN_PATTERN.matches(text.trim())
    fun commit() {
        val next = value.trim().ifEmpty { null }
        if (next != cookieDomain) onChange(next)
        focusManager.clearFocus()
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text("Cookie domain (optional)") },
        placeholder = { Text("example.com") },
        isError = !valid(value),
        supportingText = { Text("Overrides the login URL host for shared session lookup") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .onFocusChanged { state ->
                if (!state.isFocused && valid(value)) {
                    val next = value.trim().ifEmpty { null }
                    if (next != cookieDomain) onChange(next)
                }
            },
    )
}

@Composable
internal fun LayerAuthCard(
    domain: String,
    loginUrl: String?,
    authState: OverlayAuthState,
    sharedCount: Int,
    onLogin: () -> Unit,
    onClearSession: () -> Unit,
) {
    val needsReconnect = authState == OverlayAuthState.NEEDS_RECONNECT
    val signedIn = authState == OverlayAuthState.READY
    val statusText = when {
        needsReconnect -> "Reconnect needed"
        loginUrl == null -> "No login URL"
        authState == OverlayAuthState.READY -> "Signed in"
        else -> "Not signed in"
    }
    val statusIcon = when {
        needsReconnect -> Icons.Rounded.Lock
        loginUrl == null || authState == OverlayAuthState.READY -> Icons.Rounded.CheckCircle
        else -> Icons.Rounded.Lock
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Map, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Shared session · $domain",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Shared by $sharedCount layer${if (sharedCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusChip(
                    text = statusText,
                    icon = statusIcon,
                    containerColor = if (needsReconnect) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (needsReconnect) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (loginUrl != null) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!signedIn) {
                        FilledTonalButton(
                            onClick = onLogin,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (needsReconnect) "Reconnect" else "Sign in", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (signedIn || needsReconnect) {
                        TextButton(
                            onClick = onClearSession,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Forget session", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
