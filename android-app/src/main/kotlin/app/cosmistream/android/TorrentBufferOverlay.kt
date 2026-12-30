package app.cosmistream.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * CosmiStream signature Cosmic Cinema video opening animation:
 * - Breathing dimmed cinema backdrop with deep radial vignette
 * - Subtle drifting starlight dust field + warm ambient nebula aura
 * - Counter-rotating dual-orbit glowing comet aperture with leading starhead + pulsing play emblem or live %
 * - Smoothly breathing cinema title & subtitle
 * - Frosted glass status capsule with pulsing status indicator & luminous sweep progress bar
 * - Silky entrance fade/scale and reveal exit transition when the first frame is ready
 */
internal class TorrentBufferOverlay(
    context: Context,
    title: String,
    subtitle: String,
    private val accentColor: Int,
    backdropArt: ArtView? = null,
    private val compact: Boolean = false,
    /** Slow TV boxes: a still backdrop, and the motion at half the frame rate. */
    private val calm: Boolean = false
) : FrameLayout(context) {
    private var skipFrame = false

    private val d = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * d).toInt()
    private fun dpf(v: Float): Float = v * d

    private val backdropRef: ArtView? = backdropArt
    private val starfieldView: CosmicStarfieldView
    private val apertureView: CosmicApertureView
    private val titleView: TextView
    private val subtitleView: TextView
    private val dotView: View
    private val stageView: TextView
    private val statsView: TextView
    private val percentView: TextView
    private val pulseBarView: CosmicShimmerBarView
    private val centerColumn: LinearLayout

    private var animator: ValueAnimator? = null
    private var phase = 0f // continuous 0..1 cycle (~2.6s)
    private var currentPercent = 0

    init {
        setBackgroundColor(Color.parseColor("#080A12"))

        if (backdropArt != null) {
            backdropArt.alpha = 0.28f
            addView(backdropArt, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        // Deep cinema radial vignette + breathing nebula aura + drifting starlight dust
        starfieldView = CosmicStarfieldView(context, accentColor, title.hashCode())
        addView(starfieldView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        centerColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(if (compact) 16 else 28), dp(if (compact) 12 else 24), dp(if (compact) 16 else 28), dp(if (compact) 12 else 24))
        }

        // Dual-orbit Cosmic Aperture emblem + centered play mark / percentage
        val orbSize = dp(if (compact) 78 else 128)
        val ringBox = FrameLayout(context)
        apertureView = CosmicApertureView(context, accentColor, compact)
        ringBox.addView(apertureView, LayoutParams(orbSize, orbSize, Gravity.CENTER))
        percentView = TextView(context).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = if (compact) 13.5f else 18f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        ringBox.addView(percentView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        centerColumn.addView(ringBox, LinearLayout.LayoutParams(orbSize + dp(8), orbSize + dp(8)))

        // Smoothly breathing cinema title
        titleView = TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = if (compact) 16.5f else 25f
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = if (compact) 1 else 2
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(dpf(14f), 0f, dpf(3f), Color.argb(180, 0, 0, 0))
            setPadding(0, dp(if (compact) 8 else 14), 0, 0)
            visibility = if (title.isBlank()) View.GONE else View.VISIBLE
        }
        centerColumn.addView(titleView, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        subtitleView = TextView(context).apply {
            text = subtitle
            setTextColor(Color.argb(185, 255, 255, 255))
            textSize = if (compact) 12f else 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = if (subtitle.isBlank()) View.GONE else View.VISIBLE
            setPadding(0, dp(3), 0, 0)
        }
        centerColumn.addView(subtitleView, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        // Frosted glass status capsule
        val statsPill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Color.argb(185, 16, 19, 30))
                cornerRadius = dpf(16f)
                setStroke(dp(1), Color.argb(44, 255, 255, 255))
            }
            setPadding(dp(if (compact) 16 else 22), dp(if (compact) 9 else 13), dp(if (compact) 16 else 22), dp(if (compact) 10 else 13))
        }

        val stageRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        dotView = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accentColor)
            }
        }
        stageView = TextView(context).apply {
            text = "Opening stream…"
            setTextColor(Color.WHITE)
            textSize = if (compact) 12.5f else 14.5f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        stageRow.addView(dotView, LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(8) })
        stageRow.addView(stageView)

        statsView = TextView(context).apply {
            text = ""
            setTextColor(Color.argb(190, 255, 255, 255))
            textSize = if (compact) 11.5f else 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        pulseBarView = CosmicShimmerBarView(context, accentColor)
        statsPill.addView(stageRow)
        statsPill.addView(statsView)
        statsPill.addView(pulseBarView, LinearLayout.LayoutParams(dp(if (compact) 170 else 244), dp(4)).apply {
            topMargin = dp(if (compact) 8 else 11)
        })

        centerColumn.addView(statsPill, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(if (compact) 10 else 18)
        })

        addView(centerColumn, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        // Gentle entrance animation
        alpha = 0f
        centerColumn.scaleX = 0.95f
        centerColumn.scaleY = 0.95f
        animate().alpha(1f).setDuration(220L).setInterpolator(DecelerateInterpolator()).start()
        centerColumn.animate().scaleX(1f).scaleY(1f).setDuration(260L).setInterpolator(DecelerateInterpolator()).start()
    }

    fun updateStatus(stage: String, detail: String, percent: Int) {
        currentPercent = percent.coerceIn(0, 100)
        stageView.text = stage
        statsView.text = detail
        statsView.visibility = if (detail.isBlank()) View.GONE else View.VISIBLE
        percentView.text = if (currentPercent > 0) "$currentPercent%" else ""
        apertureView.progress = currentPercent
        pulseBarView.progress = currentPercent
    }

    fun reset(stage: String = "Opening stream…") {
        animate().cancel()
        centerColumn.animate().cancel()
        updateStatus(stage, "", 0)
        visibility = View.VISIBLE
        alpha = 1f
        centerColumn.scaleX = 1f
        centerColumn.scaleY = 1f
        startAnim()
    }

    fun hideSmoothly() {
        if (visibility != View.VISIBLE) return
        stopAnim()
        animate().cancel()
        centerColumn.animate().cancel()
        centerColumn.animate().scaleX(1.04f).scaleY(1.04f).setDuration(260L).setInterpolator(DecelerateInterpolator()).start()
        animate().alpha(0f).setDuration(260L).setInterpolator(DecelerateInterpolator()).withEndAction {
            visibility = View.GONE
            alpha = 1f
            centerColumn.scaleX = 1f
            centerColumn.scaleY = 1f
        }.start()
    }

    private fun startAnim() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                skipFrame = calm && !skipFrame
                if (skipFrame) return@addUpdateListener
                phase = anim.animatedValue as Float
                val breath = (0.5f + 0.5f * sin(phase * 2.0 * PI)).toFloat()
                titleView.alpha = 0.74f + 0.26f * breath
                val s = 0.99f + 0.02f * breath
                titleView.scaleX = s
                titleView.scaleY = s
                dotView.alpha = 0.50f + 0.50f * breath
                backdropRef?.takeUnless { calm }?.let { bg ->
                    val zs = 1.0f + 0.035f * breath
                    bg.scaleX = zs
                    bg.scaleY = zs
                }
                starfieldView.phase = phase
                starfieldView.invalidate()
                apertureView.phase = phase
                apertureView.invalidate()
                pulseBarView.phase = phase
                pulseBarView.invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == View.VISIBLE) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        if (visibility == View.VISIBLE) startAnim() else stopAnim()
    }

    /** Deep cinema vignette + ambient breathing nebula glow + slow drifting starlight particles. */
    private class CosmicStarfieldView(context: Context, private val accent: Int, seed: Int) : View(context) {
        private val d = context.resources.displayMetrics.density
        var phase = 0f

        private val count = 24
        private val sx = FloatArray(count)
        private val sy = FloatArray(count)
        private val sr = FloatArray(count)
        private val sp = FloatArray(count)
        private val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        init {
            val rnd = Random(seed * 31L + 7919L)
            for (i in 0 until count) {
                sx[i] = rnd.nextFloat()
                sy[i] = rnd.nextFloat()
                sr[i] = (0.9f + rnd.nextFloat() * 1.6f) * d
                sp[i] = rnd.nextFloat() * (2f * PI.toFloat())
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            val r = maxOf(w, h) * 0.72f
            vigPaint.shader = RadialGradient(
                w / 2f, h / 2f, r,
                intArrayOf(Color.argb(95, 8, 10, 18), Color.argb(215, 8, 10, 18), Color.argb(248, 5, 6, 11)),
                floatArrayOf(0f, 0.54f, 1f),
                Shader.TileMode.CLAMP
            )
            val ar = minOf(w, h) * 0.42f
            auraPaint.shader = RadialGradient(
                w / 2f, h * 0.44f, ar.coerceAtLeast(1f),
                intArrayOf(Color.argb(58, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            canvas.drawRect(0f, 0f, w, h, vigPaint)
            val breath = (0.5f + 0.5f * sin(phase * 2.0 * PI)).toFloat()
            auraPaint.alpha = (165 + 90 * breath).toInt()
            canvas.drawRect(0f, 0f, w, h, auraPaint)

            for (i in 0 until count) {
                val x = ((sx[i] + phase * 0.04f) % 1f) * w
                val y = ((sy[i] - phase * 0.08f) % 1f + 1f) % 1f * h
                val tw = (0.35f + 0.65f * (0.5f + 0.5f * sin(phase * 2.0 * PI + sp[i]))).toFloat()
                starPaint.color = Color.argb((tw * 120f).toInt().coerceIn(0, 255), 255, 252, 240)
                canvas.drawCircle(x, y, sr[i], starPaint)
            }
        }
    }

    /** Counter-rotating dual-orbit glowing comet aperture with starhead dot and pulsing play mark. */
    private class CosmicApertureView(context: Context, private val accent: Int, private val compact: Boolean) : View(context) {
        private val d = context.resources.displayMetrics.density
        var phase = 0f
        var progress = 0

        private val outerHairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * d
            color = Color.argb(38, 255, 255, 255)
        }
        private val outerDashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (if (compact) 1.5f else 1.9f) * d
            color = Color.argb(125, Color.red(accent), Color.green(accent), Color.blue(accent))
            pathEffect = DashPathEffect(floatArrayOf(9f * d, 16f * d), 0f)
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (if (compact) 2.6f else 3.4f) * d
            color = Color.argb(40, 255, 255, 255)
        }
        private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (if (compact) 3.2f else 4.0f) * d
            color = accent
        }
        private val cometPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val headGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val headGlowRadius = (if (compact) 7f else 10f) * d
        private val headGlowShader = RadialGradient(
            0f, 0f, headGlowRadius,
            intArrayOf(Color.WHITE, Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        private val headGlowMatrix = android.graphics.Matrix()
        private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val innerRect = RectF()
        private val playPath = Path()

        init {
            headGlowPaint.shader = headGlowShader
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val outerR = minOf(width, height) * 0.45f
            val innerR = minOf(width, height) * 0.34f
            innerRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)

            // Outer hairline + slow counter-rotating dashed orbit
            canvas.drawCircle(cx, cy, outerR, outerHairPaint)
            canvas.save()
            canvas.rotate(-phase * 180f, cx, cy)
            canvas.drawCircle(cx, cy, outerR, outerDashPaint)
            canvas.restore()

            // Inner orbit track
            canvas.drawCircle(cx, cy, innerR, trackPaint)

            // Live circular buffer progress
            if (progress > 0) {
                canvas.drawArc(innerRect, -90f, 360f * (progress / 100f), false, progressPaint)
            }

            // Luminous comet tail (14 tapered segments) + bright leading starhead
            val headDeg = (phase * 720f) % 360f
            val baseW = (if (compact) 3.2f else 4.2f) * d
            for (seg in 0 until 14) {
                val t = seg / 14f
                val a = ((1f - t) * (1f - t) * 235f).toInt().coerceIn(0, 255)
                cometPaint.color = if (seg < 3) Color.argb(a, 255, 255, 255)
                else Color.argb(a, Color.red(accent), Color.green(accent), Color.blue(accent))
                cometPaint.strokeWidth = baseW * (1f - t * 0.55f)
                canvas.drawArc(innerRect, headDeg - seg * 8f - 8f, 9f, false, cometPaint)
            }
            val headRad = Math.toRadians(headDeg.toDouble())
            val hx = (cx + innerR * cos(headRad)).toFloat()
            val hy = (cy + innerR * sin(headRad)).toFloat()
            headGlowMatrix.setTranslate(hx, hy)
            headGlowShader.setLocalMatrix(headGlowMatrix)
            canvas.drawCircle(hx, hy, headGlowRadius, headGlowPaint)

            // Pulsing cinema play aperture mark when no percentage is displayed
            if (progress <= 0) {
                val breath = (0.5f + 0.5f * sin(phase * 2.0 * PI)).toFloat()
                val ps = innerR * (0.48f + 0.06f * breath)
                playPaint.color = Color.argb((185 + 70 * breath).toInt(), 255, 255, 255)
                playPath.reset()
                playPath.moveTo(cx - ps * 0.36f, cy - ps * 0.52f)
                playPath.lineTo(cx + ps * 0.56f, cy)
                playPath.lineTo(cx - ps * 0.36f, cy + ps * 0.52f)
                playPath.close()
                canvas.drawPath(playPath, playPaint)
            }
        }
    }

    /** Sleek glowing progress + luminous light-sweep shimmer bar. */
    private class CosmicShimmerBarView(context: Context, private val accent: Int) : View(context) {
        var phase = 0f
        var progress = 0

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(48, 255, 255, 255) }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shimmerMatrix = android.graphics.Matrix()
        private var shimmerShader: LinearGradient? = null
        private var shimmerBandW = 0f
        private val rect = RectF()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0) {
                shimmerBandW = w * 0.38f
                shimmerShader = LinearGradient(
                    0f, 0f, shimmerBandW, 0f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(205, 255, 255, 255), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                shimmerPaint.shader = shimmerShader
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val r = h / 2f
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, bgPaint)

            if (progress > 0) {
                val pw = (w * (progress / 100f)).coerceAtLeast(h)
                rect.set(0f, 0f, pw, h)
                canvas.drawRoundRect(rect, r, r, fillPaint)
            }

            val shader = shimmerShader ?: return
            val x = -shimmerBandW + (w + shimmerBandW * 2f) * ((phase * 1.5f) % 1f)
            shimmerMatrix.setTranslate(x, 0f)
            shader.setLocalMatrix(shimmerMatrix)
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, shimmerPaint)
        }
    }
}

/** Compact dual-orbit cosmic spinner for mid-playback re-buffering over the video frame. */
internal class CosmicMiniSpinner(context: Context, private val accent: Int) : View(context) {
    private val d = context.resources.displayMetrics.density
    private var phase = 0f
    private var anim: ValueAnimator? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * d
        color = Color.argb(46, 255, 255, 255)
    }
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.6f * d
        color = Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent))
    }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.0f * d
        color = accent
    }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val outerRect = RectF()
    private val innerRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outerR = minOf(width, height) / 2f - 4f * d
        val innerR = outerR * 0.72f
        outerRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        innerRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)

        val deg = phase * 360f
        canvas.drawCircle(cx, cy, innerR, trackPaint)
        canvas.drawArc(outerRect, -deg * 0.65f, 100f, false, outerPaint)
        canvas.drawArc(innerRect, deg, 130f, false, innerPaint)
        val headRad = Math.toRadians((deg + 130f).toDouble())
        canvas.drawCircle((cx + innerR * cos(headRad)).toFloat(), (cy + innerR * sin(headRad)).toFloat(), 2.5f * d, headPaint)
    }

    private fun startAnim() {
        if (anim?.isRunning == true) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        anim?.cancel()
        anim = null
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        if (visibility == View.VISIBLE) startAnim() else stopAnim()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == View.VISIBLE) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }
}
