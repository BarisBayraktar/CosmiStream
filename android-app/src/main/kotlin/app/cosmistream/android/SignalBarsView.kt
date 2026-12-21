package app.cosmistream.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Four rising bars, [bars] of them lit: the torrent "peer strength" indicator. */
class SignalBarsView(context: Context) : View(context) {

    var bars: Int = 0
        set(value) {
            val v = value.coerceIn(0, MAX)
            if (v != field) {
                field = v
                contentDescription = "Peer strength $v of $MAX"
                invalidate()
            }
        }

    var activeColor: Int = Color.WHITE
        set(value) { field = value; invalidate() }

    var inactiveColor: Int = Color.argb(70, 255, 255, 255)
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        contentDescription = "Peer strength 0 of $MAX"
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = (width - paddingLeft - paddingRight).toFloat()
        val h = (height - paddingTop - paddingBottom).toFloat()
        if (w <= 0f || h <= 0f) return
        val gap = w * 0.12f
        val barW = (w - gap * (MAX - 1)) / MAX
        val radius = barW / 3f
        for (i in 0 until MAX) {
            val barH = h * (i + 1) / MAX
            val left = paddingLeft + i * (barW + gap)
            rect.set(left, paddingTop + h - barH, left + barW, paddingTop + h)
            paint.color = if (i < bars) activeColor else inactiveColor
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    companion object {
        const val MAX = 4
    }
}
