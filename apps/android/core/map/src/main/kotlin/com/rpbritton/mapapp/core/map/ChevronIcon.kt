package com.rpbritton.mapapp.core.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.rpbritton.mapapp.core.model.layer.PoiLayerConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Draws map symbols programmatically so no sprite sheet is needed offline. Icon names are shared
 * with the style assets and asserted by [MapStyleComposerTest].
 */
object MapIconNames {
    const val CHEVRON = "chevron"
    const val CHEVRON_BOTH = "chevron-both"
    const val WATER = "marker-water"
    const val SPRING = "marker-spring"
    const val PARKING = "marker-parking"
    const val PICNIC = "marker-picnic"
    const val SHELTER = "marker-shelter"
    const val VIEWPOINT = "marker-viewpoint"
    const val CAMP = "marker-camp"
    const val BIKE = "marker-bike"
    const val POI = "marker-poi"

    /** Every default image name a style may reference. */
    val all: Set<String> = setOf(CHEVRON, CHEVRON_BOTH, WATER, SPRING, PARKING, PICNIC, SHELTER, VIEWPOINT, CAMP, BIKE, POI)

    /** Stable icon-image name for a generated POI icon in a custom colour. */
    fun custom(base: String, hex: String): String = "$base-${hex.removePrefix("#").lowercase()}"

    /** Stable icon-image name for a generated chevron with custom fill/outline colours. */
    fun customChevron(base: String, fillHex: String, outlineHex: String): String =
        "${base}-${fillHex.removePrefix("#").lowercase()}-${outlineHex.removePrefix("#").lowercase()}"
}

object MapIcons {
    private val DEFAULT_ICON_CATEGORIES = mapOf(
        MapIconNames.WATER to "water",
        MapIconNames.SPRING to "spring",
        MapIconNames.PARKING to "parking",
        MapIconNames.PICNIC to "picnic",
        MapIconNames.SHELTER to "shelter",
        MapIconNames.VIEWPOINT to "viewpoint",
        MapIconNames.CAMP to "camp",
        MapIconNames.BIKE to "bike_repair",
        MapIconNames.POI to "poi",
    )

    /** Builds all default icon bitmaps to register on a freshly loaded style. */
    fun all(): Map<String, Bitmap> = mapOf(
        MapIconNames.CHEVRON to chevron(),
        MapIconNames.CHEVRON_BOTH to chevronBidirectional(),
    ) + DEFAULT_ICON_CATEGORIES.mapValues { (_, category) ->
        custom(category, PoiLayerConfig.DEFAULT_COLORS[category] ?: "#40566A")
    }

    /** Defaults plus colour-specific POI icons declared in the style's `map-app:icons` metadata. */
    fun forStyle(styleJson: String): Map<String, Bitmap> {
        val out = all().toMutableMap()
        val metadata = runCatching {
            Json.parseToJsonElement(styleJson).jsonObject["metadata"]?.jsonObject
                ?.get("map-app:icons")?.jsonObject
        }.getOrNull() ?: return out
        for ((name, spec) in metadata) {
            val raw = runCatching { spec.jsonPrimitive.content }.getOrNull() ?: continue
            val parts = raw.split(':')
            if (parts.size >= 3 && (parts[0] == "chevron" || parts[0] == "chevron-both")) {
                out[name] = chevronTinted(parts[1], parts[2], both = parts[0] == "chevron-both")
            } else if (parts.size >= 2) {
                out[name] = custom(parts[0], parts[1])
            }
        }
        return out
    }

    /** Draws one POI badge in [colorHex] using the same glyph as its default icon. */
    fun custom(category: String, colorHex: String): Bitmap {
        val fallback = PoiLayerConfig.DEFAULT_COLORS[category] ?: "#40566A"
        val color = runCatching { Color.parseColor(colorHex) }.getOrDefault(Color.parseColor(fallback))
        return when (category) {
            "water" -> water(spring = false, fillColor = color)
            "spring" -> water(spring = true, fillColor = color)
            "parking" -> badge(color, text("P", size = 38f, dy = 13f))
            "picnic" -> badge(color, ::drawPicnic)
            "shelter", "hut" -> badge(color, ::drawShelter)
            "viewpoint" -> badge(color, ::drawViewpoint)
            "camp" -> badge(color, ::drawCamp)
            "bike_repair" -> badge(color, ::drawBike)
            else -> badge(color, text("i", size = 34f, dy = 12f))
        }
    }

    private const val CANVAS = 72f
    private const val CENTER = CANVAS / 2f
    private const val BADGE_RADIUS = 29f

    /** Direction chevron in configurable fill/outline colours, rotated along a line by MapLibre. */
    fun chevronTinted(fillHex: String, outlineHex: String, both: Boolean = false): Bitmap {
        val size = 64
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val outlineColor = runCatching { Color.parseColor(outlineHex) }.getOrDefault(Color.parseColor("#3F4247"))
        val fillColor = runCatching { Color.parseColor(fillHex) }.getOrDefault(Color.parseColor("#7A7F85"))
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = outlineColor
            style = Paint.Style.STROKE
            strokeWidth = if (both) 9f else 10f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.STROKE
            strokeWidth = if (both) 5f else 5.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val paths = if (both) {
            listOf(
                Path().apply {
                    moveTo(10f, 19f)
                    lineTo(25f, 32f)
                    lineTo(10f, 45f)
                },
                Path().apply {
                    moveTo(54f, 19f)
                    lineTo(39f, 32f)
                    lineTo(54f, 45f)
                },
            )
        } else {
            listOf(
                Path().apply {
                    moveTo(20f, 14f)
                    lineTo(42f, 32f)
                    lineTo(20f, 50f)
                },
            )
        }
        for (path in paths) {
            canvas.drawPath(path, outline)
            canvas.drawPath(path, fill)
        }
        return bitmap
    }

    fun chevron(): Bitmap = chevronTinted("#7A7F85", "#3F4247", both = false)

    /** Two opposing chevrons for segments that run in both directions. */
    fun chevronBidirectional(): Bitmap = chevronTinted("#7A7F85", "#3F4247", both = true)

    fun water(spring: Boolean, fillColor: Int = Color.parseColor(PoiLayerConfig.DEFAULT_COLORS.getValue(if (spring) "spring" else "water"))): Bitmap {
        return badge(fillColor) { canvas, color ->
            val drop = Path().apply {
                moveTo(CENTER, 14f)
                cubicTo(43f, 24f, 52f, 32f, 52f, 42f)
                cubicTo(52f, 51f, 45f, 57f, CENTER, 57f)
                cubicTo(27f, 57f, 20f, 51f, 20f, 42f)
                cubicTo(20f, 32f, 29f, 24f, CENTER, 14f)
                close()
            }
            val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE
                style = Paint.Style.FILL
            }
            canvas.drawPath(drop, white)
            // Wave cut-out inside the drop distinguishes springs and echoes a water glyph.
            val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 3.2f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val wavePath = Path().apply {
                moveTo(26f, 43f)
                cubicTo(30f, 38f, 34f, 48f, 38f, 43f)
                cubicTo(41f, 39f, 44f, 46f, 46f, 43f)
            }
            canvas.drawPath(wavePath, wave)
        }
    }

    private fun badge(fillColor: Int, draw: (Canvas, Int) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(CANVAS.toInt(), CANVAS.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            setShadowLayer(3f, 0f, 1.5f, Color.parseColor("#55000000"))
        }
        canvas.drawCircle(CENTER, CENTER, BADGE_RADIUS + 4f, halo)
        halo.clearShadowLayer()
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(CENTER, CENTER, BADGE_RADIUS, body)
        draw(canvas, fillColor)
        return bitmap
    }

    private fun text(value: String, size: Float, dy: Float): (Canvas, Int) -> Unit = { canvas, ignored ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(value, CENTER, CENTER + dy, paint)
    }

    private fun stroke(color: Int = Color.WHITE, width: Float = 4.2f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun drawPicnic(canvas: Canvas, ignored: Int) {
        val p = stroke(width = 4.4f)
        canvas.drawLine(20f, 29f, 52f, 29f, p)
        canvas.drawLine(20f, 40f, 52f, 40f, p)
        canvas.drawLine(26f, 30f, 23f, 51f, p)
        canvas.drawLine(46f, 30f, 49f, 51f, p)
    }

    private fun drawShelter(canvas: Canvas, ignored: Int) {
        val p = stroke(width = 4.2f)
        val roof = Path().apply {
            moveTo(18f, 36f)
            lineTo(CENTER, 20f)
            lineTo(54f, 36f)
        }
        canvas.drawPath(roof, p)
        canvas.drawLine(25f, 37f, 25f, 52f, p)
        canvas.drawLine(47f, 37f, 47f, 52f, p)
        canvas.drawLine(29f, 44f, 43f, 44f, p)
    }

    private fun drawViewpoint(canvas: Canvas, fillColor: Int) {
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val eye = Path().apply {
            moveTo(18f, 36f)
            quadTo(CENTER, 17f, 54f, 36f)
            quadTo(CENTER, 55f, 18f, 36f)
            close()
        }
        canvas.drawPath(eye, white)
        val iris = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(CENTER, 36f, 6.5f, iris)
        canvas.drawCircle(CENTER, 36f, 2.8f, white)
    }

    private fun drawCamp(canvas: Canvas, fillColor: Int) {
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val tent = Path().apply {
            moveTo(CENTER, 17f)
            lineTo(55f, 52f)
            lineTo(17f, 52f)
            close()
        }
        canvas.drawPath(tent, white)
        val door = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        val doorway = Path().apply {
            moveTo(CENTER, 33f)
            lineTo(45f, 52f)
            lineTo(27f, 52f)
            close()
        }
        canvas.drawPath(doorway, door)
    }

    private fun drawBike(canvas: Canvas, ignored: Int) {
        val p = stroke(width = 4.0f)
        canvas.drawCircle(22f, 46f, 7.5f, p)
        canvas.drawCircle(50f, 46f, 7.5f, p)
        val frame = Path().apply {
            moveTo(22f, 46f)
            lineTo(34f, 28f)
            lineTo(50f, 46f)
            moveTo(34f, 28f)
            lineTo(31f, 46f)
            moveTo(40f, 30f)
            lineTo(50f, 46f)
            moveTo(28f, 25f)
            lineTo(39f, 25f)
            moveTo(45f, 23f)
            lineTo(51f, 23f)
            moveTo(45f, 23f)
            lineTo(40f, 30f)
        }
        canvas.drawPath(frame, p)
    }
}
