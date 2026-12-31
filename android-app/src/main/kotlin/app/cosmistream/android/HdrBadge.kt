package app.cosmistream.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.ceil

/** The player's HDR badge, in each format's own style (the desktop's HdrBadge.java and the TV app's .hdr-badge match it). */
@SuppressLint("ViewConstructor")
internal class HdrBadge(ctx: Context, face: Typeface, streamName: String) : View(ctx) {
    private val named = TorrentHealth.namedHdr(streamName)
    private val screenHdr = Hdr.displaySupportsHdr(ctx)
    private val d = resources.displayMetrics.density
    private var kind: TorrentHealth.HdrKind? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = face; textSize = 13f * d }
    private val box = RectF()

    init { visibility = GONE }

    /** Shows what [player] has decoded; bright when HDR reaches the screen. False: SDR, or not known yet. */
    fun follow(player: MpvPlayer): Boolean {
        val now = player.hdrKind(named)
        show(now, onScreen = player.usingExo && screenHdr)
        return now != null
    }

    private fun show(kind: TorrentHealth.HdrKind?, onScreen: Boolean) {
        alpha = if (onScreen) 1f else 0.55f
        if (kind == this.kind) return
        this.kind = kind
        contentDescription = kind?.label
        visibility = if (kind == null) GONE else VISIBLE
        requestLayout()
        invalidate()
    }

    private fun word() = if (kind == TorrentHealth.HdrKind.DOLBY_VISION) "VISION" else kind?.label.orEmpty()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val extra = if (kind == TorrentHealth.HdrKind.DOLBY_VISION) 26f else 14f
        setMeasuredDimension(ceil(paint.measureText(word()) + extra * d).toInt(), ceil(22f * d).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val base = height / 2f - (paint.ascent() + paint.descent()) / 2
        if (kind == TorrentHealth.HdrKind.DOLBY_VISION) {
            // Two D shapes facing each other.
            val w = 20f * d
            val h = 14f * d
            val top = (height - h) / 2
            val r = w / 2 - d
            box.set(-r, top, r, top + h)
            canvas.drawArc(box, -90f, 180f, true, paint)
            box.set(w - r, top, w + r, top + h)
            canvas.drawArc(box, 90f, 180f, true, paint)
            canvas.drawText(word(), 26f * d, base, paint)
        } else {
            val line = 1.5f * d
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            box.set(line / 2, line / 2, width - line / 2, height - line / 2)
            canvas.drawRoundRect(box, 4f * d, 4f * d, paint)
            paint.style = Paint.Style.FILL
            canvas.drawText(word(), 7f * d, base, paint)
        }
    }
}
