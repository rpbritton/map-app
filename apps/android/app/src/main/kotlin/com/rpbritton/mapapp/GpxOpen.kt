package com.rpbritton.mapapp

import android.content.Intent
import android.net.Uri

/** Extracts the GPX Uri handed to map-app by Android's Open-with / Share intents. */
object GpxOpen {
    fun uriFrom(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
    }
}
