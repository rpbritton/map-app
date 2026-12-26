package com.rpbritton.mapapp.core.data.gpx

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

/** Reads a GPX document from a content/file Uri delivered by Android's Open-with, Share or picker. */
object GpxFileReader {
    fun read(context: Context, uri: Uri, mimeType: String? = null): Pair<String, ByteArray>? {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "route.gpx"
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
            .getOrNull() ?: return null
        val looksGpx = name.endsWith(".gpx", ignoreCase = true) ||
            mimeType == "application/gpx+xml" ||
            bytes.decodeToString(0, minOf(bytes.size, 2048)).contains("<gpx", ignoreCase = true)
        return if (looksGpx) name to bytes else null
    }
}
