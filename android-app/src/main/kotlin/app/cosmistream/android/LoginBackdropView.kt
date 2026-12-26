package app.cosmistream.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewOutlineProvider
import app.cosmistream.android.ArtView.Companion.blend
import app.cosmistream.android.ArtView.Companion.withAlpha
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Resolution-independent, theme-aware minimalist geometric line-art backgrounds for the
 * CosmiStream profile / login screen across Astro & Cinema, Sci-Fi, and Comic categories.
 * Renders full-screen or inside rounded 16:9 preview tiles in Settings -> Themes.
 */
class LoginBackdropView(context: Context) : View(context) {

    data class Option(val id: String, val label: String, val category: String)

    private var styleId: String = DEFAULT_ID
    private var bg: Int = Color.parseColor("#05060B")
    private var acc: Int = Color.parseColor("#F0B44C")
    private var sec: Int = Color.parseColor("#7C9CFF")
    private var txt: Int = Color.parseColor("#F4F6FB")
    private var light: Boolean = false
    private var cornerRadiusPx: Float = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()

    fun configure(
        id: String,
        bgColor: Int,
        accentColor: Int,
        secondaryColor: Int,
        textColor: Int,
        isLightTheme: Boolean,
    ): LoginBackdropView {
        styleId = resolveId(id)
        bg = bgColor
        acc = accentColor
        sec = secondaryColor
        txt = textColor
        light = isLightTheme
        invalidate()
        return this
    }

    fun setCornerRadius(px: Float): LoginBackdropView {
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

    private fun la(base: Float): Int =
        (base * (if (light) 1.35f else 1.22f) * 255f).toInt().coerceIn(0, 235)

    private fun fillStyle(color: Int, alpha: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(color, alpha)
    }

    private fun strokeStyle(color: Int, alpha: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.color = withAlpha(color, alpha)
    }

    private fun drawRadialGlow(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Int, w: Float, h: Float) {
        if (r <= 1f) return
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(withAlpha(color, alpha), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    private fun drawDiamondStar(c: Canvas, cx: Float, cy: Float, sz: Float, color: Int, alpha: Int) {
        val inner = sz * 0.18f
        path.reset()
        path.moveTo(cx, cy - sz)
        path.cubicTo(cx + inner * 0.35f, cy - inner, cx + inner, cy - inner * 0.35f, cx + sz, cy)
        path.cubicTo(cx + inner, cy + inner * 0.35f, cx + inner * 0.35f, cy + inner, cx, cy + sz)
        path.cubicTo(cx - inner * 0.35f, cy + inner, cx - inner, cy + inner * 0.35f, cx - sz, cy)
        path.cubicTo(cx - inner, cy - inner * 0.35f, cx - inner * 0.35f, cy - inner, cx, cy - sz)
        path.close()
        fillStyle(color, alpha)
        c.drawPath(path, paint)
    }

    private fun drawBrackets(c: Canvas, w: Float, h: Float, lw: Float) {
        val portrait = h > w * 1.15f
        val u = min(w, h)
        val bpx = w * if (portrait) 0.07f else 0.055f
        val bpy = h * if (portrait) 0.06f else 0.072f
        val bLen = u * 0.030f
        strokeStyle(acc, la(0.24f), lw * 1.15f)
        val corners = arrayOf(
            floatArrayOf(bpx, bpy, 1f, 1f), floatArrayOf(w - bpx, bpy, -1f, 1f),
            floatArrayOf(bpx, h - bpy, 1f, -1f), floatArrayOf(w - bpx, h - bpy, -1f, -1f)
        )
        for (co in corners) {
            c.drawLine(co[0], co[1] + co[3] * bLen, co[0], co[1], paint)
            c.drawLine(co[0], co[1], co[0] + co[2] * bLen, co[1], paint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        when (styleId) {
            "black_hole" -> drawBlackHole(canvas, w, h)
            "milky_way" -> drawMilkyWay(canvas, w, h)
            "ringed_planet" -> drawRingedPlanet(canvas, w, h)
            "classic" -> drawClassicAndroid(canvas, w, h)
            "stars" -> drawStarfield(canvas, w, h)
            "solid" -> canvas.drawColor(bg)
            "warp_speed" -> drawWarpSpeed(canvas, w, h)
            "hyperspace" -> drawHyperspace(canvas, w, h)
            "monolith" -> drawMonolith(canvas, w, h)
            "deep_radar" -> drawDeepRadar(canvas, w, h)
            "desert_planet" -> drawDesertPlanet(canvas, w, h)
            "cyber_noir" -> drawCyberNoir(canvas, w, h)
            "digital_rain" -> drawDigitalRain(canvas, w, h)
            "comic_halftone" -> drawComicHalftone(canvas, w, h)
            "night_signal" -> drawNightSignal(canvas, w, h)
            "cosmic_web" -> drawCosmicWeb(canvas, w, h)
            "multiverse_portal" -> drawMultiverse(canvas, w, h)
            else -> drawAstrolabe(canvas, w, h)
        }
    }

    // ---- Astro & Cinema -------------------------------------------------------------------------------

    private fun drawAstrolabe(c: Canvas, w: Float, h: Float) {
        val portrait = h > w * 1.15f
        val u = min(w, h); val scale = max(0.45f, u / 1080f); val lw1 = max(0.9f, 1.25f * scale)
        val cx = w * 0.5f; val cy = h * 0.5f

        c.drawColor(bg)
        drawRadialGlow(c, cx, cy, max(w, h) * 0.62f, sec, if (light) 12 else 16, w, h)

        val rInner = u * if (portrait) 0.50f else 0.43f
        val rMid = u * if (portrait) 0.67f else 0.56f
        val rOuter = u * if (portrait) 0.88f else 0.76f

        strokeStyle(txt, la(0.11f), lw1)
        paint.pathEffect = DashPathEffect(floatArrayOf(4f * scale, 9f * scale), 0f)
        c.drawCircle(cx, cy, rInner, paint)
        paint.pathEffect = null

        strokeStyle(sec, la(0.20f), lw1); c.drawCircle(cx, cy, rMid, paint)
        strokeStyle(acc, la(0.16f), lw1); c.drawCircle(cx, cy, rOuter, paint)

        for (base in intArrayOf(195, 15)) {
            var deg = base
            while (deg < base + 60) {
                val rad = Math.toRadians(deg.toDouble())
                val major = deg % 15 == 0
                val tLen = (if (major) 10f else 5f) * scale
                strokeStyle(if (major) acc else txt, la(if (major) 0.36f else 0.15f), lw1)
                c.drawLine(
                    (cx + cos(rad) * rMid).toFloat(), (cy + sin(rad) * rMid).toFloat(),
                    (cx + cos(rad) * (rMid + tLen)).toFloat(), (cy + sin(rad) * (rMid + tLen)).toFloat(), paint
                )
                deg += 3
            }
        }

        c.save(); c.translate(cx, cy); c.rotate(-16f)
        val erx = max(w, h) * if (portrait) 0.72f else 0.56f
        val ery = u * if (portrait) 0.24f else 0.31f
        strokeStyle(acc, la(0.30f), lw1 * 1.2f); rect.set(-erx, -ery, erx, ery); c.drawOval(rect, paint)
        strokeStyle(acc, la(0.15f), lw1 * 0.85f); rect.set(-erx * 0.955f, -ery * 0.955f, erx * 0.955f, ery * 0.955f); c.drawOval(rect, paint)
        val tw = 5.5f * scale; val th = 2.6f * scale
        fillStyle(acc, la(0.28f))
        var deg = 0
        while (deg < 360) {
            if (!((deg in 66..114) || (deg in 246..294))) {
                val rad = Math.toRadians(deg.toDouble())
                val mx = (erx * 0.9775 * cos(rad)).toFloat(); val my = (ery * 0.9775 * sin(rad)).toFloat()
                val ang = Math.toDegrees(atan2(ery * 0.9775 * cos(rad), -erx * 0.9775 * sin(rad))).toFloat()
                c.save(); c.translate(mx, my); c.rotate(ang)
                c.drawRect(-tw * 0.5f, -th * 0.5f, tw * 0.5f, th * 0.5f, paint)
                c.restore()
            }
            deg += 5
        }
        c.restore()

        if (!portrait && w >= 220f) {
            val margin = max(4f, w * 0.022f); val railW = max(4f, w * 0.014f)
            val yTop = h * 0.14f; val yBot = h * 0.86f
            for (sx in floatArrayOf(margin, w - margin - railW)) {
                strokeStyle(txt, la(0.12f), lw1 * 0.85f)
                paint.shader = LinearGradient(
                    0f, yTop, 0f, yBot,
                    intArrayOf(Color.TRANSPARENT, withAlpha(txt, la(0.12f)), withAlpha(txt, la(0.12f)), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.22f, 0.78f, 1f), Shader.TileMode.CLAMP
                )
                c.drawLine(sx, yTop, sx, yBot, paint); c.drawLine(sx + railW, yTop, sx + railW, yBot, paint)
                paint.shader = null
                val step = max(6f, h * 0.032f); val sw = railW * 0.44f; val sh = step * 0.36f
                var y = h * 0.18f
                while (y < h * 0.82f) {
                    val ny = (y - h * 0.5f) / (h * 0.34f); val fade = (1f - ny * ny).coerceAtLeast(0f)
                    strokeStyle(acc, la(0.20f * fade), lw1 * 0.85f)
                    val rx = sx + (railW - sw) * 0.5f
                    c.drawRect(rx, y - sh * 0.5f, rx + sw, y + sh * 0.5f, paint)
                    y += step
                }
            }
        }

        drawBrackets(c, w, h, lw1)

        val px = w * if (portrait) 0.21f else 0.175f; val py = h * if (portrait) 0.145f else 0.245f
        val pr = u * if (portrait) 0.072f else 0.044f
        c.save(); c.translate(px, py); c.rotate(-22f)
        strokeStyle(acc, la(0.36f), lw1 * 1.25f); rect.set(-pr * 2.25f, -pr * 0.62f, pr * 2.25f, pr * 0.62f)
        c.drawArc(rect, 180f, 180f, false, paint); c.restore()
        fillStyle(bg, 255); c.drawCircle(px, py, pr, paint)
        c.save(); path.reset(); path.addCircle(px, py, pr, Path.Direction.CW); c.clipPath(path)
        fillStyle(sec, la(0.11f)); c.drawCircle(px - pr * 0.34f, py - pr * 0.16f, pr * 1.02f, paint)
        strokeStyle(sec, la(0.18f), lw1 * 0.85f)
        for (dy in floatArrayOf(-0.34f, 0.28f)) {
            path.reset(); path.moveTo(px - pr, py + pr * dy)
            path.cubicTo(px - pr * 0.3f, py + pr * (dy + 0.14f), px + pr * 0.3f, py + pr * (dy + 0.14f), px + pr, py + pr * dy)
            c.drawPath(path, paint)
        }
        c.restore()
        strokeStyle(acc, la(0.46f), lw1 * 1.3f); c.drawCircle(px, py, pr, paint)
        c.save(); c.translate(px, py); c.rotate(-22f)
        strokeStyle(acc, la(0.58f), lw1 * 1.35f); rect.set(-pr * 2.25f, -pr * 0.62f, pr * 2.25f, pr * 0.62f)
        c.drawArc(rect, 0f, 180f, false, paint)
        strokeStyle(acc, la(0.30f), lw1 * 0.85f); rect.set(-pr * 1.92f, -pr * 0.53f, pr * 1.92f, pr * 0.53f)
        c.drawArc(rect, 0f, 180f, false, paint); c.restore()

        val mx = w * if (portrait) 0.80f else 0.825f; val my = h * if (portrait) 0.155f else 0.245f
        val mr = u * if (portrait) 0.048f else 0.030f
        strokeStyle(sec, la(0.20f), lw1 * 0.9f); c.drawCircle(mx, my, mr * 1.65f, paint)
        val satA = Math.toRadians(-38.0)
        fillStyle(acc, la(0.62f)); c.drawCircle((mx + cos(satA) * mr * 1.65f).toFloat(), (my + sin(satA) * mr * 1.65f).toFloat(), max(1.5f, 2.5f * scale), paint)
        c.save(); path.reset(); path.addCircle(mx, my, mr, Path.Direction.CW); c.clipPath(path)
        fillStyle(acc, la(0.44f)); c.drawCircle(mx, my, mr, paint)
        fillStyle(bg, 255); c.drawCircle(mx - mr * 0.44f, my - mr * 0.18f, mr * 0.92f, paint); c.restore()
        strokeStyle(acc, la(0.66f), lw1 * 1.35f); rect.set(mx - mr, my - mr, mx + mr, my + mr); c.drawArc(rect, -65f, 170f, false, paint)

        val rx = w * if (portrait) 0.79f else 0.820f; val ry = h * if (portrait) 0.855f else 0.765f
        val rr = u * if (portrait) 0.095f else 0.062f
        strokeStyle(acc, la(0.36f), lw1 * 1.25f); c.drawCircle(rx, ry, rr, paint)
        strokeStyle(sec, la(0.24f), lw1 * 0.85f); c.drawCircle(rx, ry, rr * 0.88f, paint)
        strokeStyle(acc, la(0.44f), lw1 * 1.05f); c.drawCircle(rx, ry, rr * 0.19f, paint)
        fillStyle(acc, la(0.56f)); c.drawCircle(rx, ry, rr * 0.07f, paint)
        strokeStyle(acc, la(0.30f), lw1)
        for (k in 0 until 5) {
            val a = Math.toRadians(k * 72.0 - 18.0)
            c.drawCircle((rx + cos(a) * rr * 0.53).toFloat(), (ry + sin(a) * rr * 0.53).toFloat(), rr * 0.21f, paint)
        }

        val cPts = if (portrait) arrayOf(
            floatArrayOf(w * 0.15f, h * 0.82f), floatArrayOf(w * 0.25f, h * 0.855f),
            floatArrayOf(w * 0.17f, h * 0.895f), floatArrayOf(w * 0.30f, h * 0.91f)
        ) else arrayOf(
            floatArrayOf(w * 0.135f, h * 0.72f), floatArrayOf(w * 0.195f, h * 0.765f),
            floatArrayOf(w * 0.145f, h * 0.825f), floatArrayOf(w * 0.235f, h * 0.845f)
        )
        strokeStyle(sec, la(0.26f), lw1 * 0.95f)
        for (i in 0 until cPts.size - 1) c.drawLine(cPts[i][0], cPts[i][1], cPts[i + 1][0], cPts[i + 1][1], paint)
        strokeStyle(sec, la(0.15f), lw1 * 0.95f); c.drawLine(cPts[0][0], cPts[0][1], cPts[2][0], cPts[2][1], paint)
        for (i in cPts.indices) { fillStyle(if (i == 1) acc else sec, la(0.64f)); c.drawCircle(cPts[i][0], cPts[i][1], (if (i == 1) 2.6f else 2.0f) * scale, paint) }

        val dStars = arrayOf(
            floatArrayOf(0.285f, 0.155f, 11f, 1f, 0.68f), floatArrayOf(0.715f, 0.145f, 9f, 0f, 0.62f),
            floatArrayOf(0.115f, 0.435f, 8f, 0f, 0.52f), floatArrayOf(0.885f, 0.445f, 10f, 1f, 0.58f),
            floatArrayOf(0.275f, 0.845f, 9f, 1f, 0.56f), floatArrayOf(0.710f, 0.855f, 8f, 0f, 0.52f),
            floatArrayOf(0.495f, 0.105f, 7f, 1f, 0.52f)
        )
        for (s in dStars) drawDiamondStar(c, w * s[0], h * s[1], s[2] * scale, if (s[3] > 0.5f) acc else sec, la(s[4]))
        val rnd = Random(2026)
        for (i in 0 until 95) {
            val sx = rnd.nextFloat() * w; val sy = rnd.nextFloat() * h
            val rPick = rnd.nextFloat(); val aPick = rnd.nextFloat(); val cPick = rnd.nextFloat()
            if (abs(sx - cx) < w * 0.24f && abs(sy - cy) < h * 0.20f) continue
            fillStyle(if (cPick < 0.32f) acc else if (cPick < 0.72f) sec else txt, la(0.15f + aPick * 0.36f))
            c.drawCircle(sx, sy, (0.7f + rPick * 1.1f) * scale, paint)
        }
    }

    private fun drawBlackHole(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val scale = max(0.45f, u / 1080f); val lw1 = max(0.9f, 1.25f * scale)
        val cx = w * 0.5f; val cy = h * 0.5f
        c.drawColor(bg)
        drawRadialGlow(c, cx, cy, u * 0.65f, acc, if (light) 12 else 18, w, h)

        val bhR = u * 0.23f
        c.save(); c.translate(cx, cy); c.rotate(-12f)
        for (i in 0 until 5) {
            val rr = bhR * (1.14f + i * 0.12f); val al = 0.36f - i * 0.055f
            strokeStyle(if (i < 3) acc else sec, la(al), max(0.8f, (1.45f - i * 0.16f) * scale))
            rect.set(-rr, -rr, rr, rr); c.drawArc(rect, -168f, 156f, false, paint)
            val rr2 = rr * 0.94f
            strokeStyle(if (i >= 2) sec else acc, la(al * 0.72f), max(0.8f, (1.45f - i * 0.16f) * scale))
            rect.set(-rr2, -rr2, rr2, rr2); c.drawArc(rect, 16f, 148f, false, paint)
        }
        for (i in 0 until 7) {
            val rx = bhR * (1.95f + i * 0.34f); val ry = bhR * (0.28f + i * 0.055f)
            strokeStyle(if (i % 2 == 0) acc else sec, la(0.38f - i * 0.042f), max(0.8f, (1.4f - i * 0.12f) * scale))
            rect.set(-rx, -ry, rx, ry); c.drawArc(rect, 180f, 180f, false, paint)
        }
        val er = bhR * 1.02f
        fillStyle(bg, 255); c.drawCircle(0f, 0f, er, paint)
        strokeStyle(acc, la(0.64f), 1.65f * scale); c.drawCircle(0f, 0f, er, paint)
        strokeStyle(txt, la(0.24f), 0.9f * scale); c.drawCircle(0f, 0f, bhR * 1.07f, paint)
        for (i in 0 until 7) {
            val rx = bhR * (1.95f + i * 0.34f); val ry = bhR * (0.28f + i * 0.055f)
            strokeStyle(if (i < 4) acc else sec, la(0.50f - i * 0.052f), max(0.8f, (1.5f - i * 0.12f) * scale))
            rect.set(-rx, -ry, rx, ry); c.drawArc(rect, 0f, 180f, false, paint)
        }
        val orx = bhR * 3.85f; val ory = bhR * 0.58f; val tw = 5.6f * scale; val th = 2.4f * scale
        fillStyle(acc, la(0.32f))
        var deg = 10
        while (deg < 170) {
            val rad = Math.toRadians(deg.toDouble())
            val mx = (orx * cos(rad)).toFloat(); val my = (ory * sin(rad)).toFloat()
            val ang = Math.toDegrees(atan2(ory * cos(rad), -orx * sin(rad))).toFloat()
            c.save(); c.translate(mx, my); c.rotate(ang); c.drawRect(-tw * 0.5f, -th * 0.5f, tw * 0.5f, th * 0.5f, paint); c.restore()
            deg += 8
        }
        c.restore()

        drawBrackets(c, w, h, lw1)
        for (s in arrayOf(floatArrayOf(0.14f, 0.22f, 10f, 1f), floatArrayOf(0.85f, 0.20f, 9f, 0f), floatArrayOf(0.16f, 0.80f, 8f, 0f), floatArrayOf(0.84f, 0.79f, 10f, 1f))) {
            drawDiamondStar(c, w * s[0], h * s[1], s[2] * scale, if (s[3] > 0.5f) acc else sec, la(0.64f))
        }
        val rnd = Random(101)
        for (i in 0 until 100) {
            val sx = rnd.nextFloat() * w; val sy = rnd.nextFloat() * h
            val rPick = rnd.nextFloat(); val aPick = rnd.nextFloat(); val cPick = rnd.nextFloat()
            if (hypot((sx - cx).toDouble(), (sy - cy).toDouble()) < bhR * 1.15) continue
            fillStyle(if (cPick < 0.35f) acc else if (cPick < 0.72f) sec else txt, la(0.16f + aPick * 0.38f))
            c.drawCircle(sx, sy, (0.65f + rPick * 1.1f) * scale, paint)
        }
    }

    private fun drawMilkyWay(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val scale = max(0.45f, u / 1080f); val lw1 = max(0.9f, 1.25f * scale)
        val cx = w * 0.5f; val cy = h * 0.5f
        c.drawColor(bg)
        for (i in -4..4) {
            val off = i * u * 0.042f; val al = max(0.08f, 0.28f - abs(i) * 0.04f)
            strokeStyle(if (i == 0) acc else sec, la(al), (if (i == 0) 1.3f else 0.95f) * scale)
            path.reset(); path.moveTo(-w * 0.05f, h * 0.88f + off)
            path.cubicTo(w * 0.32f, h * 0.68f + off * 0.85f, w * 0.64f, h * 0.34f + off * 0.85f, w * 1.05f, h * 0.12f + off)
            c.drawPath(path, paint)
        }
        val rnd = Random(777)
        for (i in 0 until 420) {
            val t = rnd.nextFloat(); val gx = t * w
            val gy = h * (0.86f - 0.72f * t) + (rnd.nextGaussian() * u * 0.13).toFloat()
            val rPick = rnd.nextFloat(); val cPick = rnd.nextFloat(); val aPick = rnd.nextFloat()
            if (gy < 0f || gy > h) continue
            val inCenter = abs(gx - cx) < w * 0.24f && abs(gy - cy) < h * 0.20f
            fillStyle(if (cPick < 0.38f) acc else if (cPick < 0.80f) sec else txt, la((0.18f + aPick * 0.54f) * if (inCenter) 0.38f else 1f))
            c.drawCircle(gx, gy, (0.6f + rPick * rPick * 1.8f) * scale, paint)
        }
        for (i in 0 until 90) {
            val sx = rnd.nextFloat() * w; val sy = rnd.nextFloat() * h
            fillStyle(txt, la(0.12f + rnd.nextFloat() * 0.24f))
            c.drawCircle(sx, sy, (0.6f + rnd.nextFloat()) * scale, paint)
        }
        val consts = arrayOf(
            arrayOf(floatArrayOf(0.11f, 0.26f), floatArrayOf(0.18f, 0.20f), floatArrayOf(0.26f, 0.23f), floatArrayOf(0.21f, 0.33f), floatArrayOf(0.14f, 0.37f)),
            arrayOf(floatArrayOf(0.74f, 0.73f), floatArrayOf(0.81f, 0.67f), floatArrayOf(0.89f, 0.72f), floatArrayOf(0.83f, 0.82f), floatArrayOf(0.76f, 0.84f))
        )
        for (pts in consts) {
            strokeStyle(sec, la(0.32f), lw1 * 0.95f)
            for (i in 0 until pts.size - 1) c.drawLine(w * pts[i][0], h * pts[i][1], w * pts[i + 1][0], h * pts[i + 1][1], paint)
            strokeStyle(sec, la(0.16f), lw1 * 0.95f); c.drawLine(w * pts[1][0], h * pts[1][1], w * pts[3][0], h * pts[3][1], paint)
            for (i in pts.indices) {
                if (i == 1) drawDiamondStar(c, w * pts[i][0], h * pts[i][1], 9f * scale, acc, la(0.76f))
                else { fillStyle(if (i == 3) acc else sec, la(0.65f)); c.drawCircle(w * pts[i][0], h * pts[i][1], 2.3f * scale, paint) }
            }
        }
        for (s in arrayOf(floatArrayOf(0.16f, 0.76f, 11f, 1f), floatArrayOf(0.31f, 0.64f, 8f, 0f), floatArrayOf(0.69f, 0.31f, 10f, 1f), floatArrayOf(0.84f, 0.19f, 12f, 1f), floatArrayOf(0.78f, 0.26f, 7f, 0f))) {
            drawDiamondStar(c, w * s[0], h * s[1], s[2] * scale, if (s[3] > 0.5f) acc else sec, la(0.76f))
        }
        drawBrackets(c, w, h, lw1)
    }

    private fun drawRingedPlanet(c: Canvas, w: Float, h: Float) {
        val portrait = h > w * 1.15f
        val u = min(w, h); val scale = max(0.45f, u / 1080f); val lw1 = max(0.9f, 1.25f * scale)
        c.drawColor(bg)
        val px = w * if (portrait) 0.72f else 0.76f; val py = h * if (portrait) 0.78f else 0.68f
        val pr = u * if (portrait) 0.28f else 0.22f
        drawRadialGlow(c, px, py, pr * 2.5f, acc, if (light) 11 else 16, w, h)

        val ringRadii = floatArrayOf(1.42f, 1.56f, 1.72f, 1.88f, 2.12f, 2.28f, 2.42f)
        c.save(); c.translate(px, py); c.rotate(-21f)
        for (i in ringRadii.indices) {
            val rx = pr * ringRadii[i]; val ry = rx * 0.27f; val major = i == 2 || i == 4
            strokeStyle(if (i < 4) acc else sec, la(if (major) 0.36f else 0.22f), (if (major) 1.4f else 0.95f) * scale)
            rect.set(-rx, -ry, rx, ry); c.drawArc(rect, 180f, 180f, false, paint)
        }
        c.restore()

        fillStyle(bg, 255); c.drawCircle(px, py, pr, paint)
        c.save(); path.reset(); path.addCircle(px, py, pr, Path.Direction.CW); c.clipPath(path)
        fillStyle(sec, la(0.10f)); c.drawCircle(px + pr * 0.34f, py + pr * 0.24f, pr * 1.02f, paint)
        for (l in arrayOf(floatArrayOf(-0.52f, 0.14f), floatArrayOf(-0.22f, 0.20f), floatArrayOf(0.06f, 0.14f), floatArrayOf(0.34f, 0.18f))) {
            strokeStyle(sec, la(l[1]), 1.0f * scale); path.reset(); path.moveTo(px - pr, py + pr * l[0])
            path.cubicTo(px - pr * 0.3f, py + pr * (l[0] + 0.14f), px + pr * 0.3f, py + pr * (l[0] + 0.14f), px + pr, py + pr * l[0])
            c.drawPath(path, paint)
        }
        c.restore()
        strokeStyle(acc, la(0.46f), 1.4f * scale); c.drawCircle(px, py, pr, paint)
        strokeStyle(acc, la(0.74f), 2.1f * scale); rect.set(px - pr, py - pr, px + pr, py + pr); c.drawArc(rect, 145f, 140f, false, paint)

        c.save(); c.translate(px, py); c.rotate(-21f)
        for (i in ringRadii.indices) {
            val rx = pr * ringRadii[i]; val ry = rx * 0.27f; val major = i == 2 || i == 4
            strokeStyle(if (i < 4) acc else sec, la(if (major) 0.58f else 0.30f), (if (major) 1.55f else 1.0f) * scale)
            rect.set(-rx, -ry, rx, ry); c.drawArc(rect, 0f, 180f, false, paint)
        }
        val rft = 2.00f; val tw = 6.0f * scale; val th = 2.6f * scale
        fillStyle(acc, la(0.40f))
        var deg = 8
        while (deg < 174) {
            val rad = Math.toRadians(deg.toDouble())
            val mx = (pr * rft * cos(rad)).toFloat(); val my = (pr * rft * 0.27f * sin(rad)).toFloat()
            val ang = Math.toDegrees(atan2(pr * rft * 0.27 * cos(rad), -pr * rft * sin(rad))).toFloat()
            c.save(); c.translate(mx, my); c.rotate(ang); c.drawRect(-tw * 0.5f, -th * 0.5f, tw * 0.5f, th * 0.5f, paint); c.restore()
            deg += 6
        }
        c.restore()

        val mx = w * if (portrait) 0.20f else 0.16f; val my = h * if (portrait) 0.16f else 0.24f; val mr = u * if (portrait) 0.042f else 0.026f
        strokeStyle(sec, la(0.22f), 0.95f * scale); c.drawCircle(mx, my, mr * 1.8f, paint)
        strokeStyle(acc, la(0.48f), 1.3f * scale); c.drawCircle(mx, my, mr, paint)

        drawBrackets(c, w, h, lw1)
        for (s in arrayOf(floatArrayOf(0.27f, 0.17f, 10f, 1f), floatArrayOf(0.12f, 0.56f, 8f, 0f), floatArrayOf(0.85f, 0.18f, 11f, 1f), floatArrayOf(0.64f, 0.16f, 7f, 0f), floatArrayOf(0.22f, 0.80f, 9f, 1f))) {
            drawDiamondStar(c, w * s[0], h * s[1], s[2] * scale, if (s[3] > 0.5f) acc else sec, la(0.68f))
        }
        val rnd = Random(303)
        for (i in 0 until 90) {
            val sx = rnd.nextFloat() * w; val sy = rnd.nextFloat() * h
            val rPick = rnd.nextFloat(); val aPick = rnd.nextFloat(); val cPick = rnd.nextFloat()
            if (hypot((sx - px).toDouble(), (sy - py).toDouble()) < pr * 1.05) continue
            fillStyle(if (cPick < 0.34f) acc else if (cPick < 0.68f) sec else txt, la(0.16f + aPick * 0.36f))
            c.drawCircle(sx, sy, (0.65f + rPick * 1.05f) * scale, paint)
        }
    }

    /** Original pre-update Android profile gate backdrop (ArtView procedural gradient + glows + fade). */
    private fun drawClassicAndroid(c: Canvas, w: Float, h: Float) {
        val top = blend(bg, acc, 0.14f)
        val seed = "cosmistream".hashCode()
        val r = max(w, h)
        paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, w * 0.6f, h, top, bg, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)

        val ax = w * (0.25f + (seed and 0xFF) / 255f * 0.55f)
        val ay = h * (0.18f + ((seed shr 8) and 0x7F) / 127f * 0.25f)
        paint.shader = RadialGradient(
            ax, ay, r * 0.62f,
            intArrayOf(withAlpha(ArtView.lighten(top, 0.42f), 190), withAlpha(ArtView.lighten(top, 0.2f), 70), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, paint)

        val bx = w * (0.85f - ((seed shr 4) and 0xFF) / 255f * 0.55f)
        val by = h * (0.55f + ((seed shr 12) and 0x7F) / 127f * 0.3f)
        paint.shader = RadialGradient(
            bx, by, r * 0.5f,
            intArrayOf(withAlpha(ArtView.lighten(bg, 0.32f), 140), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, paint)

        paint.shader = LinearGradient(
            0f, h * 0.15f, w, h * 0.65f,
            intArrayOf(Color.TRANSPARENT, Color.argb(22, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.3f, 0.5f, 0.7f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, paint)

        paint.shader = LinearGradient(
            0f, h * 0.35f, 0f, h,
            intArrayOf(withAlpha(bg, 0), withAlpha(bg, 200), bg),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, h * 0.35f, w, h, paint)
        paint.shader = null
    }

    private fun drawStarfield(c: Canvas, w: Float, h: Float) {
        c.drawColor(bg)
        val glow = if (light) blend(bg, acc, 0.10f) else blend(bg, sec, 0.12f)
        drawRadialGlow(c, w * 0.5f, h * 0.45f, max(w, h) * 0.6f, glow, 190, w, h)
        drawRadialGlow(c, w * 0.5f, h * 1.1f, max(w, h) * 0.5f, acc, if (light) 30 else 40, w, h)
        val rnd = Random(7); val starCol = if (light) txt else Color.WHITE; val scale = max(0.55f, min(w, h) / 1080f)
        for (i in 0 until 180) {
            fillStyle(starCol, 25 + rnd.nextInt(if (light) 60 else 150))
            c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, (0.6f + rnd.nextFloat() * 1.3f) * scale, paint)
        }
    }

    // ---- Sci-Fi ---------------------------------------------------------------------------------------

    private fun drawWarpSpeed(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val cx = w * 0.5f; val cy = h * 0.5f
        c.drawColor(bg)
        val rnd = Random(1701)
        for (i in 0 until 110) {
            val ang = rnd.nextDouble() * Math.PI * 2
            val r0 = u * (0.28f + rnd.nextFloat() * 0.38f); val len = u * (0.06f + rnd.nextFloat() * 0.24f)
            val cPick = rnd.nextFloat(); val aPick = rnd.nextFloat(); val wPick = rnd.nextFloat()
            val col = if (cPick < 0.35f) acc else if (cPick < 0.72f) sec else txt
            val al = la(0.18f + aPick * 0.34f)
            val x0 = (cx + cos(ang) * r0).toFloat(); val y0 = (cy + sin(ang) * r0).toFloat()
            val x1 = (cx + cos(ang) * (r0 + len)).toFloat(); val y1 = (cy + sin(ang) * (r0 + len)).toFloat()
            strokeStyle(col, al, (0.95f + wPick * 1.1f) * s)
            paint.shader = LinearGradient(x0, y0, x1, y1, intArrayOf(Color.TRANSPARENT, withAlpha(col, al), withAlpha(col, al / 4)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            c.drawLine(x0, y0, x1, y1, paint); paint.shader = null
        }

        val pad = u * 0.055f; val cr = u * 0.065f
        strokeStyle(acc, la(0.40f), 3.0f * s); paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
        path.reset(); path.moveTo(pad, h * 0.30f); path.lineTo(pad, pad + cr); path.quadTo(pad, pad, pad + cr, pad); path.lineTo(w * 0.26f, pad); c.drawPath(path, paint)
        strokeStyle(sec, la(0.42f), 4.5f * s); paint.strokeCap = Paint.Cap.ROUND; c.drawLine(w * 0.28f, pad, w * 0.33f, pad, paint)
        strokeStyle(acc, la(0.32f), 4.5f * s); paint.strokeCap = Paint.Cap.ROUND; c.drawLine(w * 0.35f, pad, w * 0.38f, pad, paint)

        strokeStyle(sec, la(0.38f), 3.0f * s); paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
        path.reset(); path.moveTo(w - pad, h * 0.70f); path.lineTo(w - pad, h - pad - cr); path.quadTo(w - pad, h - pad, w - pad - cr, h - pad); path.lineTo(w * 0.74f, h - pad); c.drawPath(path, paint)
        strokeStyle(acc, la(0.42f), 4.5f * s); paint.strokeCap = Paint.Cap.ROUND; c.drawLine(w * 0.72f, h - pad, w * 0.66f, h - pad, paint)

        val dx = w * 0.14f; val dy = h * 0.80f; val ds = u * 0.065f
        path.reset(); path.moveTo(dx, dy - ds)
        path.cubicTo(dx + ds * 0.35f, dy - ds * 0.1f, dx + ds * 0.55f, dy + ds * 0.45f, dx + ds * 0.62f, dy + ds * 0.85f)
        path.cubicTo(dx + ds * 0.18f, dy + ds * 0.42f, dx - ds * 0.08f, dy + ds * 0.36f, dx - ds * 0.58f, dy + ds * 0.85f)
        path.cubicTo(dx - ds * 0.48f, dy + ds * 0.25f, dx - ds * 0.25f, dy - ds * 0.35f, dx, dy - ds)
        strokeStyle(acc, la(0.42f), 1.5f * s); c.drawPath(path, paint)
        drawDiamondStar(c, dx + ds * 0.04f, dy + ds * 0.02f, 8f * s, acc, la(0.65f))
    }

    private fun drawHyperspace(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val cx = w * 0.5f; val cy = h * 0.48f
        c.drawColor(bg)
        val rnd = Random(1977)
        for (i in 0 until 180) {
            val ang = rnd.nextDouble() * Math.PI * 2
            val r0 = u * (0.24f + rnd.nextFloat() * 0.45f); val r1 = r0 + u * (0.09f + rnd.nextFloat() * 0.34f)
            val cPick = rnd.nextFloat(); val aPick = rnd.nextFloat(); val wPick = rnd.nextFloat()
            val col = if (cPick < 0.62f) sec else if (cPick < 0.84f) txt else acc
            val al = la(0.16f + aPick * 0.38f)
            val x0 = (cx + cos(ang) * r0).toFloat(); val y0 = (cy + sin(ang) * r0).toFloat()
            val x1 = (cx + cos(ang) * r1).toFloat(); val y1 = (cy + sin(ang) * r1).toFloat()
            strokeStyle(col, al, (0.85f + wPick * 1.5f) * s)
            paint.shader = LinearGradient(x0, y0, x1, y1, intArrayOf(Color.TRANSPARENT, withAlpha(col, al), Color.TRANSPARENT), floatArrayOf(0f, 0.85f, 1f), Shader.TileMode.CLAMP)
            c.drawLine(x0, y0, x1, y1, paint); paint.shader = null
        }

        val sx = w * 0.84f; val sy = h * 0.22f; val sr = u * 0.088f
        fillStyle(bg, 255); c.drawCircle(sx, sy, sr, paint)
        strokeStyle(sec, la(0.38f), 1.3f * s); c.drawCircle(sx, sy, sr, paint)
        strokeStyle(acc, la(0.40f), 1.05f * s)
        c.drawLine(sx - sr, sy - 2f * s, sx + sr, sy - 2f * s, paint)
        c.drawLine(sx - sr, sy + 2f * s, sx + sr, sy + 2f * s, paint)
        val dx = sx - sr * 0.32f; val dy = sy - sr * 0.34f; val dr = sr * 0.27f
        c.drawCircle(dx, dy, dr, paint)
        strokeStyle(acc, la(0.48f), 1.05f * s); c.drawCircle(dx, dy, dr * 0.32f, paint)

        strokeStyle(acc, la(0.48f), 1.35f * s); c.drawCircle(w * 0.13f, h * 0.80f, u * 0.036f, paint)
        strokeStyle(sec, la(0.36f), 1.35f * s); c.drawCircle(w * 0.195f, h * 0.84f, u * 0.024f, paint)
        strokeStyle(acc, la(0.24f), 1.05f * s); c.drawLine(w * 0.06f, h * 0.875f, w * 0.28f, h * 0.875f, paint)
    }

    private fun drawMonolith(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val cx = w * 0.5f; val cy = h * 0.5f
        c.drawColor(bg)
        val rArc = w * 1.9f
        strokeStyle(sec, la(0.40f), 1.65f * s); rect.set(cx - rArc, h * 0.86f, cx + rArc, h * 0.86f + rArc * 2f)
        c.drawArc(rect, -115f, 50f, false, paint)
        strokeStyle(acc, la(0.48f), 1.3f * s); c.drawCircle(cx, h * 0.12f, u * 0.048f, paint)
        strokeStyle(txt, la(0.16f), 0.9f * s)
        c.drawLine(cx, h * 0.02f, cx, h * 0.22f, paint); c.drawLine(cx, h * 0.78f, cx, h * 0.96f, paint)

        val mw = u * 0.075f; val mh = u * 0.34f; val mx = w * 0.14f - mw * 0.5f; val my = cy - mh * 0.5f
        fillStyle(txt, la(0.05f)); c.drawRect(mx, my, mx + mw, my + mh, paint)
        strokeStyle(acc, la(0.50f), 1.45f * s); c.drawRect(mx, my, mx + mw, my + mh, paint)
        strokeStyle(acc, la(0.24f), 0.9f * s); c.drawLine(mx, my + mh * 0.25f, mx + mw, my + mh * 0.25f, paint)

        val hx = w * 0.85f; val hr = u * 0.078f
        for (r in arrayOf(floatArrayOf(1.0f, 1.4f, 0f, 0.30f), floatArrayOf(0.82f, 1.1f, 1f, 0.28f), floatArrayOf(0.58f, 1.3f, 2f, 0.48f), floatArrayOf(0.30f, 1.2f, 2f, 0.64f))) {
            strokeStyle(if (r[2] == 0f) txt else if (r[2] == 1f) sec else acc, la(r[3]), r[1] * s)
            c.drawCircle(hx, cy, hr * r[0], paint)
        }
        fillStyle(acc, la(0.82f)); c.drawCircle(hx, cy, hr * 0.11f, paint)

        val rnd = Random(2001)
        for (i in 0 until 95) {
            val sx = rnd.nextFloat() * w; val sy = rnd.nextFloat() * h * 0.84f
            val rPick = rnd.nextFloat(); val cPick = rnd.nextFloat(); val aPick = rnd.nextFloat()
            if (abs(sx - cx) < w * 0.24f && abs(sy - cy) < h * 0.22f) continue
            fillStyle(if (cPick < 0.35f) acc else txt, la(0.16f + aPick * 0.36f))
            c.drawCircle(sx, sy, (0.7f + rPick * 1.1f) * s, paint)
        }
    }

    private fun drawDeepRadar(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val rx = w * 0.5f; val ry = h * 0.96f
        c.drawColor(bg)
        strokeStyle(txt, la(0.035f), 0.75f * s)
        val step = max(8f, u * 0.014f)
        var y = 0f; while (y < h) { c.drawLine(0f, y, w, y, paint); y += step }

        for (i in 1..6) {
            val rr = u * (0.20f * i)
            strokeStyle(if (i == 4) acc else sec, la(if (i == 4) 0.30f else 0.16f), (if (i % 2 == 0) 1.35f else 0.95f) * s)
            rect.set(rx - rr, ry - rr, rx + rr, ry + rr); c.drawArc(rect, -165f, 150f, false, paint)
        }
        strokeStyle(sec, la(0.16f), 0.9f * s)
        for (deg in intArrayOf(-150, -130, -110, -70, -50, -30)) {
            val rad = Math.toRadians(deg.toDouble())
            c.drawLine((rx + cos(rad) * u * 0.18).toFloat(), (ry + sin(rad) * u * 0.18).toFloat(),
                (rx + cos(rad) * u * 1.15).toFloat(), (ry + sin(rad) * u * 1.15).toFloat(), paint)
        }
        for (b in arrayOf(floatArrayOf(w * 0.22f, h * 0.28f), floatArrayOf(w * 0.78f, h * 0.34f))) {
            fillStyle(acc, la(0.80f)); c.drawCircle(b[0], b[1], 4f * s, paint)
            strokeStyle(acc, la(0.46f), 1.15f * s); c.drawCircle(b[0], b[1], 14f * s, paint)
            strokeStyle(acc, la(0.24f), 1.15f * s); c.drawCircle(b[0], b[1], 26f * s, paint)
        }
        val pad = u * 0.055f
        strokeStyle(acc, la(0.32f), 1.15f * s)
        for (i in 0 until 10) {
            val tx = pad + i * 14f * s; val tl = (if (i % 5 == 0) 12f else 6f) * s
            c.drawLine(tx, pad, tx, pad + tl, paint); c.drawLine(w - tx, h - pad, w - tx, h - pad - tl, paint)
        }
    }

    private fun drawDesertPlanet(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f)
        c.drawColor(bg)
        val sx = w * 0.78f; val sy = h * 0.24f; val sr = u * 0.105f
        for (r in arrayOf(floatArrayOf(1.0f, 1.55f, 0.54f), floatArrayOf(1.35f, 1.05f, 0.26f), floatArrayOf(1.75f, 0.9f, 0.14f))) {
            strokeStyle(acc, la(r[2]), r[1] * s); c.drawCircle(sx, sy, sr * r[0], paint)
        }
        strokeStyle(sec, la(0.38f), 1.25f * s); c.drawCircle(w * 0.18f, h * 0.22f, u * 0.032f, paint)
        strokeStyle(acc, la(0.44f), 1.25f * s); c.drawCircle(w * 0.24f, h * 0.18f, u * 0.015f, paint)

        val dunes = arrayOf(
            floatArrayOf(0.75f, 0.67f, 0.78f, 0.71f, 0.24f, 0f),
            floatArrayOf(0.82f, 0.74f, 0.85f, 0.79f, 0.38f, 1f),
            floatArrayOf(0.89f, 0.84f, 0.92f, 0.86f, 0.54f, 1f)
        )
        for (d in dunes) {
            val col = if (d[5] > 0.5f) acc else sec
            path.reset(); path.moveTo(0f, h * d[0]); path.cubicTo(w * 0.30f, h * d[1], w * 0.68f, h * d[2], w, h * d[3])
            path.lineTo(w, h); path.lineTo(0f, h); path.close()
            fillStyle(col, la(d[4] * 0.12f)); c.drawPath(path, paint)
            path.reset(); path.moveTo(0f, h * d[0]); path.cubicTo(w * 0.30f, h * d[1], w * 0.68f, h * d[2], w, h * d[3])
            strokeStyle(col, la(d[4]), 1.5f * s); c.drawPath(path, paint)
        }
        val rnd = Random(1965)
        for (i in 0 until 110) {
            val px = rnd.nextFloat() * w; val py = h * (0.15f + rnd.nextFloat() * 0.75f)
            val rPick = rnd.nextFloat(); val cPick = rnd.nextFloat(); val aPick = rnd.nextFloat()
            if (abs(px - w * 0.5f) < w * 0.23f && abs(py - h * 0.48f) < h * 0.20f) continue
            fillStyle(if (cPick < 0.7f) acc else sec, la(0.18f + aPick * 0.38f))
            c.drawCircle(px, py, (0.7f + rPick * 1.2f) * s, paint)
        }
    }

    private fun drawCyberNoir(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val cx = w * 0.5f; val hy = h * 0.78f
        c.drawColor(bg)
        strokeStyle(sec, la(0.22f), 1.0f * s)
        for (k in -9..9) c.drawLine(cx + k * w * 0.045f, hy, cx + k * w * 0.16f, h, paint)
        for (j in 1..5) {
            val gy = hy + (j / 5.0).pow(1.7).toFloat() * (h - hy)
            strokeStyle(if (j == 1) acc else sec, la(if (j == 1) 0.38f else 0.20f), 1.0f * s)
            c.drawLine(0f, gy, w, gy, paint)
        }
        strokeStyle(acc, la(0.32f), 1.25f * s)
        val towers = arrayOf(
            floatArrayOf(0.03f, 0.05f, 0.26f), floatArrayOf(0.09f, 0.04f, 0.19f), floatArrayOf(0.14f, 0.06f, 0.31f), floatArrayOf(0.21f, 0.035f, 0.14f),
            floatArrayOf(0.76f, 0.04f, 0.16f), floatArrayOf(0.81f, 0.055f, 0.29f), floatArrayOf(0.88f, 0.045f, 0.21f), floatArrayOf(0.93f, 0.05f, 0.25f)
        )
        for (t in towers) c.drawRect(w * t[0], hy - h * t[2], w * (t[0] + t[1]), hy, paint)
        val rnd = Random(2049)
        for (i in 0 until 90) {
            val rx = rnd.nextFloat() * w; val ry = rnd.nextFloat() * hy * 0.92f
            val lPick = rnd.nextFloat(); val cPick = rnd.nextFloat(); val aPick = rnd.nextFloat()
            if (abs(rx - cx) < w * 0.25f && abs(ry - h * 0.45f) < h * 0.22f) continue
            val rl = u * (0.03f + lPick * 0.07f)
            strokeStyle(if (cPick < 0.42f) acc else sec, la(0.18f + aPick * 0.28f), 1.0f * s)
            c.drawLine(rx, ry, rx - rl * 0.25f, ry + rl, paint)
        }
    }

    private fun drawDigitalRain(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val cx = w * 0.5f
        c.drawColor(bg)
        val rnd = Random(1999); val cols = 42; val stepX = w / cols; val segH = u * 0.022f; val gw = 4.2f * s
        for (col in 0 until cols) {
            val x = (col + 0.5f) * stepX
            val cd = abs(x - cx) / (w * 0.5f)
            val fade = (0.22f + 0.78f * cd.toDouble().pow(1.2).toFloat())
            val yHead = (0.18f + rnd.nextFloat() * 0.76f) * h
            val nSegs = 6 + rnd.nextInt(11)
            val baseCol = if (rnd.nextFloat() < 0.70f) acc else sec
            fillStyle(txt, la(0.58f * fade)); c.drawCircle(x, yHead, 2.2f * s, paint)
            for (k in 1 until nSegs) {
                val yk = yHead - k * segH; if (yk < 0f) break
                strokeStyle(baseCol, la((1f - k.toFloat() / nSegs) * 0.44f * fade), 1.35f * s)
                when ((col * 13 + k * 7) and 3) {
                    0 -> c.drawLine(x - gw, yk, x + gw, yk, paint)
                    1 -> c.drawRect(x - gw * 0.65f, yk - gw * 0.65f, x + gw * 0.65f, yk + gw * 0.65f, paint)
                    2 -> c.drawLine(x, yk - gw, x, yk + gw, paint)
                    else -> {
                        path.reset(); path.moveTo(x - gw * 0.7f, yk - gw * 0.5f); path.lineTo(x + gw * 0.7f, yk - gw * 0.5f); path.lineTo(x - gw * 0.7f, yk + gw * 0.5f)
                        c.drawPath(path, paint)
                    }
                }
            }
        }
    }

    // ---- Comic ----------------------------------------------------------------------------------------

    private fun drawComicHalftone(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val cx = w * 0.5f; val cy = h * 0.5f
        c.drawColor(bg)
        val dotStep = max(12f, u * 0.022f); val maxR = u * 0.46f
        for (o in arrayOf(floatArrayOf(0f, 0f, 1f), floatArrayOf(w, h, 0f))) {
            val col = if (o[2] > 0.5f) acc else sec
            var y = 0f
            while (y <= h) {
                var x = 0f
                while (x <= w) {
                    val d = hypot((x - o[0]).toDouble(), (y - o[1]).toDouble()).toFloat()
                    if (d < maxR) {
                        val t = 1f - d / maxR
                        fillStyle(col, la(0.08f + 0.26f * t)); c.drawCircle(x, y, (0.8f + t * 3.4f) * s, paint)
                    }
                    x += dotStep
                }
                y += dotStep
            }
        }
        val m = u * 0.045f
        strokeStyle(txt, la(0.24f), 1.65f * s); c.drawRect(m, m, w - m, h - m, paint)
        strokeStyle(acc, la(0.32f), 1.35f * s)
        c.drawLine(w * 0.22f, m, w * 0.14f, h - m, paint); c.drawLine(w * 0.86f, m, w * 0.78f, h - m, paint)
        val rnd = Random(1962)
        for (i in 0 until 72) {
            val ang = rnd.nextDouble() * Math.PI * 2
            val r0 = max(w, h) * (0.36f + rnd.nextFloat() * 0.14f); val r1 = max(w, h) * 0.72f
            strokeStyle(if (rnd.nextFloat() < 0.45f) acc else sec, la(0.18f), (0.85f + rnd.nextFloat() * 1.1f) * s)
            c.drawLine((cx + cos(ang) * r0).toFloat(), (cy + sin(ang) * r0).toFloat(),
                (cx + cos(ang) * r1).toFloat(), (cy + sin(ang) * r1).toFloat(), paint)
        }
    }

    private fun drawNightSignal(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f)
        c.drawColor(bg)
        val ox = w * 0.16f; val oy = h * 0.82f; val tx = w * 0.78f; val ty = h * 0.22f
        path.reset(); path.moveTo(ox - u * 0.015f, oy); path.lineTo(tx - u * 0.07f, ty - u * 0.07f)
        path.lineTo(tx + u * 0.07f, ty + u * 0.07f); path.lineTo(ox + u * 0.015f, oy); path.close()
        paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(ox, oy, tx, ty, intArrayOf(withAlpha(acc, la(0.18f)), withAlpha(acc, la(0.08f)), Color.TRANSPARENT), floatArrayOf(0f, 0.85f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, paint); paint.shader = null

        strokeStyle(acc, la(0.36f), 1.2f * s)
        c.drawLine(ox - u * 0.015f, oy, tx - u * 0.055f, ty - u * 0.055f, paint)
        c.drawLine(ox + u * 0.015f, oy, tx + u * 0.055f, ty + u * 0.055f, paint)

        c.save(); c.translate(tx, ty); c.rotate(-42f)
        strokeStyle(acc, la(0.58f), 1.5f * s); rect.set(-u * 0.095f, -u * 0.068f, u * 0.095f, u * 0.068f); c.drawOval(rect, paint)
        strokeStyle(sec, la(0.32f), 0.95f * s); rect.set(-u * 0.076f, -u * 0.052f, u * 0.076f, u * 0.052f); c.drawOval(rect, paint)
        c.restore()
        drawDiamondStar(c, tx, ty, 14f * s, acc, la(0.68f))

        val sky = arrayOf(
            0.0f to 0.86f, 0.06f to 0.86f, 0.06f to 0.74f, 0.09f to 0.74f, 0.09f to 0.68f, 0.11f to 0.68f,
            0.11f to 0.74f, 0.14f to 0.74f, 0.14f to 0.82f, 0.20f to 0.82f, 0.20f to 0.90f, 0.34f to 0.90f,
            0.34f to 0.87f, 0.42f to 0.87f, 0.42f to 0.92f, 0.58f to 0.92f, 0.58f to 0.87f, 0.66f to 0.87f,
            0.66f to 0.90f, 0.78f to 0.90f, 0.78f to 0.78f, 0.83f to 0.78f, 0.83f to 0.66f, 0.86f to 0.62f,
            0.89f to 0.66f, 0.89f to 0.78f, 0.94f to 0.78f, 0.94f to 0.85f, 1.0f to 0.85f
        )
        path.reset(); path.moveTo(0f, h)
        for ((fx, fy) in sky) path.lineTo(w * fx, h * fy)
        path.lineTo(w, h); path.close(); fillStyle(sec, la(0.08f)); c.drawPath(path, paint)
        path.reset()
        sky.forEachIndexed { idx, (fx, fy) -> if (idx == 0) path.moveTo(w * fx, h * fy) else path.lineTo(w * fx, h * fy) }
        strokeStyle(sec, la(0.40f), 1.35f * s); c.drawPath(path, paint)
    }

    private fun drawCosmicWeb(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f)
        c.drawColor(bg)
        val webs = arrayOf(floatArrayOf(0f, 0f, 0f, 95f, 1f), floatArrayOf(w, h, 180f, 275f, 0f))
        val maxR = u * 0.66f; val spokes = 8
        for (wb in webs) {
            val c1 = if (wb[4] > 0.5f) acc else sec; val c2 = if (wb[4] > 0.5f) sec else acc
            val angles = DoubleArray(spokes) { Math.toRadians((wb[2] + (wb[3] - wb[2]) * it / (spokes - 1)).toDouble()) }
            strokeStyle(c1, la(0.30f), 1.15f * s)
            for (a in angles) c.drawLine(wb[0], wb[1], (wb[0] + cos(a) * maxR).toFloat(), (wb[1] + sin(a) * maxR).toFloat(), paint)
            for (ring in 1..6) {
                val rr = maxR * (ring / 6.0).pow(1.12).toFloat()
                strokeStyle(if (ring % 2 == 1) c1 else c2, la(0.36f - ring * 0.036f), (1.2f - ring * 0.06f) * s)
                for (i in 0 until spokes - 1) {
                    val a0 = angles[i]; val a1 = angles[i + 1]; val am = 0.5 * (a0 + a1)
                    path.reset(); path.moveTo((wb[0] + cos(a0) * rr).toFloat(), (wb[1] + sin(a0) * rr).toFloat())
                    path.quadTo((wb[0] + cos(am) * rr * 0.88).toFloat(), (wb[1] + sin(am) * rr * 0.88).toFloat(),
                        (wb[0] + cos(a1) * rr).toFloat(), (wb[1] + sin(a1) * rr).toFloat())
                    c.drawPath(path, paint)
                }
            }
        }
        for (st in arrayOf(floatArrayOf(0.82f, 0.20f, 11f, 1f), floatArrayOf(0.74f, 0.14f, 7f, 0f), floatArrayOf(0.18f, 0.80f, 10f, 1f), floatArrayOf(0.26f, 0.86f, 7f, 0f))) {
            drawDiamondStar(c, w * st[0], h * st[1], st[2] * s, if (st[3] > 0.5f) acc else sec, la(0.70f))
        }
    }

    private fun drawMultiverse(c: Canvas, w: Float, h: Float) {
        val u = min(w, h); val s = max(0.45f, u / 1080f); val cx = w * 0.5f; val cy = h * 0.5f
        c.drawColor(bg)
        val r0 = u * 0.44f; val r1 = u * 0.50f; val r2 = u * 0.58f
        strokeStyle(acc, la(0.42f), 1.45f * s); c.drawCircle(cx, cy, r0, paint)
        strokeStyle(acc, la(0.28f), 1.2f * s); c.drawCircle(cx, cy, r1, paint)
        strokeStyle(sec, la(0.20f), 0.95f * s); c.drawCircle(cx, cy, r2, paint)

        for (sq in arrayOf(floatArrayOf(0f, 1f, 0.24f), floatArrayOf(45f, 0f, 0.22f))) {
            c.save(); c.translate(cx, cy); c.rotate(sq[0])
            strokeStyle(if (sq[1] > 0.5f) acc else sec, la(sq[2]), 1.05f * s)
            c.drawRect(-r1, -r1, r1, r1, paint); c.restore()
        }
        val rnd = Random(2016)
        for (k in 0 until 36) {
            val ang = Math.toRadians(k * 10.0 + (rnd.nextDouble() * 4.0 - 2.0))
            val sx = (cx + cos(ang) * r0).toFloat(); val sy = (cy + sin(ang) * r0).toFloat()
            val sl = u * (0.025f + rnd.nextFloat() * 0.055f)
            strokeStyle(if (k % 3 != 0) acc else sec, la(0.30f + rnd.nextFloat() * 0.32f), (1.25f + rnd.nextFloat() * 0.8f) * s)
            c.drawLine(sx, sy, (sx - sin(ang) * sl).toFloat(), (sy + cos(ang) * sl).toFloat(), paint)
        }
        val shards = arrayOf(
            arrayOf(0.06f to 0.14f, 0.14f to 0.11f, 0.11f to 0.22f),
            arrayOf(0.86f to 0.12f, 0.94f to 0.19f, 0.88f to 0.25f),
            arrayOf(0.07f to 0.82f, 0.15f to 0.78f, 0.12f to 0.90f),
            arrayOf(0.85f to 0.80f, 0.94f to 0.76f, 0.91f to 0.89f)
        )
        shards.forEachIndexed { idx, tri ->
            path.reset()
            path.moveTo(w * tri[0].first, h * tri[0].second)
            path.lineTo(w * tri[1].first, h * tri[1].second)
            path.lineTo(w * tri[2].first, h * tri[2].second); path.close()
            strokeStyle(if (idx % 2 == 0) sec else acc, la(0.30f), 1.2f * s); c.drawPath(path, paint)
        }
    }

    companion object {
        const val PREF_KEY = "login_bg"
        const val DEFAULT_ID = "astrolabe"

        val CATEGORIES: List<String> = listOf("Astro & Cinema", "Sci-Fi", "Comic")

        val OPTIONS: List<Option> = listOf(
            // Astro & Cinema
            Option("astrolabe", "Astrolabe", "Astro & Cinema"),
            Option("black_hole", "Black Hole", "Astro & Cinema"),
            Option("milky_way", "Milky Way", "Astro & Cinema"),
            Option("ringed_planet", "Ringed Planet", "Astro & Cinema"),
            Option("classic", "Classic (Original)", "Astro & Cinema"),
            Option("stars", "Starfield", "Astro & Cinema"),
            Option("solid", "Solid", "Astro & Cinema"),
            // Sci-Fi
            Option("warp_speed", "Warp Speed", "Sci-Fi"),
            Option("hyperspace", "Hyperspace", "Sci-Fi"),
            Option("monolith", "Monolith", "Sci-Fi"),
            Option("deep_radar", "Deep Space Radar", "Sci-Fi"),
            Option("desert_planet", "Desert Planet", "Sci-Fi"),
            Option("cyber_noir", "Neon Rain", "Sci-Fi"),
            Option("digital_rain", "Digital Rain", "Sci-Fi"),
            // Comic
            Option("comic_halftone", "Comic Panels", "Comic"),
            Option("night_signal", "Night Signal", "Comic"),
            Option("cosmic_web", "Web Grid", "Comic"),
            Option("multiverse_portal", "Multiverse", "Comic"),
        )

        fun resolveId(id: String?): String =
            OPTIONS.firstOrNull { it.id == id }?.id ?: DEFAULT_ID
    }
}
