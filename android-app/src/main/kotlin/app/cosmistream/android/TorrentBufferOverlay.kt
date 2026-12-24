package app.cosmistream.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.sin

/**
 * Stremio-style full-stage torrent buffering overlay:
 * dimmed backdrop with cinema radial vignette, concentric pulsing sonar rings + glowing
 * orbital progress arc, smoothly breathing title, and live peers / seeds / speed / buffer stats.
 */
internal class TorrentBufferOverlay(
    context: Context,
    title: String,
    subtitle: String,
    private val accentColor: Int,
    backdropArt: ArtView? = null
) : FrameLayout(context) {

    private val d = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * d).toInt()
    private fun dpf(v: Float): Float = v * d

    private val pulseRingView: StremioPulseRingView
    private val titleView: TextView
    private val subtitleView: TextView
    private val stageView: TextView
    private val statsView: TextView
    private val percentView: TextView
    private val pulseBarView: ShimmerBarView

    private var animator: ValueAnimator? = null
    private var phase = 0f // 0..1 continuous cycle (~2.4s)
    private var currentPercent = 0

    init {
        setBackgroundColor(Color.parseColor("#090B12"))

        if (backdropArt != null) {
            backdropArt.alpha = 0.34f
            addView(backdropArt, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        // Deep cinema radial vignette over the backdrop so the pulsing center pops cleanly
        addView(object : View(context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                if (w > 0 && h > 0) {
                    val r = maxOf(w, h) * 0.72f
                    paint.shader = RadialGradient(
                        w / 2f, h / 2f, r,
                        intArrayOf(Color.argb(110, 9, 11, 18), Color.argb(215, 9, 11, 18), Color.argb(248, 6, 7, 12)),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
            }
            override fun onDraw(canvas: Canvas) {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val center = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(24), dp(28), dp(24))
        }

        // Orbital pulsing ring + centered percentage
        val ringBox = FrameLayout(context)
        pulseRingView = StremioPulseRingView(context, accentColor)
        ringBox.addView(pulseRingView, LayoutParams(dp(124), dp(124), Gravity.CENTER))
        percentView = TextView(context).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        ringBox.addView(percentView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        center.addView(ringBox, LinearLayout.LayoutParams(dp(132), dp(132)))

        // Breathing Stremio-style title
        titleView = TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 26f
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(dpf(14f), 0f, dpf(3f), Color.argb(180, 0, 0, 0))
            setPadding(0, dp(14), 0, 0)
        }
        center.addView(titleView, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        subtitleView = TextView(context).apply {
            text = subtitle
            setTextColor(Color.argb(190, 255, 255, 255))
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = if (subtitle.isBlank()) View.GONE else View.VISIBLE
            setPadding(0, dp(4), 0, 0)
        }
        center.addView(subtitleView, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        // Translucent stats capsule
        val statsPill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Color.argb(165, 16, 19, 28))
                cornerRadius = dpf(18f)
                setStroke(dp(1), Color.argb(42, 255, 255, 255))
            }
            setPadding(dp(22), dp(14), dp(22), dp(14))
        }

        stageView = TextView(context).apply {
            text = "Connecting…"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        statsView = TextView(context).apply {
            text = ""
            setTextColor(Color.argb(195, 255, 255, 255))
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        pulseBarView = ShimmerBarView(context, accentColor)
        statsPill.addView(stageView)
        statsPill.addView(statsView)
        statsPill.addView(pulseBarView, LinearLayout.LayoutParams(dp(240), dp(4)).apply { topMargin = dp(12) })

        center.addView(statsPill, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(20)
        })

        addView(center, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    fun updateStatus(stage: String, detail: String, percent: Int) {
        currentPercent = percent.coerceIn(0, 100)
        stageView.text = stage
        statsView.text = detail
        statsView.visibility = if (detail.isBlank()) View.GONE else View.VISIBLE
        percentView.text = if (currentPercent > 0) "$currentPercent%" else ""
        pulseRingView.progress = currentPercent
        pulseBarView.progress = currentPercent
    }

    fun reset(stage: String = "Connecting…") {
        updateStatus(stage, "", 0)
        visibility = View.VISIBLE
        alpha = 1f
        startAnim()
    }

    fun hideSmoothly() {
        if (visibility != View.VISIBLE) return
        stopAnim()
        animate().cancel()
        animate().alpha(0f).setDuration(240L).withEndAction {
            visibility = View.GONE
            alpha = 1f
        }.start()
    }

    private fun startAnim() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                phase = anim.animatedValue as Float
                val breath = (0.5f + 0.5f * sin(phase * 2.0 * PI)).toFloat()
                // Stremio's signature smooth breathing logo/title pulse
                titleView.alpha = 0.62f + 0.38f * breath
                val s = 0.985f + 0.03f * breath
                titleView.scaleX = s
                titleView.scaleY = s
                pulseRingView.phase = phase
                pulseRingView.invalidate()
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

    /** Concentric sonar pulse ripples + glowing orbital spinner + live circular buffer arc. */
    private class StremioPulseRingView(context: Context, private val accent: Int) : View(context) {
        private val d = context.resources.displayMetrics.density
        var phase = 0f
        var progress = 0

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * d
            color = Color.argb(46, 255, 255, 255)
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * d
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 4.5f * d
        }
        private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 4.5f * d
            color = accent
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val arcRect = RectF()
        private var sweepShader: SweepGradient? = null

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val cx = w / 2f
            val cy = h / 2f
            val baseR = minOf(w, h) * 0.34f
            arcRect.set(cx - baseR, cy - baseR, cx + baseR, cy + baseR)
            sweepShader = SweepGradient(
                cx, cy,
                intArrayOf(Color.TRANSPARENT, Color.argb(140, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 0.85f, 1f)
            )
            glowPaint.shader = RadialGradient(
                cx, cy, baseR * 1.15f,
                intArrayOf(Color.argb(72, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val baseR = minOf(width, height) * 0.34f
            val maxR = minOf(width, height) * 0.49f

            // Soft pulsing center aura
            val breath = (0.5f + 0.5f * sin(phase * 2.0 * PI)).toFloat()
            glowPaint.alpha = (140 + 115 * breath).toInt()
            canvas.drawCircle(cx, cy, baseR * (0.95f + 0.12f * breath), glowPaint)

            // Two staggered expanding sonar pulse rings
            for (i in 0..1) {
                val p = (phase + i * 0.5f) % 1f
                val r = baseR + (maxR - baseR) * p
                val alpha = ((1f - p) * (1f - p) * 145f).toInt().coerceIn(0, 255)
                ripplePaint.color = Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent))
                canvas.drawCircle(cx, cy, r, ripplePaint)
            }

            // Base track circle
            canvas.drawCircle(cx, cy, baseR, trackPaint)

            // Progress arc (when buffering > 0%)
            if (progress > 0) {
                val sweep = 360f * (progress / 100f)
                canvas.drawArc(arcRect, -90f, sweep, false, progressPaint)
            }

            // Continuous glowing orbital sweep
            canvas.save()
            canvas.rotate(phase * 360f * 2f, cx, cy)
            arcPaint.shader = sweepShader
            canvas.drawArc(arcRect, 0f, 130f, false, arcPaint)
            canvas.restore()
        }
    }

    /** Sleek glowing progress + shimmer bar. */
    private class ShimmerBarView(context: Context, private val accent: Int) : View(context) {
        var phase = 0f
        var progress = 0

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(54, 255, 255, 255) }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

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

            // Sliding bright Stremio-like sheen wave
            val bandW = w * 0.38f
            val x = -bandW + (w + bandW * 2f) * ((phase * 1.5f) % 1f)
            shimmerPaint.shader = LinearGradient(
                x, 0f, x + bandW, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb(190, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, shimmerPaint)
        }
    }
}
