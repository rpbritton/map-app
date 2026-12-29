package com.rpbritton.mapapp.core.data.overlay

import android.webkit.CookieManager
import android.webkit.WebStorage
import java.net.URI

/**
 * Clears a signed-in provider's cookies and origin storage from the app's WebView data store.
 * WebView has no domain-scoped remove API, so cookies are expired by name for the login URL and
 * cookie domain; other providers' sessions remain signed in.
 */
object WebViewSessions {
    private const val EXPIRED = "Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"

    fun clear(loginUrl: String?, cookieDomain: String?) {
        val urls = sessionUrls(loginUrl, cookieDomain)
        if (urls.isEmpty()) return
        val manager = CookieManager.getInstance()
        val names = urls
            .flatMap { cookieNames(manager.getCookie(it)) }
            .distinct()
        val domain = cookieDomain?.trim()?.trimStart('.')?.takeIf { it.isNotEmpty() }
            ?: urls.firstNotNullOfOrNull { hostOf(it) }
        if (names.isNotEmpty()) {
            val headers = expiryHeaders(names, domain)
            for (url in urls) {
                for (header in headers) manager.setCookie(url, header)
            }
        }
        manager.flush()

        val storage = WebStorage.getInstance()
        for (url in urls) {
            originOf(url)?.let(storage::deleteOrigin)
        }
    }

    internal fun sessionUrls(loginUrl: String?, cookieDomain: String?): List<String> {
        val urls = LinkedHashSet<String>()
        loginUrl?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { url ->
            urls += url
            originOf(url)?.let { urls += it }
        }
        val domain = cookieDomain?.trim()?.trimStart('.')?.takeIf { it.isNotEmpty() }
        if (domain != null) {
            urls += "https://$domain"
            urls += "https://www.$domain"
        }
        return urls.toList()
    }

    internal fun cookieNames(header: String?): List<String> = header
        .orEmpty()
        .split(';')
        .asSequence()
        .map { it.trim() }
        .mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) null else part.substring(0, eq).trim().takeIf { it.isNotEmpty() }
        }
        .distinct()
        .toList()

    internal fun expiryHeaders(names: List<String>, domain: String?): List<String> {
        val headers = ArrayList<String>(names.size * 3)
        for (name in names) {
            headers += "$name=; $EXPIRED"
            if (!domain.isNullOrBlank()) {
                headers += "$name=; $EXPIRED; Domain=$domain"
                headers += "$name=; $EXPIRED; Domain=.$domain"
            }
        }
        return headers
    }

    private fun originOf(url: String): String? = runCatching {
        val uri = URI(url)
        val scheme = uri.scheme ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        "$scheme://$host$port"
    }.getOrNull()

    private fun hostOf(url: String): String? = runCatching { URI(url).host }.getOrNull()
}
