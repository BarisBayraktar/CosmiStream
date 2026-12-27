package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View

/**
 * Settings → Audio & Subtitles → Appearance, as on the desktop app: size, colour, outline or dark box, position and
 * weight of plain subtitles (SRT, VTT). mpv takes them as options ([mpvOptions]); ExoPlayer's SubtitleView as a
 * caption style (ExoBackend). [Preview] draws a sample the same way, for the settings page.
 */
internal object SubtitleStyle {
    const val KEY_SIZE = "subs.size"
    const val KEY_COLOR = "subs.color"
    const val KEY_BACKGROUND = "subs.background"
    const val KEY_POSITION = "subs.position"
    const val KEY_BOLD = "subs.bold"

    val SIZES = listOf("Small", "Normal", "Large", "Extra large")
    val COLORS = listOf("White", "Yellow", "Cyan", "Green")
    val BACKGROUNDS = listOf("Outline", "Shadow box")
    val POSITIONS = listOf("Bottom", "Raised")

    fun size(p: SharedPreferences) = p.getString(KEY_SIZE, "Normal") ?: "Normal"
    fun colorName(p: SharedPreferences) = p.getString(KEY_COLOR, "White") ?: "White"
    fun background(p: SharedPreferences) = p.getString(KEY_BACKGROUND, "Outline") ?: "Outline"
    fun position(p: SharedPreferences) = p.getString(KEY_POSITION, "Bottom") ?: "Bottom"
    fun bold(p: SharedPreferences) = p.getBoolean(KEY_BOLD, false)

    fun scale(p: SharedPreferences): Float = when (size(p)) {
        "Small" -> 0.8f
        "Large" -> 1.25f
        "Extra large" -> 1.55f
        else -> 1f
    }

    fun color(p: SharedPreferences): Int = when (colorName(p)) {
        "Yellow" -> Color.rgb(0xFF, 0xE1, 0x4D)
        "Cyan" -> Color.rgb(0x7F, 0xE8, 0xFF)
        "Green" -> Color.rgb(0x8C, 0xFF, 0x8C)
        else -> Color.WHITE
    }

    fun box(p: SharedPreferences) = background(p) == "Shadow box"
    fun raised(p: SharedPreferences) = position(p) == "Raised"

    /** Nothing chosen: ExoPlayer keeps the system caption style (Accessibility settings). */
    fun isDefault(p: SharedPreferences) =
        size(p) == "Normal" && colorName(p) == "White" && !box(p) && !raised(p) && !bold(p)

    /** mpv options for these settings (the desktop player's values). */
    fun mpvOptions(ctx: Context): List<Pair<String, String>> {
        val p = SplitPrefs.open(ctx)
        val c = color(p)
        val out = arrayListOf(
            "sub-scale" to scale(p).toString(),
            "sub-color" to String.format("#%02X%02X%02X", Color.red(c), Color.green(c), Color.blue(c)),
            "sub-border-style" to if (box(p)) "background-box" else "outline-and-shadow",
            "sub-pos" to if (raised(p)) "90" else "100",
            "sub-bold" to if (bold(p)) "yes" else "no",
        )
        if (box(p)) out += "sub-back-color" to "#A0000000"
        return out
    }

    /** A 16:9 "video frame" with a two-line sample subtitle drawn as mpv draws it with the current settings. */
    class Preview(context: Context, private val prefs: SharedPreferences) : View(context) {
        private val lines = listOf("The night is darkest", "just before the dawn.")
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        init {
            contentDescription = "Subtitle preview"
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            setMeasuredDimension(w, w * 9 / 16)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val radius = h * 0.04f
            rect.set(0f, 0f, w, h)
            canvas.save()
            val clip = android.graphics.Path().apply { addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW) }
            canvas.clipPath(clip)
            // Dusk: a sky fading to a warm horizon, a glow, dark hills where subtitles sit.
            paint.shader = LinearGradient(0f, 0f, 0f, h * 0.62f, Color.rgb(0x2B, 0x3E, 0x63), Color.rgb(0xC9, 0x7B, 0x52), Shader.TileMode.CLAMP)
            canvas.drawRect(rect, paint)
            paint.shader = RadialGradient(w * 0.68f, h * 0.58f, w * 0.32f, Color.argb(200, 255, 214, 150), Color.argb(0, 255, 214, 150), Shader.TileMode.CLAMP)
            canvas.drawRect(rect, paint)
            val hills = android.graphics.Path().apply {
                moveTo(0f, h * 0.66f); lineTo(w * 0.18f, h * 0.6f); lineTo(w * 0.36f, h * 0.68f); lineTo(w * 0.55f, h * 0.62f)
                lineTo(w * 0.78f, h * 0.7f); lineTo(w, h * 0.64f); lineTo(w, h); lineTo(0f, h); close()
            }
            paint.shader = LinearGradient(0f, h * 0.6f, 0f, h, Color.rgb(0x3A, 0x2E, 0x3A), Color.rgb(0x12, 0x10, 0x18), Shader.TileMode.CLAMP)
            canvas.drawPath(hills, paint)
            paint.shader = null

            // mpv: sub-font-size 55 on a 720-line frame times sub-scale, sub-margin-y 22, sub-pos 100 or 90.
            val scale = scale(prefs)
            paint.textSize = h * 55f / 720f * scale
            paint.typeface = if (bold(prefs)) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textAlign = Paint.Align.CENTER
            val fm = paint.fontMetrics
            val lineH = fm.descent - fm.ascent
            val bottom = if (raised(prefs)) h * 0.9f else h - h * 22f / 720f
            var y = bottom - lineH * lines.size - fm.ascent
            val border = maxOf(1.5f, h * 3f / 720f * scale)
            for (line in lines) {
                val tw = paint.measureText(line)
                if (box(prefs)) {
                    val pad = border * 2f
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(0xA0, 0, 0, 0)
                    canvas.drawRect(w / 2f - tw / 2f - pad, y + fm.ascent - pad / 2f, w / 2f + tw / 2f + pad, y + fm.descent + pad / 2f, paint)
                } else {
                    paint.style = Paint.Style.STROKE
                    paint.strokeJoin = Paint.Join.ROUND
                    paint.strokeWidth = border * 2f
                    paint.color = Color.argb(140, 0, 0, 0)
                    canvas.drawText(line, w / 2f + border * 0.8f, y + border * 0.8f, paint)
                    paint.color = Color.BLACK
                    canvas.drawText(line, w / 2f, y, paint)
                }
                paint.style = Paint.Style.FILL
                paint.color = color(prefs)
                canvas.drawText(line, w / 2f, y, paint)
                y += lineH
            }
            canvas.restore()
        }
    }
}
