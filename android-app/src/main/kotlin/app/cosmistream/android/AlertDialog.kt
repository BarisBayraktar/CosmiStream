package app.cosmistream.android

import android.content.Context
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog as AppCompatDialog
import androidx.core.content.ContextCompat
import app.cosmistream.theme.AppTheme
import kotlin.math.abs

/**
 * CosmiStream's unified, theme-aware dialog system for Android and Android TV.
 *
 * Drop-in replacement for [AppCompatDialog.Builder]: every dialog in the app automatically inherits the active
 * CosmiStream palette (dark & light themes), rounded cosmic card geometry, subtle top accent glow, hairline-separated
 * footer bar, pill buttons (with automatic danger styling for destructive verbs), modern single-/multi-choice rows,
 * responsive phone/TV sizing, and crisp D-pad focus navigation.
 */
internal object AlertDialog {
    const val BUTTON_POSITIVE = DialogInterface.BUTTON_POSITIVE
    const val BUTTON_NEGATIVE = DialogInterface.BUTTON_NEGATIVE
    const val BUTTON_NEUTRAL = DialogInterface.BUTTON_NEUTRAL

    private const val PREFS_NAME = "cosmistream_prefs"
    private val DANGER_VERBS = setOf(
        "delete", "remove", "disconnect", "unfollow", "unsubscribe",
        "clear", "reset", "erase", "revoke", "forget", "discard", "wipe"
    )

    internal data class Palette(
        val bg: Int,
        val surface: Int,
        val accent: Int,
        val highlight: Int,
        val text: Int,
        val muted: Int,
        val onAccent: Int,
        val isLight: Boolean,
        val divider: Int,
        val outline: Int,
        val raised: Int,
        val footer: Int,
        val danger: Int,
        val emerald: Int,
        val isTv: Boolean
    )

    internal fun palette(ctx: Context): Palette {
        val prefs = runCatching { ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
        val themeId = prefs?.getString("theme_id", AppTheme.DEFAULT_ID) ?: AppTheme.DEFAULT_ID
        val custom = prefs?.getStringSet("custom_themes", emptySet()).orEmpty()
            .mapNotNull { runCatching { AppTheme.fromJson(it) }.getOrNull() }
        val theme = (AppTheme.BUILT_IN + custom).firstOrNull { it.id == themeId } ?: AppTheme.BUILT_IN.first()

        val bg = Color.parseColor(theme.backgroundHex)
        val surface = Color.parseColor(theme.surfaceHex)
        val accent = prefs?.let { ProfileData.accent(it) } ?: Color.parseColor(theme.accentHex)
        val highlight = Color.parseColor(theme.secondaryAccentHex)
        val text = Color.parseColor(theme.textHex)
        val muted = Color.parseColor(theme.mutedTextHex)
        val isLight = isLightColor(surface)
        val onAccent = if (isLightColor(accent)) Color.parseColor("#0B132B") else Color.WHITE
        val divider = blend(surface, text, if (isLight) 0.11f else 0.09f)
        val outline = blend(surface, text, if (isLight) 0.18f else 0.15f)
        val raised = blend(surface, text, if (isLight) 0.05f else 0.07f)
        val footer = if (isLight) blend(surface, text, 0.045f) else blend(surface, bg, 0.42f)

        val isTv = if (BuildConfig.TV_BUILD) true else when (prefs?.getString("ui_mode", "auto")) {
            "tv" -> true
            "mobile" -> false
            else -> {
                val mode = ctx.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
                mode == Configuration.UI_MODE_TYPE_TELEVISION ||
                    ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            }
        }
        return Palette(
            bg = bg, surface = surface, accent = accent, highlight = highlight,
            text = text, muted = muted, onAccent = onAccent, isLight = isLight,
            divider = divider, outline = outline, raised = raised, footer = footer,
            danger = Color.parseColor("#EB5C6C"), emerald = Color.parseColor("#38C98E"),
            isTv = isTv
        )
    }

    internal fun isLightColor(c: Int): Boolean =
        (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0 > 0.52

    internal fun withAlpha(c: Int, a: Int): Int =
        Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    internal fun blend(a: Int, b: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        )
    }

    internal fun cardBackground(ctx: Context, pal: Palette, glowColor: Int = pal.accent, radiusDp: Int = 24): Drawable {
        val r = radiusDp * ctx.resources.displayMetrics.density
        val stroke = (1 * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val base = GradientDrawable().apply {
            setColor(pal.surface)
            cornerRadius = r
            setStroke(stroke, pal.outline)
        }
        val glowAlpha = if (pal.isLight) 24 else 38
        val glow = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(withAlpha(glowColor, glowAlpha), withAlpha(glowColor, glowAlpha / 4), Color.TRANSPARENT)
        ).apply {
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        val layer = LayerDrawable(arrayOf(base, glow))
        val glowH = (110 * ctx.resources.displayMetrics.density).toInt()
        layer.setLayerInset(1, stroke, stroke, stroke, 0)
        if (Build.VERSION.SDK_INT >= 23) {
            layer.setLayerHeight(1, glowH)
            layer.setLayerGravity(1, Gravity.TOP or Gravity.FILL_HORIZONTAL)
        }
        return layer
    }

    internal fun footerBackground(ctx: Context, pal: Palette, radiusDp: Int = 24): Drawable {
        val r = radiusDp * ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(pal.footer)
            cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
        }
    }

    private fun isDangerLabel(raw: CharSequence?): Boolean {
        val s = raw?.toString()?.trim()?.lowercase() ?: return false
        val firstWord = s.split(' ', '·', '-', '\n').firstOrNull().orEmpty()
        return firstWord in DANGER_VERBS
    }

    class Builder(private val ctx: Context) : AppCompatDialog.Builder(ctx) {
        private var titleText: CharSequence? = null
        private var messageText: CharSequence? = null
        private var items: Array<out CharSequence>? = null
        private var itemsListener: DialogInterface.OnClickListener? = null
        private var singleItems: Array<out CharSequence>? = null
        private var singleChecked: Int = -1
        private var singleListener: DialogInterface.OnClickListener? = null
        private var multiItems: Array<out CharSequence>? = null
        private var multiChecked: BooleanArray? = null
        private var multiListener: DialogInterface.OnMultiChoiceClickListener? = null
        private var adapter: ListAdapter? = null
        private var adapterListener: DialogInterface.OnClickListener? = null
        private var customView: View? = null
        private var customViewRes: Int = 0

        private var posLabel: CharSequence? = null
        private var posRaw: CharSequence? = null
        private var posListener: DialogInterface.OnClickListener? = null
        private var negLabel: CharSequence? = null
        private var negListener: DialogInterface.OnClickListener? = null
        private var neuLabel: CharSequence? = null
        private var neuListener: DialogInterface.OnClickListener? = null

        private var cancelableFlag: Boolean = true
        private var cancelListener: DialogInterface.OnCancelListener? = null
        private var dismissListener: DialogInterface.OnDismissListener? = null

        private fun tr(s: CharSequence?): CharSequence? = if (s is String) AppI18n.t(s) else s

        override fun setTitle(title: CharSequence?): Builder {
            titleText = tr(title)
            super.setTitle(titleText)
            return this
        }

        override fun setTitle(titleId: Int): Builder = setTitle(ctx.getText(titleId))

        override fun setMessage(message: CharSequence?): Builder {
            messageText = tr(message)
            super.setMessage(messageText)
            return this
        }

        override fun setMessage(messageId: Int): Builder = setMessage(ctx.getText(messageId))

        override fun setItems(items: Array<out CharSequence>?, listener: DialogInterface.OnClickListener?): Builder {
            this.items = items?.let { all -> Array<CharSequence>(all.size) { i -> tr(all[i]) ?: "" } }
            this.itemsListener = listener
            this.singleItems = null
            this.multiItems = null
            this.adapter = null
            return this
        }

        override fun setSingleChoiceItems(
            items: Array<out CharSequence>?,
            checkedItem: Int,
            listener: DialogInterface.OnClickListener?
        ): Builder {
            this.singleItems = items
            this.singleChecked = checkedItem
            this.singleListener = listener
            this.items = null
            this.multiItems = null
            this.adapter = null
            return this
        }

        override fun setMultiChoiceItems(
            items: Array<out CharSequence>?,
            checkedItems: BooleanArray?,
            listener: DialogInterface.OnMultiChoiceClickListener?
        ): Builder {
            this.multiItems = items
            this.multiChecked = checkedItems
            this.multiListener = listener
            this.items = null
            this.singleItems = null
            this.adapter = null
            return this
        }

        override fun setAdapter(adapter: ListAdapter?, listener: DialogInterface.OnClickListener?): Builder {
            this.adapter = adapter
            this.adapterListener = listener
            this.items = null
            this.singleItems = null
            this.multiItems = null
            return this
        }

        override fun setView(view: View?): Builder {
            this.customView = view
            this.customViewRes = 0
            return this
        }

        override fun setView(layoutResId: Int): Builder {
            this.customViewRes = layoutResId
            this.customView = null
            return this
        }

        override fun setPositiveButton(text: CharSequence?, listener: DialogInterface.OnClickListener?): Builder {
            posRaw = text
            posLabel = tr(text)
            posListener = listener
            return this
        }

        override fun setPositiveButton(textId: Int, listener: DialogInterface.OnClickListener?): Builder =
            setPositiveButton(ctx.getText(textId), listener)

        override fun setNegativeButton(text: CharSequence?, listener: DialogInterface.OnClickListener?): Builder {
            negLabel = tr(text)
            negListener = listener
            return this
        }

        override fun setNegativeButton(textId: Int, listener: DialogInterface.OnClickListener?): Builder =
            setNegativeButton(ctx.getText(textId), listener)

        override fun setNeutralButton(text: CharSequence?, listener: DialogInterface.OnClickListener?): Builder {
            neuLabel = tr(text)
            neuListener = listener
            return this
        }

        override fun setNeutralButton(textId: Int, listener: DialogInterface.OnClickListener?): Builder =
            setNeutralButton(ctx.getText(textId), listener)

        override fun setCancelable(cancelable: Boolean): Builder {
            cancelableFlag = cancelable
            return this
        }

        override fun setOnCancelListener(onCancelListener: DialogInterface.OnCancelListener?): Builder {
            cancelListener = onCancelListener
            return this
        }

        override fun setOnDismissListener(onDismissListener: DialogInterface.OnDismissListener?): Builder {
            dismissListener = onDismissListener
            return this
        }

        override fun create(): AppCompatDialog {
            val pal = palette(ctx)
            val dangerAction = isDangerLabel(posRaw)
            val dialog = CosmiAlertDialog(ctx, pal)
            dialog.setCancelable(cancelableFlag)
            if (cancelListener != null) dialog.setOnCancelListener(cancelListener)
            if (dismissListener != null) dialog.setOnDismissListener(dismissListener)

            val d = ctx.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * d).toInt()
            fun dpf(v: Float): Float = v * d
            val screenH = ctx.resources.displayMetrics.heightPixels
            val tfReg = Typeface.create("sans-serif", Typeface.NORMAL)
            val tfMed = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val tfBold = Typeface.create("sans-serif", Typeface.BOLD)

            fun rounded(fill: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable =
                GradientDrawable().apply {
                    setColor(fill)
                    cornerRadius = dpf(radiusDp.toFloat())
                    if (strokeColor != null) setStroke(dp(strokeDp).coerceAtLeast(1), strokeColor)
                }

            fun tvFocusFill(fill: Int): Int {
                val base = if (Color.alpha(fill) < 40) pal.surface else fill
                var focused = blend(base, pal.accent, 0.42f)
                val apart = abs(Color.red(focused) - Color.red(base)) +
                    abs(Color.green(focused) - Color.green(base)) +
                    abs(Color.blue(focused) - Color.blue(base))
                if (apart < 56) focused = blend(base, if (isLightColor(base)) Color.BLACK else Color.WHITE, 0.30f)
                return withAlpha(focused, maxOf(Color.alpha(base), 235))
            }

            fun interactive(fill: Int, radiusDp: Int, strokeColor: Int? = null): Drawable {
                val focused = if (pal.isTv) rounded(tvFocusFill(fill), radiusDp)
                else rounded(blend(fill, pal.text, 0.08f), radiusDp, pal.accent, 2)
                val states = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), focused)
                    addState(intArrayOf(android.R.attr.state_pressed), rounded(blend(fill, pal.text, 0.10f), radiusDp, strokeColor))
                    addState(intArrayOf(), rounded(fill, radiusDp, strokeColor))
                }
                if (pal.isTv) return states
                return RippleDrawable(ColorStateList.valueOf(withAlpha(pal.text, 40)), states, rounded(Color.WHITE, radiusDp))
            }

            fun wireTvPop(v: View) {
                if (!pal.isTv) return
                v.isFocusable = true
                v.isFocusableInTouchMode = false
                v.setOnFocusChangeListener { view, hasFocus ->
                    view.animate().cancel()
                    if (Build.VERSION.SDK_INT >= 28) {
                        view.outlineSpotShadowColor = Color.TRANSPARENT
                        view.outlineAmbientShadowColor = Color.TRANSPARENT
                    }
                    view.animate().scaleX(if (hasFocus) 1.03f else 1f).scaleY(if (hasFocus) 1.03f else 1f)
                        .setDuration(100L).start()
                }
            }

            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBackground(ctx, pal, if (dangerAction) pal.danger else pal.accent, 24)
                clipChildren = false
                clipToPadding = false
            }

            val hasTitle = !titleText.isNullOrBlank()
            val hasList = items != null || singleItems != null || multiItems != null || adapter != null
            val resolvedView = customView ?: if (customViewRes != 0) LayoutInflater.from(ctx).inflate(customViewRes, card, false) else null
            val hasButtons = posLabel != null || negLabel != null || neuLabel != null

            // Header
            if (hasTitle) {
                val head = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(22), dp(20), dp(22), dp(if (hasList || resolvedView != null) 14 else 8))
                }
                if (dangerAction) {
                    val badge = FrameLayout(ctx).apply {
                        background = rounded(withAlpha(pal.danger, if (pal.isLight) 30 else 44), 12, withAlpha(pal.danger, 95), 1)
                        val iv = ImageView(ctx).apply {
                            setImageResource(R.drawable.ic_info)
                            setColorFilter(pal.danger)
                        }
                        addView(iv, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                    }
                    head.addView(badge, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
                }
                head.addView(TextView(ctx).apply {
                    text = titleText
                    textSize = if (pal.isTv) 20f else 18.5f
                    setTextColor(pal.text)
                    typeface = tfBold
                    setLineSpacing(0f, 1.15f)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

                if (hasList || resolvedView != null) {
                    card.addView(View(ctx).apply { setBackgroundColor(pal.divider) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)))
                }
            }

            // Message
            if (!messageText.isNullOrBlank()) {
                val msgScroll = object : ScrollView(ctx) {
                    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                        val maxH = (screenH * 0.45f).toInt()
                        super.onMeasure(
                            widthSpec,
                            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) heightSpec
                            else MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)
                        )
                    }
                }.apply {
                    isVerticalScrollBarEnabled = false
                }
                val msgView = TextView(ctx).apply {
                    text = messageText
                    textSize = if (pal.isTv) 15.5f else 14.5f
                    setTextColor(if (hasTitle) pal.muted else pal.text)
                    typeface = tfReg
                    setLineSpacing(0f, 1.3f)
                    setPadding(dp(22), dp(if (hasTitle) 4 else 20), dp(22), dp(if (hasList || resolvedView != null) 12 else 18))
                }
                msgScroll.addView(msgView)
                card.addView(msgScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }

            // First focusable item for TV
            var initialFocus: View? = null

            // Plain items list
            items?.let { arr ->
                val listScroll = boundedScroll(ctx, (screenH * 0.56f).toInt())
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(10), dp(14), dp(12))
                    clipChildren = false
                    clipToPadding = false
                }
                arr.forEachIndexed { idx, label ->
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = interactive(withAlpha(pal.text, if (pal.isLight) 10 else 12), 14)
                        setPadding(dp(16), dp(13), dp(16), dp(13))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            itemsListener?.onClick(dialog, idx)
                            dialog.dismiss()
                        }
                    }
                    wireTvPop(row)
                    row.addView(TextView(ctx).apply {
                        text = label
                        textSize = if (pal.isTv) 16f else 15f
                        setTextColor(pal.text)
                        typeface = tfMed
                        setLineSpacing(0f, 1.15f)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (idx > 0) topMargin = dp(6)
                    })
                    if (idx == 0 && initialFocus == null) initialFocus = row
                }
                listScroll.clipScrolled()
                listScroll.addView(col)
                card.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    weight = 1f
                })
            }

            // Single-choice items
            singleItems?.let { arr ->
                val listScroll = boundedScroll(ctx, (screenH * 0.56f).toInt())
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(10), dp(14), dp(12))
                    clipChildren = false
                    clipToPadding = false
                }
                var current = singleChecked
                val rows = ArrayList<Pair<LinearLayout, FrameLayout>>(arr.size)

                fun paintRow(idx: Int, row: LinearLayout, indicator: FrameLayout) {
                    val active = idx == current
                    val fill = if (active) withAlpha(pal.accent, if (pal.isLight) 32 else 38) else withAlpha(pal.text, if (pal.isLight) 9 else 11)
                    val stroke = if (active) withAlpha(pal.accent, if (pal.isLight) 120 else 135) else null
                    row.background = interactive(fill, 14, stroke)
                    (row.getChildAt(0) as? TextView)?.apply {
                        setTextColor(if (active && !pal.isLight) pal.text else pal.text)
                        typeface = if (active) tfBold else tfMed
                    }
                    indicator.removeAllViews()
                    if (active) {
                        indicator.background = rounded(pal.accent, 999)
                        indicator.addView(ImageView(ctx).apply {
                            setImageResource(R.drawable.ic_check)
                            setColorFilter(pal.onAccent)
                        }, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
                    } else {
                        indicator.background = rounded(Color.TRANSPARENT, 999, pal.outline, 2)
                    }
                }

                arr.forEachIndexed { idx, label ->
                    val indicator = FrameLayout(ctx)
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(13), dp(14), dp(13))
                        isClickable = true
                        isFocusable = true
                    }
                    wireTvPop(row)
                    row.addView(TextView(ctx).apply {
                        text = label
                        textSize = if (pal.isTv) 16f else 15f
                        setLineSpacing(0f, 1.15f)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
                    row.addView(indicator, LinearLayout.LayoutParams(dp(22), dp(22)))
                    rows += row to indicator
                    paintRow(idx, row, indicator)
                    row.setOnClickListener {
                        current = idx
                        rows.forEachIndexed { i, (r, ind) -> paintRow(i, r, ind) }
                        singleListener?.onClick(dialog, idx)
                    }
                    col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (idx > 0) topMargin = dp(6)
                    })
                    if (idx == current) initialFocus = row
                }
                if (initialFocus == null && rows.isNotEmpty()) initialFocus = rows.first().first
                listScroll.clipScrolled()
                listScroll.addView(col)
                card.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    weight = 1f
                })
            }

            // Multi-choice items
            multiItems?.let { arr ->
                val state = multiChecked?.copyOf() ?: BooleanArray(arr.size)
                val listScroll = boundedScroll(ctx, (screenH * 0.56f).toInt())
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(10), dp(14), dp(12))
                    clipChildren = false
                    clipToPadding = false
                }
                fun paintMulti(checked: Boolean, row: LinearLayout, box: FrameLayout) {
                    val fill = if (checked) withAlpha(pal.accent, if (pal.isLight) 28 else 34) else withAlpha(pal.text, if (pal.isLight) 9 else 11)
                    row.background = interactive(fill, 14, if (checked) withAlpha(pal.accent, 120) else null)
                    box.removeAllViews()
                    if (checked) {
                        box.background = rounded(pal.accent, 6)
                        box.addView(ImageView(ctx).apply {
                            setImageResource(R.drawable.ic_check)
                            setColorFilter(pal.onAccent)
                        }, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
                    } else {
                        box.background = rounded(Color.TRANSPARENT, 6, pal.outline, 2)
                    }
                }
                arr.forEachIndexed { idx, label ->
                    val box = FrameLayout(ctx)
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(12), dp(14), dp(12))
                        isClickable = true
                        isFocusable = true
                    }
                    wireTvPop(row)
                    row.addView(TextView(ctx).apply {
                        text = label
                        textSize = if (pal.isTv) 16f else 15f
                        setTextColor(pal.text)
                        typeface = tfMed
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
                    row.addView(box, LinearLayout.LayoutParams(dp(22), dp(22)))
                    paintMulti(state.getOrElse(idx) { false }, row, box)
                    row.setOnClickListener {
                        val next = !state[idx]
                        state[idx] = next
                        paintMulti(next, row, box)
                        multiListener?.onClick(dialog, idx, next)
                    }
                    col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (idx > 0) topMargin = dp(6)
                    })
                    if (idx == 0 && initialFocus == null) initialFocus = row
                }
                listScroll.clipScrolled()
                listScroll.addView(col)
                card.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    weight = 1f
                })
            }

            // ListAdapter (used by EPG channel schedule & Cast discovery)
            adapter?.let { listAdapter ->
                val lv = object : ListView(ctx) {
                    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                        val maxH = (screenH * 0.56f).toInt()
                        super.onMeasure(
                            widthSpec,
                            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) heightSpec
                            else MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)
                        )
                    }
                }.apply {
                    this.adapter = listAdapter
                    divider = ColorDrawable(pal.divider)
                    dividerHeight = dp(1).coerceAtLeast(1)
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    clipToPadding = false
                    selector = interactive(Color.TRANSPARENT, 10)
                    setOnItemClickListener { _, _, position, _ ->
                        adapterListener?.onClick(dialog, position)
                        dialog.dismiss()
                    }
                }
                lv.clipScrolled()
                dialog.bindListView(lv)
                card.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    weight = 1f
                })
            }

            // Custom view
            resolvedView?.let { v ->
                (v.parent as? ViewGroup)?.removeView(v)
                val alreadyScrolls = v is ScrollView || v is ListView || v is androidx.recyclerview.widget.RecyclerView
                if (alreadyScrolls) {
                    val container = object : FrameLayout(ctx) {
                        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                            val maxH = (screenH * 0.62f).toInt()
                            super.onMeasure(
                                widthSpec,
                                if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) heightSpec
                                else MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)
                            )
                        }
                    }
                    container.clipScrolled()
                    container.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    card.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        weight = 1f
                    })
                } else {
                    val scroll = boundedScroll(ctx, (screenH * 0.62f).toInt())
                    scroll.clipScrolled()
                    scroll.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    card.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        weight = 1f
                    })
                }
            }

            // Action footer bar
            if (hasButtons) {
                card.addView(View(ctx).apply { setBackgroundColor(pal.divider) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)))

                fun makeBtn(label: CharSequence, which: Int, listener: DialogInterface.OnClickListener?, style: Int): Button {
                    // style: 0 = secondary, 1 = primary, 2 = danger, 3 = neutral/ghost
                    val btn = Button(ctx).apply {
                        text = label
                        isAllCaps = false
                        textSize = if (pal.isTv) 15f else 14f
                        typeface = tfBold
                        minHeight = 0
                        minimumHeight = 0
                        minWidth = 0
                        minimumWidth = 0
                        stateListAnimator = null
                        gravity = Gravity.CENTER
                        setPadding(dp(18), dp(10), dp(18), dp(10))
                        when (style) {
                            1 -> {
                                setTextColor(pal.onAccent)
                                background = interactive(pal.accent, 999)
                            }
                            2 -> {
                                setTextColor(pal.danger)
                                background = interactive(withAlpha(pal.danger, if (pal.isLight) 30 else 44), 999, withAlpha(pal.danger, 125))
                            }
                            3 -> {
                                setTextColor(pal.muted)
                                background = interactive(Color.TRANSPARENT, 999, pal.outline)
                            }
                            else -> {
                                setTextColor(pal.text)
                                background = interactive(blend(pal.surface, pal.text, if (pal.isLight) 0.08f else 0.11f), 999)
                            }
                        }
                        setOnClickListener {
                            listener?.onClick(dialog, which)
                            dialog.dismiss()
                        }
                    }
                    wireTvPop(btn)
                    dialog.bindButton(which, btn)
                    return btn
                }

                val posBtn = posLabel?.let { makeBtn(it, BUTTON_POSITIVE, posListener, if (dangerAction) 2 else 1) }
                val negBtn = negLabel?.let { makeBtn(it, BUTTON_NEGATIVE, negListener, 0) }
                val neuBtn = neuLabel?.let { makeBtn(it, BUTTON_NEUTRAL, neuListener, 3) }

                val totalChars = (posLabel?.length ?: 0) + (negLabel?.length ?: 0) + (neuLabel?.length ?: 0)
                val stackVertical = !pal.isTv && (neuBtn != null && posBtn != null && negBtn != null && totalChars > 24)

                val footer = LinearLayout(ctx).apply {
                    orientation = if (stackVertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    gravity = if (stackVertical) Gravity.FILL_HORIZONTAL else Gravity.CENTER_VERTICAL
                    background = footerBackground(ctx, pal, 24)
                    setPadding(dp(18), dp(13), dp(18), dp(13))
                    clipChildren = false
                    clipToPadding = false
                }
                if (stackVertical) {
                    posBtn?.let { footer.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
                    neuBtn?.let { footer.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }) }
                    negBtn?.let { footer.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }) }
                } else {
                    if (neuBtn != null) {
                        footer.addView(neuBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginEnd = dp(8)
                        })
                    }
                    footer.addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
                    if (negBtn != null) {
                        footer.addView(negBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    }
                    if (posBtn != null) {
                        footer.addView(posBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            if (negBtn != null) marginStart = dp(8)
                        })
                    }
                }
                card.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

                if (initialFocus == null) {
                    initialFocus = if (dangerAction) (negBtn ?: posBtn) else (posBtn ?: negBtn ?: neuBtn)
                }
            }

            dialog.bindContent(card, initialFocus)
            return dialog
        }

        /**
         * Rows scrolled out of [this] stay out of sight: the card around it doesn't clip (a focused row grows past its edges), so
         * they slid over the title and the buttons. Sideways they still may.
         */
        private fun View.clipScrolled() = addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val r = android.graphics.Rect(-v.width, 0, 2 * v.width, v.height)
            if (v.clipBounds != r) v.clipBounds = r
        }

        private fun boundedScroll(ctx: Context, maxHeightPx: Int): ScrollView =
            object : ScrollView(ctx) {
                override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                    super.onMeasure(
                        widthSpec,
                        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) heightSpec
                        else MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
                    )
                }
            }.apply {
                isVerticalScrollBarEnabled = false
                clipChildren = false
                clipToPadding = false
            }
    }

    private class CosmiAlertDialog(context: Context, private val pal: Palette) : AppCompatDialog(context) {
        private var contentCard: View? = null
        private var focusTarget: View? = null
        private var customListView: ListView? = null
        private var posBtn: Button? = null
        private var negBtn: Button? = null
        private var neuBtn: Button? = null

        fun bindContent(view: View, initialFocus: View?) {
            contentCard = view
            focusTarget = initialFocus
        }

        fun bindButton(which: Int, button: Button) {
            when (which) {
                BUTTON_POSITIVE -> posBtn = button
                BUTTON_NEGATIVE -> negBtn = button
                BUTTON_NEUTRAL -> neuBtn = button
            }
        }

        fun bindListView(lv: ListView) {
            customListView = lv
        }

        override fun getButton(whichButton: Int): Button? = when (whichButton) {
            BUTTON_POSITIVE -> posBtn
            BUTTON_NEGATIVE -> negBtn
            BUTTON_NEUTRAL -> neuBtn
            else -> super.getButton(whichButton)
        }

        override fun getListView(): ListView? = customListView ?: super.getListView()

        override fun onCreate(savedInstanceState: Bundle?) {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            super.onCreate(savedInstanceState)
            val card = contentCard ?: return
            setContentView(card)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setDimAmount(0.68f)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                val dm = context.resources.displayMetrics
                val maxW = ((if (pal.isTv) 540 else 460) * dm.density).toInt()
                val w = (dm.widthPixels * 0.90f).toInt().coerceAtMost(maxW)
                setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            if (pal.isTv) {
                focusTarget?.post { focusTarget?.requestFocus() }
            }
        }
    }
}
