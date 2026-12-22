package app.cosmistream.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Built-in 256x256 profile avatars drawn procedurally on Android Canvas (no bundled image files).
 * Matches the Desktop collection: 12 upgraded Space classics (0..11) + 18 Cinema avatars (12..29).
 */
internal object BuiltInAvatars {
    val NAMES = arrayOf(
        // 0..11: Space classics
        "Planet", "Moon", "Rocket", "Astronaut", "Comet", "Sun",
        "Alien", "UFO", "Black hole", "Galaxy", "Satellite", "Stars",
        // 12..29: Cinema collection
        "HAL 9000", "Monolith", "Xenomorph", "Ovomorph", "Blade Runner", "Starfleet",
        "Starship", "Twin Suns", "Lightsabers", "Dark Helmet", "Gotham Signal", "Man of Steel",
        "Arc Reactor", "Web-Slinger", "Star Shield", "Arrakis", "Digital Rain", "Time Machine"
    )
    const val CINEMA_START = 12
    const val SIZE = 256

    private val cache = arrayOfNulls<Bitmap>(NAMES.size)

    @Synchronized
    fun render(index: Int): Bitmap {
        val idx = Math.floorMod(index, NAMES.size)
        cache[idx]?.let { if (!it.isRecycled) return it }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        when (idx) {
            0 -> planet(c)
            1 -> moon(c)
            2 -> rocket(c)
            3 -> astronaut(c)
            4 -> comet(c)
            5 -> sun(c)
            6 -> alien(c)
            7 -> ufo(c)
            8 -> blackHole(c)
            9 -> galaxy(c)
            10 -> satellite(c)
            11 -> constellation(c)
            12 -> hal9000(c)
            13 -> monolith(c)
            14 -> xenomorph(c)
            15 -> ovomorph(c)
            16 -> bladeRunner(c)
            17 -> starfleet(c)
            18 -> starship(c)
            19 -> twinSuns(c)
            20 -> lightsabers(c)
            21 -> darkHelmet(c)
            22 -> gothamSignal(c)
            23 -> manOfSteel(c)
            24 -> arcReactor(c)
            25 -> webSlinger(c)
            26 -> starShield(c)
            27 -> arrakis(c)
            28 -> digitalRain(c)
            else -> timeMachine(c)
        }
        vignette(c)
        cache[idx] = bmp
        return bmp
    }

    // ---------------------------------------------------------------- shared helpers

    private fun fillPaint(color: Int = Color.WHITE) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun strokePaint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = width
        this.color = color
    }

    private fun rgb(hex: Int) = (0xFF000000L or hex.toLong()).toInt()
    private fun rgba(r: Int, g: Int, b: Int, a: Int) = Color.argb(a.coerceIn(0, 255), r, g, b)

    private fun sky(c: Canvas, inner: Int, outer: Int, seed: Long, stars: Int) {
        val p = fillPaint()
        p.shader = RadialGradient(SIZE * 0.35f, SIZE * 0.28f, SIZE * 0.95f, inner, outer, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), p)
        if (stars <= 0) return
        val r = Random(seed)
        val sp = fillPaint()
        for (i in 0 until stars) {
            val rad = (0.5 + r.nextDouble() * 1.25).toFloat()
            val alpha = 60 + r.nextInt(175)
            sp.color = when {
                i % 7 == 0 -> rgba(185, 220, 255, alpha)
                i % 11 == 0 -> rgba(255, 225, 185, alpha)
                else -> rgba(255, 255, 255, alpha)
            }
            c.drawCircle((r.nextDouble() * SIZE).toFloat(), (r.nextDouble() * SIZE).toFloat(), rad, sp)
        }
    }

    private fun nebulaGlow(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = fillPaint()
        val transparent = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
        p.shader = RadialGradient(cx, cy, r, color, transparent, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
    }

    private fun vignette(c: Canvas) {
        val p = fillPaint()
        p.shader = RadialGradient(
            128f, 128f, 168f,
            intArrayOf(rgba(0, 0, 0, 0), rgba(0, 0, 0, 82)),
            floatArrayOf(0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), p)
    }

    private fun ball(c: Canvas, cx: Float, cy: Float, r: Float, light: Int, mid: Int, dark: Int) {
        val p = fillPaint()
        p.shader = RadialGradient(
            cx - r * 0.34f, cy - r * 0.38f, r * 1.55f,
            intArrayOf(light, mid, dark), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r, p)
    }

    private fun sparkle(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val path = Path().apply {
            moveTo(cx, cy - r)
            quadTo(cx, cy, cx + r, cy)
            quadTo(cx, cy, cx, cy + r)
            quadTo(cx, cy, cx - r, cy)
            quadTo(cx, cy, cx, cy - r)
            close()
        }
        c.drawPath(path, fillPaint(color))
    }

    private fun glowLine(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, coreW: Float, glow: Int, core: Int) {
        for (i in 3 downTo 1) {
            val a = 40 + (3 - i) * 38
            val col = Color.argb(a, Color.red(glow), Color.green(glow), Color.blue(glow))
            c.drawLine(x1, y1, x2, y2, strokePaint(col, coreW * (1f + i * 1.35f)))
        }
        c.drawLine(x1, y1, x2, y2, strokePaint(core, coreW))
    }

    private fun star5(cx: Float, cy: Float, rOuter: Float, rInner: Float): Path = Path().apply {
        for (i in 0 until 10) {
            val ang = Math.toRadians(-90.0 + i * 36.0)
            val r = if (i % 2 == 0) rOuter else rInner
            val x = cx + (cos(ang) * r).toFloat()
            val y = cy + (sin(ang) * r).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    // ---------------------------------------------------------------- 0..11 Space classics

    private fun planet(c: Canvas) {
        sky(c, rgb(0x4C248F), rgb(0x0D0624), 1, 34)
        nebulaGlow(c, 190f, 74f, 110f, rgba(244, 114, 182, 55))
        val cx = 128f; val cy = 132f; val r = 60f
        // Back ring half
        c.save()
        c.rotate(-19f, cx, cy)
        c.drawArc(RectF(cx - 114f, cy - 26f, cx + 114f, cy + 26f), 180f, 180f, false, strokePaint(rgb(0xA66238), 16f))
        c.restore()
        nebulaGlow(c, cx, cy, r * 1.45f, rgba(255, 178, 92, 65))
        ball(c, cx, cy, r, rgb(0xFFD59A), rgb(0xEA6A2B), rgb(0x5A1A14))
        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
        c.rotate(-19f, cx, cy)
        c.drawRect(cx - r - 10f, cy - 34f, cx + r + 10f, cy - 21f, fillPaint(rgba(255, 240, 210, 48)))
        c.drawRect(cx - r - 10f, cy - 10f, cx + r + 10f, cy + 4f, fillPaint(rgba(120, 35, 18, 55)))
        c.drawRect(cx - r - 10f, cy + 14f, cx + r + 10f, cy + 24f, fillPaint(rgba(255, 210, 140, 42)))
        c.restore()
        // Front ring half
        c.save()
        c.rotate(-19f, cx, cy)
        c.drawArc(RectF(cx - 114f, cy - 26f, cx + 114f, cy + 26f), 0f, 180f, false, strokePaint(rgb(0xFDE0A6), 16f))
        c.drawArc(RectF(cx - 100f, cy - 22f, cx + 100f, cy + 22f), 0f, 180f, false, strokePaint(rgba(30, 12, 42, 160), 3.5f))
        c.restore()
        sparkle(c, 52f, 54f, 10f, rgba(255, 244, 214, 210))
    }

    private fun moon(c: Canvas) {
        sky(c, rgb(0x1E3A78), rgb(0x060C1E), 2, 46)
        val cx = 128f; val cy = 128f; val r = 74f
        nebulaGlow(c, cx - 18f, cy - 18f, 118f, rgba(165, 200, 255, 70))
        ball(c, cx, cy, r, rgb(0xF8FAFF), rgb(0xC2CBDC), rgb(0x46516E))
        c.save()
        c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
        c.drawOval(RectF(cx - 56f, cy - 42f, cx + 10f, cy + 10f), fillPaint(rgba(88, 100, 128, 70)))
        c.drawOval(RectF(cx + 4f, cy - 18f, cx + 58f, cy + 30f), fillPaint(rgba(88, 100, 128, 70)))
        for (cr in arrayOf(floatArrayOf(-28f, -22f, 16f), floatArrayOf(22f, -34f, 11f), floatArrayOf(26f, 20f, 20f), floatArrayOf(-22f, 34f, 12f), floatArrayOf(-46f, 12f, 8f))) {
            c.drawCircle(cx + cr[0], cy + cr[1], cr[2], fillPaint(rgba(78, 88, 112, 170)))
            c.drawCircle(cx + cr[0] + cr[2] * 0.22f, cy + cr[1] + cr[2] * 0.22f, cr[2] * 0.8f, fillPaint(rgba(210, 218, 232, 175)))
        }
        val shade = fillPaint()
        shade.shader = RadialGradient(cx - 34f, cy - 30f, r * 1.48f, intArrayOf(rgba(0, 0, 0, 0), rgba(8, 14, 34, 175)), floatArrayOf(0.52f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, shade)
        c.restore()
        sparkle(c, 212f, 48f, 13f, rgba(255, 255, 255, 230))
        sparkle(c, 42f, 204f, 7f, rgba(180, 215, 255, 190))
    }

    private fun rocket(c: Canvas) {
        sky(c, rgb(0x0E6C88), rgb(0x051526), 3, 36)
        nebulaGlow(c, 84f, 184f, 96f, rgba(255, 120, 45, 95))
        c.save()
        c.rotate(36f, 128f, 128f)
        val flame = Path().apply { moveTo(106f, 186f); quadTo(128f, 264f, 150f, 186f); close() }
        c.drawPath(flame, fillPaint().apply { shader = LinearGradient(128f, 186f, 128f, 258f, rgb(0xFF9F1C), rgba(230, 57, 70, 0), Shader.TileMode.CLAMP) })
        val inner = Path().apply { moveTo(116f, 186f); quadTo(128f, 234f, 140f, 186f); close() }
        c.drawPath(inner, fillPaint().apply { shader = LinearGradient(128f, 186f, 128f, 232f, Color.WHITE, rgb(0xFFD166), Shader.TileMode.CLAMP) })
        val fins = Path().apply {
            moveTo(102f, 146f); lineTo(72f, 198f); lineTo(105f, 186f); close()
            moveTo(154f, 146f); lineTo(184f, 198f); lineTo(151f, 186f); close()
        }
        c.drawPath(fins, fillPaint(rgb(0xDC2626)))
        val body = Path().apply {
            moveTo(128f, 30f); cubicTo(172f, 68f, 164f, 152f, 152f, 188f)
            lineTo(104f, 188f); cubicTo(92f, 152f, 84f, 68f, 128f, 30f); close()
        }
        c.drawPath(body, fillPaint().apply { shader = LinearGradient(92f, 0f, 164f, 0f, intArrayOf(Color.WHITE, rgb(0xE2E8F0), rgb(0x7C8BA1)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP) })
        c.save(); c.clipPath(body)
        c.drawRect(0f, 0f, SIZE.toFloat(), 74f, fillPaint(rgb(0xE63946)))
        c.drawRect(0f, 162f, SIZE.toFloat(), 174f, fillPaint(rgb(0xE63946)))
        c.restore()
        c.drawCircle(128f, 114f, 21f, fillPaint(rgb(0x334155)))
        ball(c, 128f, 114f, 14f, rgb(0xB9F3FC), rgb(0x0096C7), rgb(0x023E8A))
        c.drawOval(RectF(120f, 105f, 128f, 110f), fillPaint(rgba(255, 255, 255, 210)))
        c.restore()
    }

    private fun astronaut(c: Canvas) {
        sky(c, rgb(0x3B2DA8), rgb(0x090724), 4, 38)
        nebulaGlow(c, 196f, 62f, 95f, rgba(56, 189, 248, 55))
        c.drawRoundRect(RectF(52f, 164f, 204f, 226f), 26f, 26f, fillPaint(rgb(0x7B88A1)))
        c.drawRoundRect(RectF(44f, 186f, 212f, 310f), 90f, 90f, fillPaint().apply {
            shader = LinearGradient(44f, 186f, 212f, 256f, intArrayOf(Color.WHITE, rgb(0xCFD7E6), rgb(0x7E8BA3)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(RectF(98f, 206f, 158f, 238f), 10f, 10f, fillPaint(rgb(0x1E293B)))
        c.drawRoundRect(RectF(106f, 214f, 124f, 224f), 4f, 4f, fillPaint(rgb(0xF97316)))
        c.drawCircle(136f, 219f, 4.5f, fillPaint(rgb(0x38BDF8)))
        c.drawCircle(148f, 219f, 4.5f, fillPaint(rgb(0x4ADE80)))
        ball(c, 128f, 114f, 80f, Color.WHITE, rgb(0xD8E0EC), rgb(0x76839B))
        val visor = RectF(68f, 76f, 188f, 162f)
        c.drawRoundRect(visor, 42f, 42f, fillPaint().apply {
            shader = LinearGradient(68f, 76f, 188f, 162f, intArrayOf(rgb(0xFDE68A), rgb(0xD97706), rgb(0x451A03), rgb(0x1C0D06)), floatArrayOf(0f, 0.45f, 0.78f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(RectF(82f, 88f, 118f, 100f), 10f, 10f, fillPaint(rgba(255, 255, 255, 195)))
        sparkle(c, 156f, 108f, 9f, rgba(255, 255, 255, 210))
        c.drawRoundRect(visor, 42f, 42f, strokePaint(rgb(0x475569), 3.2f))
    }

    private fun comet(c: Canvas) {
        sky(c, rgb(0x163D73), rgb(0x040B1C), 5, 48)
        nebulaGlow(c, 186f, 92f, 95f, rgba(56, 189, 248, 80))
        val ion = Path().apply { moveTo(182f, 82f); quadTo(98f, 128f, 12f, 206f); quadTo(106f, 152f, 194f, 104f); close() }
        c.drawPath(ion, fillPaint().apply { shader = LinearGradient(190f, 92f, 18f, 204f, rgba(125, 211, 252, 210), rgba(125, 211, 252, 0), Shader.TileMode.CLAMP) })
        val dust = Path().apply { moveTo(176f, 94f); quadTo(104f, 154f, 34f, 240f); quadTo(120f, 178f, 196f, 114f); close() }
        c.drawPath(dust, fillPaint().apply { shader = LinearGradient(186f, 102f, 40f, 232f, rgba(224, 242, 254, 230), rgba(56, 189, 248, 0), Shader.TileMode.CLAMP) })
        nebulaGlow(c, 186f, 94f, 52f, rgba(186, 230, 253, 235))
        sparkle(c, 186f, 94f, 28f, Color.WHITE)
    }

    private fun sun(c: Canvas) {
        sky(c, rgb(0xB43606), rgb(0x2B0702), 6, 0)
        nebulaGlow(c, 128f, 128f, 134f, rgba(255, 185, 55, 140))
        c.save()
        for (i in 0 until 16) {
            val major = i % 2 == 0
            val p = fillPaint().apply {
                shader = LinearGradient(128f, if (major) 18f else 34f, 128f, 62f, rgba(255, 232, 130, if (major) 235 else 145), rgba(255, 130, 20, 0), Shader.TileMode.CLAMP)
            }
            val w = if (major) 6f else 3.5f
            c.drawRoundRect(RectF(128f - w, if (major) 18f else 34f, 128f + w, 62f), 8f, 8f, p)
            c.rotate(22.5f, 128f, 128f)
        }
        c.restore()
        ball(c, 128f, 128f, 68f, rgb(0xFFFBEB), rgb(0xFDB813), rgb(0xD9480F))
        c.drawCircle(108f, 120f, 7.5f, fillPaint(rgb(0x6C2A00)))
        c.drawCircle(148f, 120f, 7.5f, fillPaint(rgb(0x6C2A00)))
        c.drawCircle(105.5f, 117.5f, 2.5f, fillPaint(rgba(255, 255, 255, 210)))
        c.drawCircle(145.5f, 117.5f, 2.5f, fillPaint(rgba(255, 255, 255, 210)))
        c.drawArc(RectF(104f, 120f, 152f, 154f), 20f, 140f, false, strokePaint(rgb(0x6C2A00), 5.5f))
        c.drawCircle(92f, 140f, 10f, fillPaint(rgba(255, 95, 70, 95)))
        c.drawCircle(164f, 140f, 10f, fillPaint(rgba(255, 95, 70, 95)))
    }

    private fun alien(c: Canvas) {
        sky(c, rgb(0x1C6E58), rgb(0x051814), 7, 30)
        nebulaGlow(c, 128f, 132f, 115f, rgba(132, 245, 90, 65))
        val ant = strokePaint(rgb(0xA3E635), 5.5f)
        c.drawPath(Path().apply { moveTo(106f, 68f); quadTo(96f, 48f, 86f, 36f) }, ant)
        c.drawPath(Path().apply { moveTo(150f, 68f); quadTo(160f, 48f, 170f, 36f) }, ant)
        ball(c, 86f, 35f, 10f, rgb(0xECFCCB), rgb(0xBEF264), rgb(0x4D7C0F))
        ball(c, 170f, 35f, 10f, rgb(0xECFCCB), rgb(0xBEF264), rgb(0x4D7C0F))
        val head = Path().apply {
            moveTo(128f, 56f); cubicTo(202f, 56f, 214f, 130f, 186f, 178f)
            cubicTo(164f, 218f, 92f, 218f, 70f, 178f); cubicTo(42f, 130f, 54f, 56f, 128f, 56f); close()
        }
        c.drawPath(head, fillPaint().apply {
            shader = RadialGradient(106f, 98f, 120f, intArrayOf(rgb(0xD9F99D), rgb(0x65A30D), rgb(0x1A4314)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        for (s in intArrayOf(-1, 1)) {
            c.save()
            c.rotate(s * 20f, 128f + s * 34f, 130f)
            c.drawOval(RectF(128f + s * 34f - 23f, 110f, 128f + s * 34f + 23f, 146f), fillPaint(rgb(0x091612)))
            c.drawOval(RectF(128f + s * 34f - 14f, 116f, 128f + s * 34f, 124f), fillPaint(rgba(255, 255, 255, 220)))
            c.restore()
        }
        c.drawArc(RectF(112f, 162f, 144f, 180f), 20f, 140f, false, strokePaint(rgb(0x1B4318), 4.5f))
    }

    private fun ufo(c: Canvas) {
        sky(c, rgb(0x5B21B6), rgb(0x0E0524), 8, 38)
        val beam = Path().apply { moveTo(98f, 148f); lineTo(158f, 148f); lineTo(212f, 256f); lineTo(44f, 256f); close() }
        c.drawPath(beam, fillPaint().apply { shader = LinearGradient(128f, 148f, 128f, 256f, rgba(110, 255, 210, 175), rgba(110, 255, 210, 0), Shader.TileMode.CLAMP) })
        c.drawArc(RectF(86f, 64f, 170f, 152f), 180f, 180f, true, fillPaint().apply {
            shader = RadialGradient(114f, 88f, 54f, intArrayOf(rgb(0xE0F2FE), rgb(0x38BDF8), rgb(0x0C4A6E)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawOval(RectF(28f, 102f, 228f, 156f), fillPaint().apply {
            shader = LinearGradient(0f, 102f, 0f, 156f, intArrayOf(rgb(0xF1F5F9), rgb(0x94A3B8), rgb(0x334155)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawOval(RectF(58f, 138f, 198f, 162f), fillPaint(rgb(0x1E293B)))
        for (i in 0 until 5) {
            val lx = 60f + i * 34f
            val ly = 129f + abs(i - 2) * 1.5f
            nebulaGlow(c, lx, ly, 15f, rgba(110, 255, 210, 150))
            c.drawCircle(lx, ly, 5.5f, fillPaint(rgb(0xFEF08A)))
        }
    }

    private fun blackHole(c: Canvas) {
        sky(c, rgb(0x1A112A), rgb(0x020206), 9, 44)
        c.save()
        c.rotate(-14f, 128f, 128f)
        nebulaGlow(c, 128f, 128f, 124f, rgba(255, 140, 40, 90))
        val halo = fillPaint().apply {
            shader = RadialGradient(128f, 128f, 88f, intArrayOf(Color.WHITE, rgb(0xFDBA74), rgb(0xEA580C), rgba(234, 88, 12, 0)), floatArrayOf(0.48f, 0.64f, 0.85f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawOval(RectF(58f, 48f, 198f, 208f), halo)
        c.drawCircle(128f, 128f, 44f, fillPaint(Color.BLACK))
        c.drawCircle(128f, 128f, 45.5f, strokePaint(rgba(255, 244, 214, 230), 2.2f))
        val disk = fillPaint().apply {
            shader = LinearGradient(12f, 128f, 244f, 128f, intArrayOf(rgba(234, 88, 12, 0), rgb(0xFF9F1C), rgb(0xFFFBEB), rgb(0xF97316), rgba(234, 88, 12, 0)), floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawOval(RectF(10f, 114f, 246f, 142f), disk)
        c.drawOval(RectF(40f, 123f, 216f, 133f), fillPaint(rgba(255, 255, 255, 210)))
        c.restore()
    }

    private fun galaxy(c: Canvas) {
        sky(c, rgb(0x3B0764), rgb(0x070014), 10, 42)
        c.save()
        c.translate(128f, 128f)
        c.rotate(-20f)
        nebulaGlow(c, 0f, 0f, 118f, rgba(168, 85, 247, 85))
        nebulaGlow(c, 0f, 0f, 74f, rgba(56, 189, 248, 70))
        val rnd = Random(11)
        val p = fillPaint()
        for (arm in 0..1) {
            for (i in 0 until 340) {
                val t = i / 340.0
                val a = arm * Math.PI + t * 3.6 * Math.PI
                val rad = 8.0 + t * 108.0
                val jitter = rnd.nextGaussian() * (3.5 + t * 11.0)
                val x = (cos(a) * rad + jitter).toFloat()
                val y = (sin(a) * rad * 0.62 + jitter * 0.5).toFloat()
                val r = (0.8 + rnd.nextDouble() * (2.1 - t * 1.1)).toFloat()
                val alpha = (240 - t * 165).toInt().coerceAtLeast(25)
                p.color = when {
                    i % 5 == 0 -> rgba(255, 190, 245, alpha)
                    i % 3 == 0 -> rgba(150, 225, 255, alpha)
                    else -> rgba(255, 242, 220, alpha)
                }
                c.drawCircle(x, y, r, p)
            }
        }
        nebulaGlow(c, 0f, 0f, 42f, rgba(255, 230, 200, 225))
        sparkle(c, 0f, 0f, 18f, Color.WHITE)
        c.restore()
    }

    private fun satellite(c: Canvas) {
        sky(c, rgb(0x1E3A5F), rgb(0x060D1A), 12, 38)
        nebulaGlow(c, 38f, 248f, 120f, rgba(56, 189, 248, 120))
        c.drawCircle(26f, 286f, 118f, fillPaint(rgb(0x0B2545)))
        c.drawCircle(26f, 286f, 118f, strokePaint(rgba(125, 211, 252, 160), 3f))
        c.save()
        c.rotate(-28f, 128f, 120f)
        for (s in intArrayOf(-1, 1)) {
            val x = if (s < 0) 18f else 162f
            c.drawRoundRect(RectF(x, 96f, x + 76f, 144f), 6f, 6f, fillPaint().apply {
                shader = LinearGradient(x, 96f, x + 76f, 144f, rgb(0x38BDF8), rgb(0x1E3A8A), Shader.TileMode.CLAMP)
            })
            val grid = strokePaint(rgba(186, 230, 253, 175), 1.6f)
            for (k in 1..3) c.drawLine(x + k * 19f, 96f, x + k * 19f, 144f, grid)
            c.drawLine(x, 120f, x + 76f, 120f, grid)
            c.drawLine(if (s < 0) 94f else 162f, 120f, if (s < 0) 104f else 152f, 120f, strokePaint(rgb(0xCBD5E1), 4.5f))
        }
        c.drawRoundRect(RectF(102f, 90f, 154f, 150f), 10f, 10f, fillPaint().apply {
            shader = LinearGradient(102f, 90f, 154f, 150f, intArrayOf(rgb(0xFEF08A), rgb(0xEAB308), rgb(0x854D0E)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(128f, 120f, 10f, fillPaint(rgb(0x475569)))
        c.drawCircle(128f, 120f, 5f, fillPaint(rgb(0x38BDF8)))
        c.drawArc(RectF(106f, 50f, 150f, 86f), 0f, 180f, true, fillPaint(rgb(0xE2E8F0)))
        c.drawLine(128f, 68f, 128f, 90f, strokePaint(rgb(0xCBD5E1), 3.5f))
        c.restore()
        sparkle(c, 206f, 56f, 10f, rgba(255, 255, 255, 220))
    }

    private fun constellation(c: Canvas) {
        sky(c, rgb(0x164E63), rgb(0x040F17), 13, 56)
        nebulaGlow(c, 146f, 122f, 118f, rgba(56, 189, 248, 55))
        val pts = arrayOf(floatArrayOf(48f, 174f), floatArrayOf(90f, 118f), floatArrayOf(138f, 134f), floatArrayOf(178f, 82f), floatArrayOf(212f, 116f), floatArrayOf(152f, 198f))
        for (l in arrayOf(intArrayOf(0, 1), intArrayOf(1, 2), intArrayOf(2, 3), intArrayOf(3, 4), intArrayOf(2, 5))) {
            glowLine(c, pts[l[0]][0], pts[l[0]][1], pts[l[1]][0], pts[l[1]][1], 2f, rgba(125, 211, 252, 110), rgba(224, 242, 254, 200))
        }
        for (i in pts.indices) {
            val rr = if (i == 3) 20f else 12f
            nebulaGlow(c, pts[i][0], pts[i][1], rr * 2.1f, rgba(255, 236, 179, 170))
            sparkle(c, pts[i][0], pts[i][1], rr, if (i == 3) Color.WHITE else rgb(0xFEF3C7))
        }
    }

    // ---------------------------------------------------------------- 12..29 Cinema collection

    private fun hal9000(c: Canvas) {
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), intArrayOf(rgb(0x181A20), rgb(0x0B0C10), rgb(0x050608)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(128f, 128f, 94f, fillPaint().apply {
            shader = LinearGradient(36f, 36f, 220f, 220f, intArrayOf(rgb(0xE2E8F0), rgb(0x64748B), rgb(0x1E293B), rgb(0x94A3B8)), floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(128f, 128f, 82f, fillPaint(rgb(0x0A0B0E)))
        c.drawCircle(128f, 128f, 76f, fillPaint(rgb(0x334155)))
        c.drawCircle(128f, 128f, 70f, fillPaint().apply {
            shader = RadialGradient(128f, 128f, 70f,
                intArrayOf(rgb(0xFFFBEB), rgb(0xFDE047), rgb(0xEF4444), rgb(0x7F1D1D), rgb(0x140304)),
                floatArrayOf(0f, 0.14f, 0.36f, 0.68f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(128f, 128f, 42f, strokePaint(rgba(255, 90, 60, 95), 2f))
        c.drawArc(RectF(72f, 72f, 184f, 184f), 196f, 52f, false, strokePaint(rgba(255, 255, 255, 130), 5.5f))
        c.drawArc(RectF(80f, 80f, 176f, 176f), 12f, 38f, false, strokePaint(rgba(255, 255, 255, 55), 3f))
    }

    private fun monolith(c: Canvas) {
        sky(c, rgb(0x131C3A), rgb(0x03050B), 2001, 46)
        nebulaGlow(c, 128f, 66f, 92f, rgba(255, 210, 125, 105))
        ball(c, 128f, 68f, 66f, rgb(0xFEF3C7), rgb(0x93C5FD), rgb(0x1E3A8A))
        c.drawCircle(128f, 84f, 62f, fillPaint(rgb(0x050814)))
        nebulaGlow(c, 128f, 52f, 42f, rgba(255, 245, 200, 210))
        sparkle(c, 128f, 52f, 24f, Color.WHITE)
        val ground = Path().apply { moveTo(0f, 212f); quadTo(68f, 198f, 128f, 204f); quadTo(192f, 196f, 256f, 214f); lineTo(256f, 256f); lineTo(0f, 256f); close() }
        c.drawPath(ground, fillPaint().apply { shader = LinearGradient(0f, 196f, 0f, 256f, rgb(0x334155), rgb(0x0B0F1A), Shader.TileMode.CLAMP) })
        c.drawRect(98f, 66f, 158f, 218f, fillPaint(rgb(0x040508)))
        c.drawRect(98f, 66f, 158f, 218f, strokePaint(rgba(255, 245, 215, 170), 2f))
        c.drawRect(99f, 67f, 121f, 217f, fillPaint(rgba(255, 255, 255, 24)))
    }

    private fun xenomorph(c: Canvas) {
        sky(c, rgb(0x093829), rgb(0x020A08), 1979, 18)
        nebulaGlow(c, 184f, 82f, 120f, rgba(16, 185, 129, 95))
        nebulaGlow(c, 74f, 196f, 110f, rgba(74, 222, 128, 65))
        val tubes = strokePaint(rgb(0x0B1512), 11f)
        c.drawLine(92f, 162f, 54f, 192f, tubes)
        c.drawLine(104f, 182f, 72f, 214f, tubes)
        val dome = Path().apply {
            moveTo(192f, 182f); cubicTo(212f, 148f, 214f, 108f, 182f, 78f)
            cubicTo(146f, 44f, 72f, 46f, 38f, 76f); cubicTo(24f, 90f, 32f, 118f, 62f, 128f)
            cubicTo(94f, 138f, 112f, 158f, 122f, 198f); lineTo(154f, 206f)
            cubicTo(168f, 206f, 182f, 196f, 192f, 182f); close()
        }
        c.drawPath(dome, fillPaint().apply {
            shader = LinearGradient(38f, 56f, 208f, 198f, intArrayOf(rgb(0x1E2926), rgb(0x090E0D), rgb(0x020404)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        })
        val sheen = Path().apply {
            moveTo(52f, 76f); cubicTo(92f, 54f, 150f, 56f, 182f, 86f)
            cubicTo(156f, 72f, 102f, 72f, 62f, 92f); close()
        }
        c.drawPath(sheen, fillPaint().apply { shader = LinearGradient(52f, 62f, 186f, 86f, rgba(110, 231, 183, 180), rgba(52, 211, 153, 60), Shader.TileMode.CLAMP) })
        val jaw = Path().apply { moveTo(154f, 168f); lineTo(194f, 160f); lineTo(188f, 174f); lineTo(156f, 178f); close() }
        c.drawPath(jaw, fillPaint(rgb(0xE2E8F0)))
        for (i in 0 until 4) c.drawLine(162f + i * 8f, 162f, 160f + i * 8f, 178f, strokePaint(rgb(0x040706), 2f))
        c.drawPath(dome, strokePaint(rgba(74, 222, 128, 140), 2f))
    }

    private fun ovomorph(c: Canvas) {
        sky(c, rgb(0x0B3B2B), rgb(0x020907), 1986, 0)
        nebulaGlow(c, 128f, 92f, 118f, rgba(34, 197, 94, 120))
        nebulaGlow(c, 128f, 84f, 58f, rgba(134, 239, 172, 225))
        val pod = Path().apply {
            moveTo(128f, 56f); cubicTo(188f, 66f, 206f, 146f, 184f, 212f)
            cubicTo(164f, 236f, 92f, 236f, 72f, 212f); cubicTo(50f, 146f, 68f, 66f, 128f, 56f); close()
        }
        c.drawPath(pod, fillPaint().apply {
            shader = RadialGradient(128f, 96f, 130f, intArrayOf(rgb(0x2F4F3E), rgb(0x162920), rgb(0x060E0B)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        nebulaGlow(c, 128f, 84f, 46f, rgba(134, 239, 172, 230))
        val petalP = fillPaint().apply { shader = LinearGradient(128f, 52f, 128f, 118f, rgb(0x3F6A4E), rgb(0x11241B), Shader.TileMode.CLAMP) }
        val petalL = Path().apply { moveTo(128f, 106f); quadTo(92f, 92f, 70f, 66f); quadTo(94f, 56f, 118f, 82f); close() }
        val petalR = Path().apply { moveTo(128f, 106f); quadTo(164f, 92f, 186f, 66f); quadTo(162f, 56f, 138f, 82f); close() }
        c.drawPath(petalL, petalP); c.drawPath(petalR, petalP)
        val rim = strokePaint(rgba(134, 239, 172, 150), 1.8f)
        c.drawPath(petalL, rim); c.drawPath(petalR, rim)
        for (sp in arrayOf(floatArrayOf(128f, 44f, 3.2f), floatArrayOf(114f, 54f, 2.2f), floatArrayOf(142f, 52f, 2.5f), floatArrayOf(124f, 66f, 2.0f), floatArrayOf(136f, 38f, 1.8f))) {
            nebulaGlow(c, sp[0], sp[1], sp[2] * 3.5f, rgba(134, 239, 172, 160))
            c.drawCircle(sp[0], sp[1], sp[2], fillPaint(rgb(0xECFDF5)))
        }
    }

    private fun bladeRunner(c: Canvas) {
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), intArrayOf(rgb(0x0B0820), rgb(0x2A0B3B), rgb(0x091A2E)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        nebulaGlow(c, 64f, 92f, 105f, rgba(236, 72, 153, 125))
        nebulaGlow(c, 198f, 108f, 105f, rgba(34, 211, 238, 120))
        val pyr = Path().apply { moveTo(24f, 210f); lineTo(82f, 92f); lineTo(132f, 92f); lineTo(190f, 210f); close() }
        c.drawPath(pyr, fillPaint(rgb(0x090814)))
        c.drawRect(0f, 120f, 44f, 256f, fillPaint(rgb(0x090814)))
        c.drawRect(204f, 104f, 256f, 256f, fillPaint(rgb(0x090814)))
        val r = Random(2049)
        for (i in 0 until 38) {
            val rx = r.nextInt(SIZE).toFloat(); val ry = r.nextInt(SIZE).toFloat()
            c.drawLine(rx, ry, rx - 6f, ry + 22f, strokePaint(if (i % 2 == 0) rgba(34, 211, 238, 65) else rgba(244, 114, 182, 65), 1.3f))
        }
        val uni = Path().apply {
            moveTo(188f, 52f); lineTo(164f, 92f); lineTo(198f, 110f); lineTo(168f, 120f)
            lineTo(156f, 154f); lineTo(176f, 214f); lineTo(156f, 214f); lineTo(136f, 168f)
            lineTo(94f, 168f); lineTo(74f, 214f); lineTo(54f, 214f); lineTo(72f, 152f)
            lineTo(44f, 146f); lineTo(76f, 126f); lineTo(126f, 122f); lineTo(146f, 86f); close()
        }
        c.drawPath(uni, fillPaint().apply {
            shader = LinearGradient(54f, 52f, 198f, 214f, intArrayOf(rgb(0xF8FAFC), rgb(0x67E8F9), rgb(0xF472B6)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        val fold = strokePaint(rgba(15, 23, 42, 130), 2f)
        c.drawLine(146f, 86f, 156f, 154f, fold)
        c.drawLine(126f, 122f, 136f, 168f, fold)
        c.drawLine(76f, 126f, 94f, 168f, fold)
        c.drawPath(uni, strokePaint(rgba(255, 255, 255, 210), 1.6f))
    }

    private fun starfleet(c: Canvas) {
        sky(c, rgb(0x163A70), rgb(0x040B1C), 1701, 44)
        val r = Random(1701)
        for (i in 0 until 24) {
            val ang = r.nextDouble() * Math.PI * 2
            val d1 = 44.0 + r.nextDouble() * 48.0
            val d2 = d1 + 24.0 + r.nextDouble() * 44.0
            c.drawLine(128f + (cos(ang) * d1).toFloat(), 128f + (sin(ang) * d1).toFloat(),
                128f + (cos(ang) * d2).toFloat(), 128f + (sin(ang) * d2).toFloat(),
                strokePaint(rgba(147, 197, 253, 55 + r.nextInt(95)), 1.6f))
        }
        c.drawOval(RectF(62f, 82f, 194f, 174f), strokePaint(rgb(0xCBD5E1), 12f))
        val delta = Path().apply {
            moveTo(128f, 30f); quadTo(164f, 118f, 186f, 210f)
            quadTo(148f, 166f, 124f, 162f); quadTo(96f, 164f, 70f, 218f)
            quadTo(96f, 124f, 128f, 30f); close()
        }
        c.drawPath(delta, fillPaint().apply {
            shader = LinearGradient(74f, 30f, 186f, 218f, intArrayOf(rgb(0xFEF08A), rgb(0xEAB308), rgb(0x92400E)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawPath(delta, strokePaint(rgba(254, 249, 195, 210), 2f))
        sparkle(c, 128f, 42f, 18f, Color.WHITE)
    }

    private fun starship(c: Canvas) {
        sky(c, rgb(0x1E2F6B), rgb(0x050919), 1702, 48)
        nebulaGlow(c, 182f, 74f, 108f, rgba(96, 165, 250, 95))
        c.save()
        c.rotate(-32f, 128f, 128f)
        glowLine(c, 12f, 92f, 92f, 92f, 3.5f, rgb(0x38BDF8), rgb(0xE0F2FE))
        glowLine(c, 12f, 164f, 92f, 164f, 3.5f, rgb(0x38BDF8), rgb(0xE0F2FE))
        val pylon = strokePaint(rgb(0x94A3B8), 7f)
        c.drawLine(98f, 128f, 114f, 92f, pylon)
        c.drawLine(98f, 128f, 114f, 164f, pylon)
        for (ny in floatArrayOf(84f, 156f)) {
            c.drawRoundRect(RectF(68f, ny, 154f, ny + 16f), 8f, 8f, fillPaint(rgb(0xCBD5E1)))
            c.drawRoundRect(RectF(78f, ny + 4f, 130f, ny + 12f), 4f, 4f, fillPaint(rgb(0x38BDF8)))
            c.drawCircle(149f, ny + 8f, 7f, fillPaint(rgb(0xEF4444)))
        }
        c.drawRoundRect(RectF(86f, 116f, 160f, 140f), 12f, 12f, fillPaint(rgb(0x94A3B8)))
        c.drawCircle(154f, 128f, 7f, fillPaint(rgb(0x38BDF8)))
        ball(c, 182f, 128f, 46f, Color.WHITE, rgb(0xCBD5E1), rgb(0x64748B))
        c.drawCircle(182f, 128f, 30f, strokePaint(rgba(71, 85, 105, 110), 1.8f))
        c.drawCircle(182f, 128f, 10f, fillPaint(rgba(71, 85, 105, 140)))
        c.restore()
    }

    private fun twinSuns(c: Canvas) {
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), intArrayOf(rgb(0x1E1038), rgb(0x882442), rgb(0xE86A2C), rgb(0xF6B352)), floatArrayOf(0f, 0.36f, 0.68f, 1f), Shader.TileMode.CLAMP)
        })
        nebulaGlow(c, 152f, 80f, 74f, rgba(255, 242, 180, 165))
        ball(c, 152f, 80f, 34f, Color.WHITE, rgb(0xFEF08A), rgb(0xF59E0B))
        nebulaGlow(c, 102f, 134f, 68f, rgba(255, 120, 60, 155))
        ball(c, 102f, 134f, 26f, rgb(0xFFEDD5), rgb(0xFB923C), rgb(0xDC2626))
        val d1 = Path().apply { moveTo(0f, 182f); quadTo(96f, 152f, 190f, 178f); quadTo(226f, 188f, 256f, 174f); lineTo(256f, 256f); lineTo(0f, 256f); close() }
        c.drawPath(d1, fillPaint(rgb(0x3D1320)))
        val d2 = Path().apply { moveTo(0f, 198f); quadTo(72f, 184f, 146f, 206f); quadTo(208f, 222f, 256f, 194f); lineTo(256f, 256f); lineTo(0f, 256f); close() }
        c.drawPath(d2, fillPaint(rgb(0x14060B)))
        c.drawArc(RectF(166f, 176f, 212f, 212f), 180f, 180f, true, fillPaint(rgb(0x14060B)))
        c.drawLine(58f, 154f, 58f, 200f, strokePaint(rgb(0x14060B), 3f))
    }

    private fun lightsabers(c: Canvas) {
        sky(c, rgb(0x171426), rgb(0x04040A), 1977, 32)
        nebulaGlow(c, 82f, 82f, 105f, rgba(56, 189, 248, 85))
        nebulaGlow(c, 174f, 82f, 105f, rgba(239, 68, 68, 85))
        glowLine(c, 74f, 188f, 212f, 42f, 6.5f, rgb(0x38BDF8), Color.WHITE)
        glowLine(c, 182f, 188f, 44f, 42f, 6.5f, rgb(0xEF4444), Color.WHITE)
        c.drawLine(74f, 188f, 44f, 220f, strokePaint(rgb(0x94A3B8), 11f))
        c.drawLine(182f, 188f, 212f, 220f, strokePaint(rgb(0x94A3B8), 11f))
        nebulaGlow(c, 128f, 131f, 46f, rgba(255, 255, 255, 225))
        sparkle(c, 128f, 131f, 30f, Color.WHITE)
    }

    private fun darkHelmet(c: Canvas) {
        sky(c, rgb(0x3B0810), rgb(0x060408), 1980, 24)
        nebulaGlow(c, 206f, 118f, 116f, rgba(239, 68, 68, 125))
        nebulaGlow(c, 52f, 118f, 96f, rgba(56, 189, 248, 70))
        val h = Path().apply {
            moveTo(128f, 34f); cubicTo(182f, 34f, 198f, 86f, 204f, 134f); lineTo(222f, 196f)
            quadTo(184f, 214f, 158f, 214f); lineTo(128f, 224f); lineTo(98f, 214f)
            quadTo(72f, 214f, 34f, 196f); lineTo(52f, 134f); cubicTo(58f, 86f, 74f, 34f, 128f, 34f); close()
        }
        c.drawPath(h, fillPaint().apply {
            shader = LinearGradient(44f, 34f, 212f, 218f, intArrayOf(rgb(0x272A34), rgb(0x0B0C10), rgb(0x1B090C)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(RectF(70f, 116f, 186f, 128f), 6f, 6f, fillPaint(rgb(0x334155)))
        val eyeL = Path().apply { moveTo(78f, 130f); lineTo(120f, 136f); lineTo(116f, 152f); lineTo(84f, 146f); close() }
        val eyeR = Path().apply { moveTo(178f, 130f); lineTo(136f, 136f); lineTo(140f, 152f); lineTo(172f, 146f); close() }
        c.drawPath(eyeL, fillPaint(rgb(0x020305))); c.drawPath(eyeR, fillPaint(rgb(0x020305)))
        c.drawPath(eyeR, strokePaint(rgba(239, 68, 68, 150), 1.6f))
        c.drawPath(eyeL, strokePaint(rgba(125, 211, 252, 110), 1.6f))
        val grille = Path().apply { moveTo(128f, 158f); lineTo(160f, 204f); lineTo(96f, 204f); close() }
        c.drawPath(grille, fillPaint(rgb(0x1E293B)))
        for (gx in intArrayOf(110, 120, 128, 136, 146)) {
            val topY = 162f + abs(gx - 128) * 10f / 16f
            c.drawLine(gx.toFloat(), topY, gx.toFloat(), 200f, strokePaint(rgb(0x94A3B8), 2.6f))
        }
        c.drawLine(204f, 134f, 222f, 196f, strokePaint(rgba(248, 113, 113, 155), 2.2f))
    }

    private fun gothamSignal(c: Canvas) {
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), intArrayOf(rgb(0x070B18), rgb(0x1A2238), rgb(0x0B0E17)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        })
        val beam = Path().apply { moveTo(34f, 256f); lineTo(84f, 72f); lineTo(208f, 138f); lineTo(94f, 256f); close() }
        c.drawPath(beam, fillPaint().apply { shader = LinearGradient(132f, 108f, 48f, 256f, rgba(254, 240, 138, 135), rgba(254, 240, 138, 20), Shader.TileMode.CLAMP) })
        nebulaGlow(c, 136f, 112f, 92f, rgba(250, 204, 21, 145))
        c.drawOval(RectF(66f, 62f, 206f, 162f), fillPaint().apply {
            shader = RadialGradient(136f, 112f, 70f, intArrayOf(rgb(0xFEF9C3), rgb(0xFACC15), rgba(234, 179, 8, 210)), floatArrayOf(0f, 0.78f, 1f), Shader.TileMode.CLAMP)
        })
        val bat = Path().apply {
            moveTo(136f, 94f); lineTo(142f, 84f); lineTo(146f, 98f); quadTo(166f, 98f, 192f, 86f)
            quadTo(186f, 114f, 170f, 126f); quadTo(156f, 118f, 148f, 132f); quadTo(140f, 126f, 136f, 142f)
            quadTo(132f, 126f, 124f, 132f); quadTo(116f, 118f, 102f, 126f); quadTo(86f, 114f, 80f, 86f)
            quadTo(106f, 98f, 126f, 98f); lineTo(130f, 84f); lineTo(136f, 94f); close()
        }
        c.drawPath(bat, fillPaint(rgb(0x090B12)))
        c.drawRect(0f, 210f, 36f, 256f, fillPaint(rgb(0x05070E)))
        c.drawRect(42f, 194f, 68f, 256f, fillPaint(rgb(0x05070E)))
        c.drawRect(182f, 188f, 214f, 256f, fillPaint(rgb(0x05070E)))
        c.drawRect(218f, 206f, 256f, 256f, fillPaint(rgb(0x05070E)))
    }

    private fun manOfSteel(c: Canvas) {
        sky(c, rgb(0x1D4ED8), rgb(0x071333), 1938, 36)
        nebulaGlow(c, 128f, 124f, 118f, rgba(239, 68, 68, 85))
        val shield = Path().apply { moveTo(64f, 58f); lineTo(192f, 58f); lineTo(222f, 106f); lineTo(128f, 214f); lineTo(34f, 106f); close() }
        c.drawPath(shield, fillPaint().apply {
            shader = LinearGradient(34f, 58f, 222f, 214f, intArrayOf(rgb(0xEF4444), rgb(0xB91C1C), rgb(0x7F1D1D)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        val inner = Path().apply { moveTo(74f, 72f); lineTo(182f, 72f); lineTo(204f, 106f); lineTo(128f, 194f); lineTo(52f, 106f); close() }
        c.drawPath(inner, fillPaint().apply {
            shader = LinearGradient(52f, 72f, 204f, 194f, intArrayOf(rgb(0xFEF08A), rgb(0xFACC15), rgb(0xCA8A04)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        c.save(); c.clipPath(inner)
        val curve = Path().apply {
            moveTo(176f, 84f); cubicTo(120f, 62f, 68f, 92f, 104f, 114f)
            cubicTo(148f, 134f, 184f, 154f, 122f, 178f); quadTo(96f, 186f, 78f, 168f)
        }
        c.drawPath(curve, strokePaint(rgb(0xDC2626), 24f))
        c.restore()
        c.drawPath(shield, strokePaint(rgba(254, 226, 226, 170), 3f))
    }

    private fun arcReactor(c: Canvas) {
        sky(c, rgb(0x0B243B), rgb(0x030711), 2008, 0)
        nebulaGlow(c, 128f, 128f, 126f, rgba(34, 211, 238, 155))
        c.drawCircle(128f, 128f, 96f, fillPaint(rgb(0x334155)))
        c.drawCircle(128f, 128f, 84f, fillPaint(rgb(0x06101D)))
        c.drawCircle(128f, 128f, 78f, fillPaint().apply {
            shader = RadialGradient(128f, 128f, 80f, intArrayOf(rgb(0x38BDF8), Color.WHITE, rgb(0x67E8F9), rgba(6, 182, 212, 180)), floatArrayOf(0.48f, 0.72f, 0.92f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(128f, 128f, 48f, fillPaint(rgb(0x081726)))
        c.save()
        for (i in 0 until 10) {
            c.drawRoundRect(RectF(121f, 46f, 135f, 80f), 4f, 4f, fillPaint(rgb(0x334155)))
            c.drawRect(123f, 52f, 133f, 56f, fillPaint(rgb(0xD97706)))
            c.drawRect(123f, 68f, 133f, 72f, fillPaint(rgb(0xD97706)))
            c.rotate(36f, 128f, 128f)
        }
        c.restore()
        nebulaGlow(c, 128f, 128f, 44f, rgba(103, 232, 249, 230))
        ball(c, 128f, 128f, 24f, Color.WHITE, rgb(0xBAE6FD), rgb(0x0284C7))
        c.drawCircle(128f, 128f, 30f, strokePaint(rgb(0x334155), 3f))
    }

    private fun webSlinger(c: Canvas) {
        sky(c, rgb(0x7F1D1D), rgb(0x1A0408), 1962, 0)
        val mask = RectF(32f, 20f, 224f, 236f)
        c.drawOval(mask, fillPaint().apply {
            shader = RadialGradient(112f, 92f, 140f, intArrayOf(rgb(0xEF4444), rgb(0xDC2626), rgb(0x7F1D1D)), floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
        })
        c.save()
        c.clipPath(Path().apply { addOval(mask, Path.Direction.CW) })
        val web = strokePaint(rgba(15, 10, 15, 165), 2.6f)
        for (i in 0 until 12) {
            val ang = Math.toRadians(i * 30.0)
            c.drawLine(128f, 122f, 128f + (cos(ang) * 140).toFloat(), 122f + (sin(ang) * 140).toFloat(), web)
        }
        for (rad in floatArrayOf(34f, 64f, 96f, 128f)) c.drawCircle(128f, 122f, rad, web)
        c.restore()
        for (s in intArrayOf(-1, 1)) {
            val lens = Path().apply {
                moveTo(128f + s * 14f, 134f); quadTo(128f + s * 36f, 92f, 128f + s * 78f, 86f)
                quadTo(128f + s * 76f, 146f, 128f + s * 28f, 154f); close()
            }
            c.drawPath(lens, strokePaint(rgb(0x090A0F), 16f))
            c.drawPath(lens, fillPaint(Color.WHITE))
        }
    }

    private fun starShield(c: Canvas) {
        sky(c, rgb(0x1E293B), rgb(0x050914), 1941, 18)
        c.drawCircle(128f, 128f, 102f, fillPaint(rgb(0xB91C1C)))
        c.drawCircle(128f, 128f, 82f, fillPaint(rgb(0xE2E8F0)))
        c.drawCircle(128f, 128f, 62f, fillPaint(rgb(0xB91C1C)))
        c.drawCircle(128f, 128f, 42f, fillPaint(rgb(0x1E3A8A)))
        c.drawPath(star5(128f, 128f, 36f, 14f), fillPaint(rgb(0xF8FAFC)))
        c.save()
        c.clipPath(Path().apply { addCircle(128f, 128f, 102f, Path.Direction.CW) })
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(26f, 26f, 230f, 230f,
                intArrayOf(rgba(255, 255, 255, 115), rgba(255, 255, 255, 18), rgba(255, 255, 255, 75), rgba(0, 0, 0, 25), rgba(0, 0, 0, 120)),
                floatArrayOf(0f, 0.35f, 0.5f, 0.65f, 1f), Shader.TileMode.CLAMP)
        })
        c.restore()
    }

    private fun arrakis(c: Canvas) {
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), intArrayOf(rgb(0x3B1306), rgb(0xB45309), rgb(0xF59E0B), rgb(0xFDE68A)), floatArrayOf(0f, 0.45f, 0.78f, 1f), Shader.TileMode.CLAMP)
        })
        ball(c, 184f, 62f, 26f, rgb(0xFEF3C7), rgb(0xD97706), rgb(0x78350F))
        ball(c, 74f, 54f, 12f, rgb(0xFEF3C7), rgb(0xF59E0B), rgb(0x92400E))
        val worm = Path().apply {
            moveTo(64f, 210f); cubicTo(54f, 118f, 86f, 62f, 134f, 64f)
            cubicTo(182f, 66f, 200f, 128f, 192f, 214f); close()
        }
        c.drawPath(worm, fillPaint(rgb(0x2E1003)))
        c.drawCircle(128f, 124f, 38f, fillPaint(rgb(0x0B0401)))
        val tooth = strokePaint(rgb(0xFDE68A), 2f)
        for (i in 0 until 16) {
            val ang = Math.toRadians(i * 22.5)
            c.drawLine(128f + (cos(ang) * 38).toFloat(), 124f + (sin(ang) * 38).toFloat(),
                128f + (cos(ang) * 20).toFloat(), 124f + (sin(ang) * 20).toFloat(), tooth)
        }
        val dune = Path().apply { moveTo(0f, 186f); quadTo(92f, 166f, 178f, 194f); quadTo(222f, 206f, 256f, 184f); lineTo(256f, 256f); lineTo(0f, 256f); close() }
        c.drawPath(dune, fillPaint(rgb(0x78350F)))
    }

    private fun digitalRain(c: Canvas) {
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), rgb(0x020C06), rgb(0x041F0E), Shader.TileMode.CLAMP)
        })
        val r = Random(1999)
        val p = fillPaint()
        var col = 10
        while (col < SIZE) {
            val head = 36 + r.nextInt(200)
            val len = 40 + r.nextInt(110)
            var y = head - len
            while (y <= head) {
                if (y in 0 until SIZE) {
                    val frac = (y - (head - len)).toFloat() / len
                    val alpha = (frac * 220).toInt().coerceAtLeast(20)
                    p.color = if (y == head) rgba(220, 255, 230, 240) else rgba(34, 197, 94, alpha)
                    val w = 4 + r.nextInt(4)
                    c.drawRoundRect(RectF(col.toFloat(), y.toFloat(), (col + w).toFloat(), (y + 6).toFloat()), 2f, 2f, p)
                }
                y += 10
            }
            col += 14
        }
        nebulaGlow(c, 128f, 134f, 108f, rgba(34, 197, 94, 75))
        c.drawArc(RectF(112f, 118f, 144f, 138f), 195f, 150f, false, strokePaint(rgb(0x94A3B8), 4f))
        for (s in intArrayOf(-1, 1)) {
            val rect = RectF(if (s < 0) 34f else 138f, 104f, if (s < 0) 118f else 222f, 156f)
            c.drawRoundRect(rect, 22f, 22f, fillPaint(rgb(0x06120B)))
            c.drawRoundRect(rect, 22f, 22f, strokePaint(rgba(74, 222, 128, 175), 2.6f))
            c.drawRoundRect(RectF(if (s < 0) 48f else 152f, 114f, if (s < 0) 76f else 180f, 121f), 4f, 4f, fillPaint(rgba(134, 239, 172, 120)))
        }
    }

    private fun timeMachine(c: Canvas) {
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), fillPaint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), intArrayOf(rgb(0x0A0A24), rgb(0x1E1B4B), rgb(0x090814)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        nebulaGlow(c, 128f, 118f, 116f, rgba(56, 189, 248, 100))
        glowLine(c, 28f, 76f, 84f, 104f, 2.2f, rgb(0x38BDF8), Color.WHITE)
        glowLine(c, 84f, 104f, 56f, 134f, 2.2f, rgb(0x38BDF8), Color.WHITE)
        glowLine(c, 228f, 70f, 176f, 104f, 2.2f, rgb(0x38BDF8), Color.WHITE)
        glowLine(c, 176f, 104f, 202f, 136f, 2.2f, rgb(0x38BDF8), Color.WHITE)
        val fireP = fillPaint().apply { shader = LinearGradient(128f, 174f, 128f, 256f, rgb(0xFEF08A), rgb(0xEA580C), Shader.TileMode.CLAMP) }
        c.drawPath(Path().apply { moveTo(64f, 176f); lineTo(94f, 176f); lineTo(54f, 256f); lineTo(14f, 256f); close() }, fireP)
        c.drawPath(Path().apply { moveTo(162f, 176f); lineTo(192f, 176f); lineTo(242f, 256f); lineTo(202f, 256f); close() }, fireP)
        val car = Path().apply { moveTo(54f, 172f); lineTo(64f, 128f); lineTo(90f, 96f); lineTo(166f, 96f); lineTo(192f, 128f); lineTo(202f, 172f); close() }
        c.drawPath(car, fillPaint().apply {
            shader = LinearGradient(54f, 96f, 202f, 172f, intArrayOf(rgb(0xE2E8F0), rgb(0x94A3B8), rgb(0x334155)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(RectF(88f, 104f, 168f, 130f), 6f, 6f, fillPaint(rgb(0x0F172A)))
        c.drawRoundRect(RectF(62f, 138f, 194f, 162f), 6f, 6f, fillPaint(rgb(0x0F172A)))
        c.drawRoundRect(RectF(66f, 144f, 100f, 154f), 4f, 4f, fillPaint(rgb(0xEF4444)))
        c.drawRoundRect(RectF(156f, 144f, 190f, 154f), 4f, 4f, fillPaint(rgb(0xEF4444)))
        c.drawRoundRect(RectF(104f, 144f, 118f, 154f), 3f, 3f, fillPaint(rgb(0xF59E0B)))
        c.drawRoundRect(RectF(138f, 144f, 152f, 154f), 3f, 3f, fillPaint(rgb(0xF59E0B)))
        glowLine(c, 82f, 132f, 174f, 132f, 2.8f, rgb(0x38BDF8), rgb(0xE0F2FE))
    }
}
