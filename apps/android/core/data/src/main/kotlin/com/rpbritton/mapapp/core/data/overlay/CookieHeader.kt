package com.rpbritton.mapapp.core.data.overlay

/**
 * Merges WebView cookie headers for related URLs (for example the configured login page and the
 * apex cookie domain) into one `name=value; ...` header. Later values win for duplicate names so a
 * fresher cookie from the current page replaces an older one.
 */
fun mergeCookieHeaders(vararg headers: String?): String {
    val merged = LinkedHashMap<String, String>()
    for (header in headers) {
        if (header.isNullOrBlank()) continue
        for (part in header.split(';')) {
            val pair = part.trim()
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            merged[pair.substring(0, eq).trim()] = pair.substring(eq + 1).trim()
        }
    }
    return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
}
