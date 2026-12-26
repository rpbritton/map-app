package com.rpbritton.mapapp.core.data.tiles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.rpbritton.mapapp.core.model.RasterColorStop
import com.rpbritton.mapapp.core.model.RasterGradient
import java.io.ByteArrayOutputStream

/**
 * Applies a profile-defined intensity gradient to a grayscale PNG tile. Tile intensity is read
 * from the red channel (0..255); the ramp supplies RGB + alpha. Returns null when the bytes are
 * not a decodable image so callers can serve the original tile unchanged.
 */
object RasterColorizer {
    fun apply(png: ByteArray, stops: List<RasterColorStop>): ByteArray? {
        if (stops.isEmpty()) return null
        val source = runCatching { BitmapFactory.decodeByteArray(png, 0, png.size) }.getOrNull() ?: return null
        val gradient = RasterGradient.prepare(stops)
        return try {
            val width = source.width
            val height = source.height
            val pixels = IntArray(width * height)
            source.getPixels(pixels, 0, width, 0, 0, width, height)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                val intensity = ((pixel shr 16) and 0xFF) / 255.0
                val sourceAlpha = ((pixel ushr 24) and 0xFF) / 255.0
                val mapped = gradient.argb(intensity)
                val alpha = (((mapped ushr 24) and 0xFF) * sourceAlpha).toInt().coerceIn(0, 255)
                pixels[i] = (alpha shl 24) or (mapped and 0x00FFFFFF)
            }
            val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            output.setPixels(pixels, 0, width, 0, 0, width, height)
            ByteArrayOutputStream().use { stream ->
                output.compress(Bitmap.CompressFormat.PNG, 100, stream)
                stream.toByteArray()
            }.also { output.recycle() }
        } finally {
            source.recycle()
        }
    }
}
