package app.cosmistream.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.ViewOutlineProvider
import kotlin.math.max

/**
 * Cinematic artwork: a remote poster/backdrop bitmap ([setImage], centre-cropped) drawn over procedural
 * fallback art (a diagonal base gradient and two soft light glows seeded per title), which shows while the
 * image loads or when it fails. Optional fades into the page background (bottom) and a status-bar scrim (top)
 * are drawn on top of either.
 */
class ArtView(context: Context) : View(context) {

    private var topColor = Color.DKGRAY
    private var bottomColor = Color.BLACK
    private var seed = 0
    private var fadeColor: Int? = null
    private var fadeStart = 0.45f
    private var topScrim = false
    private var leftScrim = false
    private var cornerRadiusPx = 0f
    private var fallbackShadersDirty = true
    private var scrimShadersDirty = true

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaintA = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaintB = Paint(Paint.ANTI_ALIAS_FLAG)
    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val leftScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val imageMatrix = Matrix()
    private var image: Bitmap? = null
    private var imageAnimator: ValueAnimator? = null

    /**
     * Flatten (slow TV GPUs): once the image is fully shown, the image and its scrims are drawn once, off the main
     * thread, into one bitmap at the image's own resolution, and each frame then draws only that. A billboard was the
     * image plus three screen-sized gradients over the page (4x overdraw on two thirds of the screen), which a Mali-G31
     * at 1080p can't fill in a frame. For large artwork only (one extra bitmap per view).
     */
    var flatten = false
        set(value) {
            if (field == value) return
            field = value
            dropFlat()
        }
    private var flat: Bitmap? = null
    private var flatGen = 0
    private var flatPending = false
    private val flatPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val flatDst = android.graphics.RectF()

    private fun dropFlat() {
        flatGen++
        flat = null
        flatPending = false
    }

    /** Shows [bitmap] centre-cropped over the generated art (null returns to the generated art). */
    fun setImage(bitmap: Bitmap?, fadeIn: Boolean = false): ArtView {
        if (bitmap === image && (!fadeIn || imagePaint.alpha == 255)) return this
        imageAnimator?.cancel()
        imageAnimator = null
        dropFlat()
        image = bitmap
        rebuildImageMatrix()
        if (bitmap != null && fadeIn) {
            imagePaint.alpha = 0
            imageAnimator = ValueAnimator.ofInt(0, 255).apply {
                duration = 220L
                addUpdateListener {
                    imagePaint.alpha = it.animatedValue as Int
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (imageAnimator === animation) {
                            imageAnimator = null
                            invalidate() // flatten (if on) once the fade-in is done
                        }
                    }
                })
                start()
            }
        } else {
            imagePaint.alpha = 255
        }
        invalidate()
        return this
    }

    fun hasImage(): Boolean = image != null

    private fun rebuildImageMatrix() {
        val bmp = image ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || bmp.width <= 0 || bmp.height <= 0) return
        val scale = max(w / bmp.width, h / bmp.height)
        imageMatrix.reset()
        imageMatrix.setScale(scale, scale)
        imageMatrix.postTranslate((w - bmp.width * scale) / 2f, (h - bmp.height * scale) / 2f)
    }

    fun setArt(top: Int, bottom: Int, seed: Int): ArtView {
        if (this.topColor == top && this.bottomColor == bottom && this.seed == seed) return this
        this.topColor = top
        this.bottomColor = bottom
        this.seed = seed
        fallbackShadersDirty = true
        invalidate()
        return this
    }

    fun setFade(color: Int?, start: Float = 0.45f, topScrim: Boolean = false, leftScrim: Boolean = false): ArtView {
        if (this.fadeColor == color && this.fadeStart == start && this.topScrim == topScrim && this.leftScrim == leftScrim) {
            return this
        }
        this.fadeColor = color
        this.fadeStart = start
        this.topScrim = topScrim
        this.leftScrim = leftScrim
        scrimShadersDirty = true
        dropFlat()
        invalidate()
        return this
    }

    fun setCornerRadius(px: Float): ArtView {
        if (cornerRadiusPx == px && (px <= 0f || clipToOutline)) return this
        cornerRadiusPx = px
        if (px > 0f) {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
            clipToOutline = true
        } else {
            clipToOutline = false
        }
        invalidateOutline()
        return this
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        dropFlat()
        fallbackShadersDirty = true
        scrimShadersDirty = true
        rebuildImageMatrix()
    }

    private fun ensureFallbackShaders() {
        if (!fallbackShadersDirty) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = max(w, h)
        basePaint.shader = LinearGradient(0f, 0f, w * 0.6f, h, topColor, bottomColor, Shader.TileMode.CLAMP)

        val ax = w * (0.25f + (seed and 0xFF) / 255f * 0.55f)
        val ay = h * (0.18f + ((seed shr 8) and 0x7F) / 127f * 0.25f)
        glowPaintA.shader = RadialGradient(
            ax, ay, r * 0.62f,
            intArrayOf(withAlpha(lighten(topColor, 0.42f), 190), withAlpha(lighten(topColor, 0.2f), 70), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        val bx = w * (0.85f - ((seed shr 4) and 0xFF) / 255f * 0.55f)
        val by = h * (0.55f + ((seed shr 12) and 0x7F) / 127f * 0.3f)
        glowPaintB.shader = RadialGradient(
            bx, by, r * 0.5f,
            intArrayOf(withAlpha(lighten(bottomColor, 0.32f), 140), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        streakPaint.shader = LinearGradient(
            0f, h * 0.15f, w, h * 0.65f,
            intArrayOf(Color.TRANSPARENT, Color.argb(22, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.3f, 0.5f, 0.7f), Shader.TileMode.CLAMP
        )
        fallbackShadersDirty = false
    }

    private fun ensureScrimShaders() {
        if (!scrimShadersDirty) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        fadePaint.shader = fadeColor?.let {
            LinearGradient(
                0f, h * fadeStart, 0f, h,
                intArrayOf(withAlpha(it, 0), withAlpha(it, 200), it),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
            )
        }
        scrimPaint.shader = if (topScrim) {
            LinearGradient(0f, 0f, 0f, h * 0.22f, Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        } else null
        leftScrimPaint.shader = if (leftScrim) {
            val base = fadeColor ?: Color.BLACK
            LinearGradient(
                0f, 0f, w * 0.82f, 0f,
                intArrayOf(withAlpha(base, 245), withAlpha(base, 195), withAlpha(base, 72), Color.TRANSPARENT),
                floatArrayOf(0f, 0.36f, 0.64f, 1f), Shader.TileMode.CLAMP
            )
        } else null
        scrimShadersDirty = false
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val bmp = image
        val opaqueCover = bmp != null && !bmp.isRecycled && imagePaint.alpha == 255 && !bmp.hasAlpha()
        val f = flat
        if (flatten && f != null && opaqueCover) {
            flatDst.set(0f, 0f, w, h)
            canvas.drawBitmap(f, null, flatDst, flatPaint)
            return
        }
        if (flatten && opaqueCover && imageAnimator == null && !flatPending) requestFlat(bmp!!)
        if (!opaqueCover) {
            ensureFallbackShaders()
            canvas.drawRect(0f, 0f, w, h, basePaint)
            if (!plain) {
                canvas.drawRect(0f, 0f, w, h, glowPaintA)
                canvas.drawRect(0f, 0f, w, h, glowPaintB)
                canvas.drawRect(0f, 0f, w, h, streakPaint)
            }
        }
        if (bmp != null && !bmp.isRecycled) {
            canvas.drawBitmap(bmp, imageMatrix, imagePaint)
        }
        if (fadeColor != null || topScrim || leftScrim) {
            ensureScrimShaders()
            if (leftScrimPaint.shader != null) canvas.drawRect(0f, 0f, w * 0.82f, h, leftScrimPaint)
            if (scrimPaint.shader != null) canvas.drawRect(0f, 0f, w, h * 0.22f, scrimPaint)
            if (fadePaint.shader != null) canvas.drawRect(0f, h * fadeStart, w, h, fadePaint)
        }
    }

    /** Draws the image and its scrims into [flat] on [flattenExecutor]; shown from the next frame. */
    private fun requestFlat(bmp: Bitmap) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        ensureScrimShaders()
        // The image's own resolution is all the detail there is; the scrims are smooth gradients.
        val s = minOf(1f, max(bmp.width.toFloat() / w, bmp.height.toFloat() / h))
        val cw = (w * s).toInt().coerceAtLeast(1)
        val ch = (h * s).toInt().coerceAtLeast(1)
        val m = Matrix(imageMatrix)
        val left = leftScrimPaint.shader
        val top = scrimPaint.shader
        val fade = fadePaint.shader
        val fs = fadeStart
        val gen = flatGen
        flatPending = true
        val job = Runnable {
            val out = runCatching {
                Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).also { o ->
                    val c = Canvas(o)
                    c.scale(cw.toFloat() / w, ch.toFloat() / h)
                    c.drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG))
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    if (left != null) { p.shader = left; c.drawRect(0f, 0f, w * 0.82f, h.toFloat(), p) }
                    if (top != null) { p.shader = top; c.drawRect(0f, 0f, w.toFloat(), h * 0.22f, p) }
                    if (fade != null) { p.shader = fade; c.drawRect(0f, h * fs, w.toFloat(), h.toFloat(), p) }
                }
            }.getOrNull()
            post {
                if (gen != flatGen || image !== bmp || width != w || height != h) return@post
                flatPending = false
                if (out != null) {
                    // Uploaded to the GPU now, not in the frame that first draws it.
                    out.prepareToDraw()
                    flat = out
                    invalidate()
                }
            }
        }
        runCatching { flattenExecutor.execute(job) }.onFailure { flatPending = false }
    }

    override fun onDetachedFromWindow() {
        imageAnimator?.cancel()
        imageAnimator = null
        imagePaint.alpha = 255
        super.onDetachedFromWindow()
    }

    companion object {
        /** Slow TV boxes: the generated art is one fill, not four over each other. */
        @Volatile
        var plain = false

        private val flattenExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(BgThreads.factory("art-flatten"))

        fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

        fun lighten(color: Int, amount: Float): Int = blend(color, Color.WHITE, amount)

        fun blend(a: Int, b: Int, t: Float): Int {
            val r = t.coerceIn(0f, 1f)
            return Color.rgb(
                (Color.red(a) * (1 - r) + Color.red(b) * r).toInt(),
                (Color.green(a) * (1 - r) + Color.green(b) * r).toInt(),
                (Color.blue(a) * (1 - r) + Color.blue(b) * r).toInt()
            )
        }
    }
}
