package com.rpbritton.mapapp.feature.map

import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.rpbritton.mapapp.core.data.overlay.mergeCookieHeaders
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

data class ProviderLoginTarget(
    val providerId: String,
    val providerName: String,
    val url: String,
    val cookieDomain: String?,
)

@Composable
fun OverlayLoginScreen(
    providerName: String,
    url: String,
    cookieDomain: String?,
    onCancel: () -> Unit,
    onCaptured: (cookieHeader: String) -> Unit,
) {
    var error by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Rounded.Close, contentDescription = "Cancel sign-in")
            }
            Column(Modifier.weight(1f)) {
                Text("Sign in to $providerName", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            IconButton(onClick = { webView?.loadUrl(url) }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reload page")
            }
            Button(
                onClick = {
                    val manager = CookieManager.getInstance()
                    val origin = cookieDomain?.takeIf { it.isNotBlank() }?.let { domain ->
                        if (domain.startsWith("http://") || domain.startsWith("https://")) domain else "https://$domain"
                    } ?: url
                    val cookie = mergeCookieHeaders(
                        manager.getCookie(url),
                        manager.getCookie(origin),
                        webView?.url?.takeIf { it.isNotBlank() }?.let(manager::getCookie),
                    )
                    if (cookie.isBlank()) {
                        error = "No cookies found yet — finish signing in, reload the page, then tap Done."
                    } else {
                        manager.flush()
                        onCaptured(cookie)
                    }
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("Done")
            }
        }
        if (error != null) {
            Text(
                text = error!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    loadUrl(url)
                    webView = this
                }
            },
            update = { view -> if (view.url != url && webView == view && view.progress == 0) view.loadUrl(url) },
            onRelease = { view ->
                runCatching {
                    view.stopLoading()
                    view.destroy()
                }
                webView = null
            },
        )
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Text(
                "Cookies stay on this device, encrypted with the Android Keystore. Sign in, reload the page if needed, then tap Done.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}
