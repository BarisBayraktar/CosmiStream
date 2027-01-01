package app.cosmistream.android

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.cosmistream.android.ArtView.Companion.blend
import app.cosmistream.android.ArtView.Companion.withAlpha
import app.cosmistream.theme.AppTheme
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * YouTube without ads or an account, on NewPipeExtractor + the embedded mpv player: trending, search, channels,
 * playlists, local subscriptions / history / Watch later, SponsorBlock, chapters, captions, quality / audio-only,
 * background audio (YtPlaybackService) and yt-dlp downloads. Code-built UI in CosmiStream's theme; works with touch
 * and the Android TV D-pad.
 *
 * Threading: network on [net]; results are applied only if [serial] still matches the screen that asked.
 */
class YouTubeActivity : AppCompatActivity() {

    companion object {
        /** The ".0" or ",0" of a rounded number. */
        private val DECIMAL_ZERO = Regex("[.,]0(?=\\D|$)")
        const val EXTRA_PAGE = "yt_page"
        const val EXTRA_URL = "yt_url"
        const val PAGE_SETTINGS = "settings"
        private const val UA = "CosmiStream-Android/0.4.0"
        private const val PREF_SB = "yt_sponsorblock"
        private const val PREF_SB_CAT = "yt_sb_mode_"
        private const val PREF_RYD = "yt_ryd"
        private const val PREF_AUTOPLAY = "yt_autoplay"
        private const val PREF_BACKGROUND = "yt_background"
        private const val PREF_HISTORY = "yt_history"
        private const val PREF_CAPTIONS = "yt_captions_auto"
        private const val FEED_CACHE_MS = 15 * 60_000L
        private const val ACTION_YT_PIP_TOGGLE = "app.cosmistream.android.action.YT_PIP_TOGGLE"
        private const val ACTION_YT_PIP_BACK = "app.cosmistream.android.action.YT_PIP_BACK"
        private const val ACTION_YT_PIP_FWD = "app.cosmistream.android.action.YT_PIP_FWD"
        private const val ACTION_YT_PIP_NEXT = "app.cosmistream.android.action.YT_PIP_NEXT"
    }

    private val net = Executors.newFixedThreadPool(4, BgThreads.factory("cosmistream-yt-net"))
    private val feedPool = Executors.newFixedThreadPool(4, BgThreads.factory("cosmistream-yt-feed"))
    private val imageExecutor = Executors.newFixedThreadPool(2, BgThreads.factory("cosmistream-yt-image"))
    private val main = Handler(Looper.getMainLooper())
    // The same profile as the main screens, so decoded posters are shared with them (one cache per profile).
    private val images by lazy { ImageLoader(imageExecutor, main, UA, lite = smoothTv,
        disk = ImageDiskCache(java.io.File(cacheDir, "artwork"), 96L * 1024 * 1024)) }
    private val prefs by lazy { getSharedPreferences("cosmistream_prefs", MODE_PRIVATE) }
    private val lib by lazy { YtLibrary.get(this) }
    private var theme: AppTheme = AppTheme.BUILT_IN.first()
    /** The "Smooth" TV profile, as the main screens decide it. */
    private val smoothTv by lazy {
        BuildConfig.TV_BUILD && TvUiPerformance.useSmoothProfile(this,
            prefs.getString(TvUiPerformance.PREF_PROFILE, TvUiPerformance.AUTO))
    }

    private lateinit var rootContainer: FrameLayout
    /** Renderers of the pages under the current one (back stack). */
    private val stack = ArrayList<() -> Unit>()
    private var current: () -> Unit = {}
    /** Bumped on every page render; async results check it. */
    private var serial = 0
    private var homeTab = "home"
    private var kioskId: String? = null
    private var searchQuery = ""
    private var searchFilter = YouTube.FILTER_VIDEOS
    private var feedCache: Pair<Long, List<YtItem>>? = null
    private var feedLoading = false
    private var backHandler: (() -> Boolean)? = null

    private val tfRegular: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    private val tfMedium: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val tfBold: Typeface by lazy { Typeface.create("sans-serif", Typeface.BOLD) }

    private var onImport: ((Uri?) -> Unit)? = null
    private val importDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { onImport?.invoke(it) }
    private var onExport: ((Uri?) -> Unit)? = null
    private val exportDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { onExport?.invoke(it) }

    // region lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val custom = prefs.getStringSet("custom_themes", emptySet()).orEmpty().mapNotNull { runCatching { AppTheme.fromJson(it) }.getOrNull() }
        val id = prefs.getString("theme_id", AppTheme.DEFAULT_ID) ?: AppTheme.DEFAULT_ID
        theme = (AppTheme.BUILT_IN + custom).firstOrNull { it.id == id } ?: AppTheme.BUILT_IN.first()
        rootContainer = FrameLayout(this).apply { setBackgroundColor(bg()) }
        setContentView(rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (fullscreen) v.setPadding(0, 0, 0, 0) else v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val lightBars = Color.luminance(bg()) > 0.5f
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
        AppI18n.init(this, prefs) // Android may bring the app back with this page first
        lib.historyEnabled = prefs.getBoolean(PREF_HISTORY, true)
        net.execute { runCatching { YouTube.init(resources.configuration.locales.get(0) ?: Locale.getDefault()) } }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        val url = intent.getStringExtra(EXTRA_URL)
        when {
            url != null && YouTube.videoIdOf(url) != null -> { show { renderHome() }; openVideo(YtItem(YtItem.Kind.VIDEO, url, "")) }
            intent.getStringExtra(EXTRA_PAGE) == PAGE_SETTINGS -> { homeTab = "settings"; show { renderHome() } }
            else -> show { renderHome() }
        }
    }

    private var playerHudOverlay: View? = null
    private var playerSkipOverlay: View? = null
    private var playerToastOverlay: View? = null
    private var ytPipReceiver: android.content.BroadcastReceiver? = null

    private fun inPipMode(): Boolean =
        android.os.Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode

    private fun canUsePip(): Boolean =
        android.os.Build.VERSION.SDK_INT >= 26 &&
            !isTvDevice() &&
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun wantsYouTubeAutoPip(): Boolean {
        val p = player ?: return false
        return canUsePip() && p.fileLoaded && !p.paused && !p.eofReached && !audioOnlyMode
    }

    private fun enterYouTubePip() {
        if (!canUsePip() || player == null) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            runCatching { enterPictureInPictureMode(youTubePipParams()) }
        }
    }

    private fun refreshYouTubePipParams() {
        if (!canUsePip()) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            runCatching { setPictureInPictureParams(youTubePipParams()) }
        }
    }

    @android.annotation.TargetApi(26)
    private fun youTubePipParams(): android.app.PictureInPictureParams {
        val p = player
        val playing = p != null && p.fileLoaded && !p.paused && !p.eofReached
        val b = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(youTubePipAspect())
            .setActions(if (p != null) youTubePipActions(playing) else emptyList())
        playerBox?.let { box ->
            val rect = android.graphics.Rect()
            if (box.isAttachedToWindow && box.getGlobalVisibleRect(rect) && !rect.isEmpty) {
                b.setSourceRectHint(rect)
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            b.setSeamlessResizeEnabled(false)
            b.setAutoEnterEnabled(wantsYouTubeAutoPip())
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            nowItem?.title?.takeIf { it.isNotBlank() }?.let { b.setTitle(it) }
            nowItem?.uploader?.takeIf { it.isNotBlank() }?.let { b.setSubtitle(it) }
        }
        return b.build()
    }

    private fun youTubePipAspect(): android.util.Rational {
        val tracks = player?.tracks.orEmpty()
        val v = tracks.firstOrNull { it.type == "video" && it.selected } ?: tracks.firstOrNull { it.type == "video" }
        val w = v?.width ?: 0
        val h = v?.height ?: 0
        if (w <= 0 || h <= 0) return android.util.Rational(16, 9)
        val r = w.toDouble() / h
        return when {
            r > 2.38 -> android.util.Rational(238, 100)
            r < 0.42 -> android.util.Rational(100, 238)
            else -> android.util.Rational(w, h)
        }
    }

    @android.annotation.TargetApi(26)
    private fun youTubePipActions(playing: Boolean): List<android.app.RemoteAction> {
        ensureYouTubePipReceiver()
        fun action(reqCode: Int, actionName: String, iconRes: Int, title: String): android.app.RemoteAction {
            val intent = Intent(actionName).setPackage(packageName)
            val pi = android.app.PendingIntent.getBroadcast(
                this, reqCode, intent,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
            val icon = android.graphics.drawable.Icon.createWithResource(this, iconRes)
            val label = tr(title)
            return android.app.RemoteAction(icon, label, label, pi)
        }
        val playPause = action(
            7401, ACTION_YT_PIP_TOGGLE,
            if (playing) R.drawable.ic_pause else R.drawable.ic_play,
            if (playing) "Pause" else "Play"
        )
        val right = if (nextItem() != null) {
            action(7404, ACTION_YT_PIP_NEXT, R.drawable.ic_skip_next, "Next video")
        } else {
            action(7403, ACTION_YT_PIP_FWD, R.drawable.ic_forward10, "Forward 10 seconds")
        }
        return listOf(
            action(7402, ACTION_YT_PIP_BACK, R.drawable.ic_replay10, "Back 10 seconds"),
            playPause,
            right
        )
    }

    private fun ensureYouTubePipReceiver() {
        if (ytPipReceiver != null) return
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                val p = player ?: return
                when (intent?.action) {
                    ACTION_YT_PIP_TOGGLE -> {
                        if (p.eofReached) { p.seekTo(0L); p.play() } else p.togglePause()
                    }
                    ACTION_YT_PIP_BACK -> p.seekBy(-10_000L)
                    ACTION_YT_PIP_FWD -> p.seekBy(10_000L)
                    ACTION_YT_PIP_NEXT -> playNext()
                    else -> return
                }
                refreshYouTubePipParams()
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(ACTION_YT_PIP_TOGGLE)
            addAction(ACTION_YT_PIP_BACK)
            addAction(ACTION_YT_PIP_FWD)
            addAction(ACTION_YT_PIP_NEXT)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this, r, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ytPipReceiver = r
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (android.os.Build.VERSION.SDK_INT in 26..30 && wantsYouTubeAutoPip()) {
            enterYouTubePip()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            playerHudOverlay?.visibility = View.GONE
            playerSkipOverlay?.visibility = View.GONE
            playerToastOverlay?.visibility = View.GONE
        } else {
            playerHudOverlay?.visibility = View.VISIBLE
        }
        layoutPlayer()
        // Leaving PiP while stopped (CREATED) means the PiP window was closed, not expanded: stop playback.
        if (!isInPictureInPictureMode &&
            (stoppedInPip || lifecycle.currentState == androidx.lifecycle.Lifecycle.State.CREATED || isFinishing)) {
            stoppedInPip = false
            player?.pause()
        }
    }

    /** onStop ran while in picture-in-picture (the PiP window is being closed or the screen went off). */
    private var stoppedInPip = false

    override fun onStop() {
        super.onStop()
        val p = player ?: return
        if (isChangingConfigurations) return
        if (inPipMode()) {
            stoppedInPip = true
            return
        }
        if (!prefs.getBoolean(PREF_BACKGROUND, true) || !p.fileLoaded) p.pause()
        // Background audio: stop decoding video nobody sees.
        else p.setVideoEnabled(false)
    }

    override fun onStart() {
        super.onStart()
        stoppedInPip = false
        if (!audioOnlyMode) player?.setVideoEnabled(true)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == AndroidFilePicker.REQ_STORAGE_PERMISSION) {
            AndroidFilePicker.notifyPermissionsResult()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        images.trimMemory(level)
    }

    override fun onDestroy() {
        ytPipReceiver?.let { r -> ytPipReceiver = null; runCatching { unregisterReceiver(r) } }
        releaseVideo()
        images.cancelTree(rootContainer)
        net.shutdownNow()
        feedPool.shutdownNow()
        imageExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Video page: keep the player, only re-layout.
        if (player != null) layoutPlayer() else current()
    }

    private fun goBack() {
        if (backHandler?.invoke() == true) return
        if (stack.isEmpty()) { finish(); return }
        releaseVideo()
        val prev = stack.removeAt(stack.size - 1)
        current = prev
        prev()
    }

    /** Renders [page] as a new screen on top of the current one. */
    private fun go(page: () -> Unit) {
        releaseVideo()
        stack += current
        show(page)
    }

    private fun show(page: () -> Unit) {
        current = page
        page()
    }

    // endregion

    // region ui kit

    private fun bg() = Color.parseColor(theme.backgroundHex)
    private fun surface() = Color.parseColor(theme.surfaceHex)
    private val accentColor by lazy { ProfileData.accent(prefs) ?: Color.parseColor(theme.accentHex) }
    private fun accent() = accentColor
    private fun fg() = Color.parseColor(theme.textHex)
    private fun muted() = Color.parseColor(theme.mutedTextHex)
    private fun outline() = blend(bg(), fg(), 0.28f)
    private fun isLightColor(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0 > 0.52
    private fun onAccent(): Int = if (isLightColor(accent())) Color.parseColor("#0B132B") else Color.WHITE
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun isTv(): Boolean {
        if (BuildConfig.TV_BUILD) return true
        return when (prefs.getString("ui_mode", "auto")) {
            "tv" -> true
            "mobile" -> false
            else -> {
                val mode = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
                mode == Configuration.UI_MODE_TYPE_TELEVISION ||
                    packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
            }
        }
    }

    /** TV focus: the view pops, as on the main screens ([TvPop]); phones and tablets are unchanged. */
    private fun pop(v: View, scale: Float) {
        if (isTv()) TvPop.apply(v, scale, smoothTv)
    }

    /** A full-width row, kept off the screen edges on TV so it has room to pop. */
    private fun rowParams() = lp(MATCH, WRAP) { if (isTv()) { marginStart = dp(20); marginEnd = dp(20) } }

    private fun rounded(fill: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Int = 1) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(strokeDp), stroke)
    }

    private fun interactiveBg(fill: Int, radiusDp: Int, stroke: Int? = null): Drawable {
        if (isTv()) {
            // No ring or glow on TV: the view pops ([pop]) and its fill lightens, like the main screens' popBg.
            val focused = if (Color.alpha(fill) < 40) rounded(surface(), radiusDp) else {
                fun mix(c: Int) = (c + (255 - c) * 0.10f).toInt().coerceIn(0, 255)
                rounded(Color.argb(Color.alpha(fill).coerceAtLeast(200), mix(Color.red(fill)), mix(Color.green(fill)), mix(Color.blue(fill))), radiusDp)
            }
            return StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focused)
                addState(intArrayOf(android.R.attr.state_pressed), focused)
                addState(intArrayOf(), rounded(fill, radiusDp, stroke))
            }
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(blend(fill, fg(), 0.06f), radiusDp, accent(), 2))
            addState(intArrayOf(), rounded(fill, radiusDp, stroke))
        }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(fg(), 36)), states, rounded(Color.WHITE, radiusDp))
    }

    private fun focusRingForeground(radiusDp: Int): Drawable {
        // TV: only the hairline edge; focus is the card's pop.
        if (isTv()) return rounded(Color.TRANSPARENT, radiusDp, withAlpha(fg(), 24), 1)
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(Color.TRANSPARENT, radiusDp, accent(), 3))
            addState(intArrayOf(), rounded(Color.TRANSPARENT, radiusDp))
        }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(Color.WHITE, 44)), states, rounded(Color.WHITE, radiusDp))
    }

    private fun <T : View> clickable(v: T, onClick: () -> Unit): T {
        v.isFocusable = true
        v.isClickable = true
        v.setOnClickListener { onClick() }
        return v
    }

    private fun tr(english: String): String = AppI18n.t(english)

    /** The app's own words, in the app's language; words from YouTube go through [raw]. */
    private fun text(value: String, sp: Float, color: Int = fg(), face: Typeface = tfRegular) = raw(tr(value), sp, color, face)

    /** Titles, channel names, descriptions: never looked up in the translation tables. */
    private fun raw(value: CharSequence, sp: Float, color: Int = fg(), face: Typeface = tfRegular) = TextView(this).apply {
        text = value
        textSize = sp
        setTextColor(color)
        typeface = face
        includeFontPadding = false
    }

    private fun icon(res: Int, sizeDp: Int, tint: Int) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    private fun lp(w: Int, h: Int, block: LinearLayout.LayoutParams.() -> Unit = {}) = LinearLayout.LayoutParams(w, h).apply(block)
    private fun vbox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; dontClipOnTv() }
    private fun hbox() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; dontClipOnTv() }
    /** Room for a focused child's pop. */
    private fun ViewGroup.dontClipOnTv() { if (isTv()) { clipChildren = false; clipToPadding = false } }

    private fun pill(label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        text(label, 14.5f, if (primary) onAccent() else fg(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(if (primary) accent() else surface(), 999)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            clickable(this, onClick)
            pop(this, TvPop.BUTTON)
        }

    private fun chip(label: String, selected: Boolean, onClick: () -> Unit): View =
        clickable(text(label, 14f, if (selected) fg() else blend(muted(), fg(), 0.4f), tfMedium).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(if (selected) withAlpha(accent(), 70) else Color.TRANSPARENT, 8, if (selected) null else outline())
            setPadding(dp(14), dp(7), dp(14), dp(7))
            pop(this, TvPop.CHIP)
        }, onClick)

    private fun chipRow(chips: List<View>): View {
        val tv = isTv()
        val padH = dp(if (tv) 32 else 16)
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            clipChildren = !tv
            setPadding(padH, dp(if (tv) 6 else 4), padH, dp(12))
        }
        val row = hbox().apply { if (tv) { clipChildren = false; clipToPadding = false } }
        chips.forEachIndexed { i, c -> row.addView(c, lp(WRAP, WRAP) { if (i > 0) marginStart = dp(8) }) }
        hsv.addView(row)
        return hsv
    }

    private fun note(msg: String): TextView = text(msg, 14f, muted()).apply {
        val padH = dp(if (isTv()) 32 else 20)
        setPadding(padH, dp(10), padH, dp(10))
        setLineSpacing(0f, 1.15f)
    }

    private fun sectionTitle(title: String): View = text(title, if (isTv()) 20f else 18f, fg(), tfBold).apply {
        val padH = dp(if (isTv()) 32 else 20)
        setPadding(padH, dp(18), padH, dp(10))
    }

    /** A scrolling page with an optional back header. Returns the body to fill. */
    private fun page(title: String?, showBack: Boolean, ownTitle: Boolean = false): LinearLayout {
        serial++
        backHandler = null
        val tv = isTv()
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(bg())
            if (tv) { clipChildren = false; clipToPadding = false }
        }
        val body = vbox().apply {
            setPadding(0, dp(if (tv) 14 else 8), 0, dp(32))
            if (tv) { clipChildren = false; clipToPadding = false }
        }
        if (title != null) {
            val head = hbox().apply { setPadding(dp(if (tv) 24 else 8), dp(8), dp(if (tv) 32 else 20), dp(8)) }
            if (showBack) {
                val back = FrameLayout(this).apply {
                    background = interactiveBg(Color.TRANSPARENT, 999)
                    addView(icon(R.drawable.ic_back, 24, fg()), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                    contentDescription = tr("Back")
                }
                clickable(back) { goBack() }
                pop(back, TvPop.BUTTON)
                head.addView(back, lp(dp(48), dp(48)))
            }
            head.addView((if (ownTitle) text(title, 22f, fg(), tfBold) else raw(title, 22f, fg(), tfBold)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(8), 0, 0, 0) }, lp(0, WRAP) { weight = 1f })
            body.addView(head)
        }
        scroll.addView(body)
        images.cancelTree(rootContainer)
        rootContainer.removeAllViews()
        rootContainer.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        return body
    }

    private fun bindImage(view: ImageView, url: String?, w: Int, h: Int) {
        if (url == null) return
        view.tag = url
        images.load(url, w, h, view) { bmp -> if (bmp != null && view.tag == url) view.setImageBitmap(bmp) }
    }

    private fun runNet(task: () -> Unit) {
        try { net.execute(task) } catch (e: RejectedExecutionException) { /* destroyed */ }
    }

    /** Runs [work] off the main thread and hands the result to [done] if the screen is still the same. */
    private fun <T> load(work: () -> T, done: (Result<T>) -> Unit) {
        val s = serial
        runNet {
            val r = runCatching(work)
            main.post { if (!isDestroyed && s == serial) done(r) }
        }
    }

    private fun segmentName(seg: SponsorBlock.Segment) = tr(SponsorBlock.label(seg.category)).lowercase(AppI18n.locale())

    private fun laterLabel(on: Boolean) = (if (on) "✓ " else "") + tr("Watch later")

    private fun errorText(t: Throwable): String = YouTube.friendly(t)

    // endregion

    // region formatting

    private fun count(n: Long, unit: String): String = if (n < 0) "" else short(n) + if (unit.isEmpty()) "" else " " + tr(unit)

    private fun short(n: Long): String = when {
        n >= 1_000_000_000 -> AppI18n.num(n / 1e9, 1) + "B"
        n >= 1_000_000 -> AppI18n.num(n / 1e6, 1) + "M"
        n >= 1_000 -> AppI18n.num(n / 1e3, 1) + "K"
        else -> "$n"
    }.replace(DECIMAL_ZERO, "")

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    /** YouTube's own wording is English ("Streamed 8 hours ago"): other languages get the app's, once the date is known and past. */
    private fun uploaded(text: String?, at: Long): String =
        if (text == null || (AppI18n.currentCode != "en" && at in 1..System.currentTimeMillis())) ago(at) else text

    private fun ago(ms: Long): String {
        if (ms <= 0) return ""
        val d = (System.currentTimeMillis() - ms) / 1000
        return tr(when {
            d < 3600 -> "${(d / 60).coerceAtLeast(1)} min ago"
            d < 86_400 -> "${d / 3600} h ago"
            d < 30 * 86_400 -> "${d / 86_400} d ago"
            d < 365 * 86_400 -> "${d / (30 * 86_400)} mo ago"
            else -> "${d / (365 * 86_400)} y ago"
        })
    }

    // endregion

    // region rows

    private fun itemRow(item: YtItem, onClick: (() -> Unit)? = null): View = when (item.kind) {
        YtItem.Kind.VIDEO -> videoRow(item, onClick ?: { openVideo(item) })
        YtItem.Kind.CHANNEL -> channelRow(item.url, item.title, item.thumbnail, listOf(if (item.verified) "✓" else "", count(item.count, "subscribers")).filter { it.isNotBlank() }.joinToString(" "))
        YtItem.Kind.PLAYLIST -> videoRow(item, onClick ?: { go { renderPlaylist(item.url, item.title) } })
    }

    private fun videoRow(item: YtItem, onClick: () -> Unit): View {
        val row = hbox().apply {
            background = interactiveBg(Color.TRANSPARENT, 12)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            gravity = Gravity.TOP
        }
        val thumbW = dp(168)
        val thumbH = dp(94)
        val thumbBox = FrameLayout(this).apply { background = rounded(surface(), 10); clipToOutline = true }
        val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        thumbBox.addView(thumb, FrameLayout.LayoutParams(MATCH, MATCH))
        bindImage(thumb, item.thumbnail, thumbW, thumbH)
        val badge = when {
            item.kind == YtItem.Kind.PLAYLIST -> if (item.count >= 0) "${item.count} videos" else "Playlist"
            item.isLive -> "LIVE"
            item.durationSec > 0 -> clock(item.durationSec * 1000)
            else -> null
        }
        badge?.let {
            thumbBox.addView(text(it, 11.5f, Color.WHITE, tfBold).apply {
                background = rounded(if (item.isLive) Color.parseColor("#CC0000") else Color.argb(200, 0, 0, 0), 4)
                setPadding(dp(5), dp(2), dp(5), dp(2))
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(5), dp(5)) })
        }
        if (item.kind == YtItem.Kind.VIDEO) {
            val h = item.videoId?.let { lib.watched(it) }
            if (h != null && h.durationMs > 0) {
                val pct = (h.positionMs * 100 / h.durationMs).toInt().coerceIn(2, 100)
                thumbBox.addView(View(this).apply { setBackgroundColor(Color.parseColor("#FF0033")) },
                    FrameLayout.LayoutParams(thumbW * pct / 100, dp(3), Gravity.BOTTOM or Gravity.START))
            }
        }
        row.addView(thumbBox, lp(thumbW, thumbH))
        val col = vbox().apply { setPadding(dp(12), 0, 0, 0) }
        col.addView(raw(item.title, 15f, fg(), tfMedium).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.1f) })
        val meta = listOf(
            item.uploader + if (item.verified && item.uploader.isNotBlank()) " ✓" else "",
            if (item.kind == YtItem.Kind.VIDEO) count(item.views, if (item.isLive) "watching" else "views") else "",
            uploaded(item.uploadedText, item.uploadedAt)
        ).filter { it.isNotBlank() }.joinToString(" · ")
        col.addView(raw(meta, 12.5f, muted()).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(5), 0, 0) })
        row.addView(col, lp(0, WRAP) { weight = 1f })
        clickable(row, onClick)
        pop(row, TvPop.ROW)
        if (item.kind == YtItem.Kind.VIDEO) row.setOnLongClickListener { videoMenu(row, item); true }
        return row.apply { layoutParams = rowParams() }
    }

    /** Renders [items] as a 3-column cinema card grid on Android TV, or vertical rows on phones. */
    private fun addItemCollection(container: LinearLayout, items: List<YtItem>, onClick: ((YtItem) -> Unit)? = null) {
        if (!isTv() || items.all { it.kind == YtItem.Kind.CHANNEL }) {
            addPaced(container, items.map { item -> { itemRow(item, onClick?.let { cb -> { cb(item) } }) } }, first = 8)
            return
        }
        val sidePad = dp(32)
        val gap = dp(16)
        val availW = (resources.displayMetrics.widthPixels - sidePad * 2).coerceAtLeast(dp(320))
        val cols = maxOf(2, (availW / resources.displayMetrics.density / 280f).toInt().coerceAtMost(4))
        val cardW = (availW - gap * (cols - 1)) / cols
        val grid = vbox().apply {
            clipChildren = false
            clipToPadding = false
            setPadding(sidePad, dp(6), sidePad, dp(6))
        }
        container.addView(grid)
        addPaced(grid, items.chunked(cols).map { chunk -> {
            val row = hbox().apply {
                gravity = Gravity.TOP
                clipChildren = false
                clipToPadding = false
            }
            chunk.forEachIndexed { idx, item ->
                val v = if (item.kind == YtItem.Kind.CHANNEL) {
                    itemRow(item, onClick?.let { cb -> { cb(item) } })
                } else {
                    videoGridCard(item, cardW, onClick?.let { cb -> { cb(item) } }
                        ?: if (item.kind == YtItem.Kind.PLAYLIST) ({ go { renderPlaylist(item.url, item.title) } }) else ({ openVideo(item) }))
                }
                row.addView(v, lp(cardW, WRAP) { if (idx > 0) marginStart = gap })
            }
            row.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(18) } }
        } }, first = 3)
    }

    /**
     * Adds [rows] to a box of their own inside [container]: the first [first] at once (more than a screenful), the
     * rest one per frame, so a long list doesn't build up to 150 cards in one go. Stops when the page is left.
     */
    private fun addPaced(container: LinearLayout, rows: List<() -> View>, first: Int) {
        val box = if (rows.size <= first) container else vbox().also { container.addView(it, lp(MATCH, WRAP)) }
        var next = 0
        while (next < minOf(first, rows.size)) box.addView(rows[next++]())
        if (next >= rows.size) return
        val s = serial
        lateinit var step: Runnable
        step = Runnable {
            if (s != serial || isDestroyed) return@Runnable
            box.addView(rows[next++]())
            if (next < rows.size) box.postOnAnimation(step)
        }
        box.postOnAnimation(step)
    }

    private fun videoGridCard(item: YtItem, cardW: Int, onClick: () -> Unit): View {
        val thumbH = cardW * 9 / 16
        val col = vbox().apply {
            clipChildren = false
            clipToPadding = false
            contentDescription = item.title
        }
        val thumbBox = FrameLayout(this).apply {
            background = rounded(surface(), 12)
            foreground = focusRingForeground(12)
            isDuplicateParentStateEnabled = true
            clipToOutline = true
        }
        val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        thumbBox.addView(thumb, FrameLayout.LayoutParams(MATCH, MATCH))
        bindImage(thumb, item.thumbnail, cardW, thumbH)
        val badge = when {
            item.kind == YtItem.Kind.PLAYLIST -> if (item.count >= 0) "${item.count} videos" else "Playlist"
            item.isLive -> "LIVE"
            item.durationSec > 0 -> clock(item.durationSec * 1000)
            else -> null
        }
        badge?.let {
            thumbBox.addView(text(it, 11.5f, Color.WHITE, tfBold).apply {
                background = rounded(if (item.isLive) Color.parseColor("#CC0000") else Color.argb(210, 0, 0, 0), 6)
                setPadding(dp(6), dp(3), dp(6), dp(3))
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(8)) })
        }
        if (item.kind == YtItem.Kind.VIDEO) {
            val h = item.videoId?.let { lib.watched(it) }
            if (h != null && h.durationMs > 0) {
                val pct = (h.positionMs * 100 / h.durationMs).toInt().coerceIn(2, 100)
                thumbBox.addView(View(this).apply { setBackgroundColor(Color.parseColor("#FF0033")) },
                    FrameLayout.LayoutParams(cardW * pct / 100, dp(3), Gravity.BOTTOM or Gravity.START))
            }
        }
        col.addView(thumbBox, lp(cardW, thumbH))
        col.addView(raw(item.title, 14.5f, fg(), tfBold).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.12f)
            setPadding(dp(2), dp(8), dp(2), 0)
        }, lp(cardW, WRAP))
        val meta = listOf(
            item.uploader + if (item.verified && item.uploader.isNotBlank()) " ✓" else "",
            if (item.kind == YtItem.Kind.VIDEO) count(item.views, if (item.isLive) "watching" else "views") else "",
            uploaded(item.uploadedText, item.uploadedAt)
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) {
            col.addView(raw(meta, 12.5f, muted()).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(4), dp(2), dp(2))
            }, lp(cardW, WRAP))
        }
        clickable(col, onClick)
        pop(col, TvPop.CARD)
        if (item.kind == YtItem.Kind.VIDEO) col.setOnLongClickListener { videoMenu(col, item); true }
        return col
    }

    private fun videoMenu(anchor: View, item: YtItem) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += (if (lib.isWatchLater(item.url)) "Remove from Watch later" else "Watch later") to {
            Toast.makeText(this, tr(if (lib.toggleWatchLater(item)) "Saved to Watch later" else "Removed from Watch later"), Toast.LENGTH_SHORT).show()
        }
        // No downloads on TV (phone / tablet only).
        if (!isTv()) actions += "Download…" to { YtDownloadDialog.show(this, item.title, item.uploader, "YouTube", item.url) }
        item.uploaderUrl?.let { u -> actions += "Go to channel" to { go { renderChannel(u, item.uploader) } } }
        actions += "Share" to { share(item.title, item.url) }
        if (isTv()) {
            AlertDialog.Builder(this)
                .setTitle(item.title)
                .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
                .show()
            return
        }
        val menu = PopupMenu(this, anchor)
        actions.forEachIndexed { idx, (lbl, _) -> menu.menu.add(0, idx, idx, tr(lbl)) }
        menu.setOnMenuItemClickListener { mi -> actions[mi.itemId].second(); true }
        menu.show()
    }

    private fun share(title: String, url: String) {
        runCatching {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$title\n$url"), "Share"))
        }
    }

    private fun channelRow(url: String, name: String, avatar: String?, sub: String, onLongPress: (() -> Unit)? = null): View {
        val row = hbox().apply {
            background = interactiveBg(Color.TRANSPARENT, 12)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(surface(), 999)
            clipToOutline = true
        }
        row.addView(img, lp(dp(48), dp(48)))
        bindImage(img, avatar, dp(48), dp(48))
        val col = vbox().apply { setPadding(dp(14), 0, 0, 0) }
        col.addView(raw(name, 16f, fg(), tfMedium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        if (sub.isNotBlank()) col.addView(raw(sub, 13f, muted()).apply { setPadding(0, dp(3), 0, 0) })
        row.addView(col, lp(0, WRAP) { weight = 1f })
        clickable(row) { go { renderChannel(url, name) } }
        pop(row, TvPop.ROW)
        onLongPress?.let { cb -> row.setOnLongClickListener { cb(); true } }
        return row.apply { layoutParams = rowParams() }
    }

    /**
     * Fills [container] from a paged source with a "Load more" button. [onPage] sees every page's items (for queues).
     */
    private fun paged(container: LinearLayout, empty: String, onPage: ((List<YtItem>) -> Unit)? = null, first: YtPage? = null, fetch: (Page?) -> YtPage) {
        val status = note("Loading…")
        container.addView(status)
        fun applyPage(p: YtPage, isFirst: Boolean) {
            container.removeView(status)
            onPage?.invoke(p.items)
            if (isFirst && p.items.isEmpty()) container.addView(note(empty))
            addItemCollection(container, p.items)
            val next = p.next ?: return
            lateinit var more: TextView
            more = pill("Load more") {
                more.isEnabled = false
                more.text = tr("Loading…")
                load({ fetch(next) }) { r ->
                    container.removeView(more)
                    r.onSuccess { applyPage(it, false) }.onFailure { container.addView(note(errorText(it))) }
                }
            }
            container.addView(more, lp(WRAP, WRAP) { setMargins(dp(20), dp(8), 0, dp(8)) })
        }
        if (first != null) { applyPage(first, true); return }
        load({ fetch(null) }) { r ->
            r.onSuccess { applyPage(it, true) }.onFailure { e ->
                status.text = tr(errorText(e))
                container.addView(pill("Retry") {
                    container.removeAllViews()
                    paged(container, empty, onPage, null, fetch)
                }, lp(WRAP, WRAP) { setMargins(dp(20), 0, 0, 0) })
            }
        }
    }

    // endregion

    // region home

    private fun renderHome() {
        val body = page(null, false)
        val tv = isTv()
        val head = hbox().apply { setPadding(dp(if (tv) 24 else 8), dp(4), dp(if (tv) 32 else 16), dp(4)) }
        val back = FrameLayout(this).apply {
            background = interactiveBg(Color.TRANSPARENT, 999)
            addView(icon(R.drawable.ic_back, 24, fg()), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = tr("Back to CosmiStream")
        }
        clickable(back) { finish() }
        pop(back, TvPop.BUTTON)
        head.addView(back, lp(dp(48), dp(48)))
        head.addView(text("YouTube", if (tv) 26f else 24f, fg(), tfBold).apply { setPadding(dp(8), 0, 0, 0) }, lp(0, WRAP) { weight = 1f })
        body.addView(head)
        val tabs = listOf("home" to "Trending", "subs" to "Subscriptions", "search" to "Search", "library" to "Library", "settings" to "Settings")
        body.addView(chipRow(tabs.map { (id, label) -> chip(label, homeTab == id) { homeTab = id; show { renderHome() } } }))
        when (homeTab) {
            "subs" -> buildSubscriptions(body)
            "search" -> buildSearch(body)
            "library" -> buildLibrary(body)
            "settings" -> buildSettings(body)
            else -> buildTrending(body)
        }
    }

    private fun buildTrending(body: LinearLayout) {
        val kiosks = vbox()
        body.addView(kiosks)
        val list = vbox()
        body.addView(list)
        load({ YouTube.kiosks() }) { r ->
            val ids = r.getOrNull().orEmpty().filter { it != "live" }
            if (ids.size > 1) {
                val names = mapOf("Trending" to "Trending", "trending_music" to "Music", "trending_gaming" to "Gaming",
                    "trending_movies_and_shows" to "Movies & shows", "trending_podcasts_episodes" to "Podcasts")
                kiosks.addView(chipRow(ids.map { id -> chip(names[id] ?: id, (kioskId ?: "") == id || (kioskId == null && id == ids.first())) {
                    kioskId = id
                    show { renderHome() }
                } }))
            }
        }
        // No chip picked yet: the first chart that works (YouTube retired the general Trending page in some regions).
        var resolved: String? = kioskId
        paged(list, "Nothing trending in your region right now.") { p ->
            val id = resolved
            when {
                p != null -> YouTube.kiosk(id ?: "Trending", p)
                id == null -> YouTube.trending().also { resolved = it.kiosk }
                else -> YouTube.kiosk(id, null)
            }
        }
    }

    private fun buildSearch(body: LinearLayout) {
        val tv = isTv()
        val isRedGiant = theme.id == "red-giant"
        val baseFill = if (isRedGiant) Color.parseColor("#240B11") else if (tv) surface() else Color.TRANSPARENT
        val baseStroke = if (isRedGiant) Color.argb(110, Color.red(accent()), Color.green(accent()), Color.blue(accent())) else outline()
        val field = EditText(this).apply {
            hint = tr("Search YouTube")
            setText(searchQuery)
            setTextColor(fg())
            setHintTextColor(muted())
            textSize = 16f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_focused),
                    if (tv) rounded(blend(surface(), accent(), 0.14f), 999) else rounded(baseFill, 999, accent(), 2)
                )
                addState(intArrayOf(), rounded(baseFill, 999, baseStroke, 1))
            }
            setPadding(dp(18), 0, dp(18), 0)
        }
        pop(field, 1.02f)
        val results = vbox()
        fun run() {
            searchQuery = field.text.toString().trim()
            results.removeAllViews()
            if (searchQuery.isEmpty()) return
            val q = searchQuery
            val f = searchFilter
            // A pasted video / channel / playlist link opens directly.
            YouTube.videoIdOf(q)?.let { id -> openVideo(YtItem(YtItem.Kind.VIDEO, YouTube.watchUrl(id), "")); return }
            if ("youtube.com/" in q && ("/channel/" in q || "/@" in q)) { go { renderChannel(q, "Channel") }; return }
            if ("list=" in q) { go { renderPlaylist(q, "Playlist") }; return }
            paged(results, "No results.") { p -> YouTube.search(q, f, p) }
        }
        field.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_DONE) { run(); true } else false
        }
        val padH = dp(if (tv) 32 else 16)
        val row = hbox().apply { setPadding(padH, 0, padH, 0) }
        row.addView(field, lp(0, dp(50)) { weight = 1f })
        row.addView(pill("Search", primary = true) { run() }, lp(WRAP, dp(50)) { marginStart = dp(8) })
        body.addView(row)
        val filters = listOf(YouTube.FILTER_VIDEOS to "Videos", YouTube.FILTER_CHANNELS to "Channels", YouTube.FILTER_PLAYLISTS to "Playlists", YouTube.FILTER_ALL to "All")
        body.addView(chipRow(filters.map { (id, label) -> chip(label, searchFilter == id) { searchFilter = id; show { renderHome() } } }).apply {
            setPadding(padH, dp(12), padH, dp(4))
        })
        body.addView(results)
        if (searchQuery.isNotEmpty()) run() else field.requestFocus()
    }

    private fun buildSubscriptions(body: LinearLayout) {
        val subs = lib.subscriptions
        if (subs.isEmpty()) {
            body.addView(note("No subscriptions yet. Subscribe on a channel page, or import them from NewPipe, LibreTube or Google Takeout (Library → Import)."))
            body.addView(pill("Import subscriptions") { importSubscriptions() }, lp(WRAP, WRAP) { setMargins(dp(20), dp(8), 0, 0) })
            return
        }
        val head = hbox().apply { setPadding(dp(20), 0, dp(16), dp(4)) }
        val status = text("${subs.size} channels", 13.5f, muted())
        head.addView(status, lp(0, WRAP) { weight = 1f })
        head.addView(pill("Refresh") { feedCache = null; show { renderHome() } })
        body.addView(head)
        val list = vbox()
        body.addView(list)
        fun fill(items: List<YtItem>) {
            list.removeAllViews()
            if (items.isEmpty()) list.addView(note("No recent uploads."))
            else addItemCollection(list, items.take(150))
        }
        val cached = feedCache
        if (cached != null && System.currentTimeMillis() - cached.first < FEED_CACHE_MS) {
            fill(cached.second)
            return
        }
        if (feedLoading) { list.addView(note("Updating your feed…")); return }
        feedLoading = true
        list.addView(note("Updating your feed…"))
        val s = serial
        val done = java.util.concurrent.atomic.AtomicInteger()
        val failed = java.util.concurrent.atomic.AtomicInteger()
        val all = java.util.concurrent.ConcurrentLinkedQueue<YtItem>()
        val remaining = java.util.concurrent.atomic.AtomicInteger(subs.size)
        for (sub in subs) {
            try {
                feedPool.execute {
                    runCatching { YouTube.feed(sub.url) }.onSuccess { all.addAll(it) }.onFailure { failed.incrementAndGet() }
                    val n = done.incrementAndGet()
                    main.post { if (s == serial && !isDestroyed) status.text = tr("Updating $n / ${subs.size}…") }
                    if (remaining.decrementAndGet() == 0) {
                        val merged = all.distinctBy { it.url }.sortedByDescending { it.uploadedAt }
                        main.post {
                            feedLoading = false
                            feedCache = System.currentTimeMillis() to merged
                            if (isDestroyed || s != serial) return@post
                            status.text = tr("${subs.size} channels") + if (failed.get() > 0) tr(" · ${failed.get()} couldn't be loaded") else ""
                            fill(merged)
                        }
                    }
                }
            } catch (e: RejectedExecutionException) {
                return
            }
        }
    }

    private fun buildLibrary(body: LinearLayout) {
        val history = lib.history
        body.addView(sectionTitle("History"))
        if (history.isEmpty()) body.addView(note(if (lib.historyEnabled) "Videos you watch show up here." else "Watch history is paused (Settings)."))
        else addItemCollection(body, history.take(12).map { it.item })
        if (history.size > 12) body.addView(pill("All history (${history.size})") { go { renderList("History", lib.history.map { it.item }) } }, lp(WRAP, WRAP) { setMargins(dp(if (isTv()) 32 else 20), dp(4), 0, 0) })
        body.addView(sectionTitle("Watch later"))
        val later = lib.watchLater
        if (later.isEmpty()) body.addView(note("Long-press a video (or use the button on its page) to save it for later."))
        else addItemCollection(body, later.take(12))
        if (later.size > 12) body.addView(pill("All (${later.size})") { go { renderList("Watch later", lib.watchLater) } }, lp(WRAP, WRAP) { setMargins(dp(if (isTv()) 32 else 20), dp(4), 0, 0) })
        if (later.isNotEmpty()) body.addView(pill("Play all") { openVideo(later.first(), later, 0) }, lp(WRAP, WRAP) { setMargins(dp(20), dp(8), 0, 0) })
        body.addView(sectionTitle("Subscriptions (${lib.subscriptions.size})"))
        val actions = hbox().apply { setPadding(dp(20), 0, dp(20), dp(8)) }
        actions.addView(pill("Import") { importSubscriptions() })
        actions.addView(pill("Export") { exportSubscriptions() }, lp(WRAP, WRAP) { marginStart = dp(8) })
        body.addView(actions)
        addPaced(body, lib.subscriptions.map { s -> {
            channelRow(s.url, s.name, s.avatar, "") {
                AlertDialog.Builder(this).setTitle(s.name).setMessage("Unsubscribe?")
                    .setPositiveButton("Unsubscribe") { _, _ -> lib.unsubscribe(s.url); feedCache = null; show { renderHome() } }
                    .setNegativeButton("Cancel", null).show()
            }
        } }, first = 8)
    }

    private fun renderList(title: String, items: List<YtItem>) {
        val body = page(title, true, ownTitle = true)
        if (items.isEmpty()) body.addView(note("Nothing here."))
        else addItemCollection(body, items)
    }

    private fun importSubscriptions() {
        val mimeTypes = arrayOf("application/json", "text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream", "*/*")
        val handleUri: (Uri?) -> Unit = { uri ->
            if (uri != null) {
                runNet {
                    val r = runCatching {
                        val textIn = contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
                        YtLibraryCodec.parseImport(textIn)
                    }
                    main.post {
                        r.onSuccess { list ->
                            val added = lib.importSubscriptions(list)
                            feedCache = null
                            Toast.makeText(this, tr(if (list.isEmpty()) "No YouTube channels found in that file" else "Imported $added new of ${list.size} channels"), Toast.LENGTH_LONG).show()
                            current()
                        }.onFailure { Toast.makeText(this, tr("Couldn't read the file: ${it.message}"), Toast.LENGTH_LONG).show() }
                    }
                }
            }
        }
        val openBuiltIn = {
            AndroidFilePicker.showOpenFile(this, AppI18n.t("Import subscriptions"), mimeTypes) { uri -> handleUri(uri) }
        }
        // The system's picker wherever one works (no all-files access needed); the built-in one on boxes without it.
        if (!AndroidFilePicker.hasSystemOpenDocument(this, mimeTypes)) {
            openBuiltIn()
            return
        }
        onImport = handleUri
        runCatching { importDoc.launch(mimeTypes) }.onFailure { openBuiltIn() }
    }

    private fun exportSubscriptions() {
        val json = YtLibraryCodec.exportNewPipe(lib.subscriptions)
        val handleUri: (Uri?) -> Unit = { uri ->
            if (uri != null) runNet {
                val ok = runCatching { contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } }.isSuccess
                main.post { Toast.makeText(this, tr(if (ok) "Subscriptions exported (NewPipe format)" else "Export failed"), Toast.LENGTH_SHORT).show() }
            }
        }
        val openBuiltIn = {
            AndroidFilePicker.showSaveFile(this, AppI18n.t("Export subscriptions"), "subscriptions.json") { uri -> handleUri(uri) }
        }
        if (!AndroidFilePicker.hasSystemCreateDocument(this, "application/json", "subscriptions.json")) {
            openBuiltIn()
            return
        }
        onExport = handleUri
        runCatching { exportDoc.launch("subscriptions.json") }.onFailure { openBuiltIn() }
    }

    private fun buildSettings(body: LinearLayout) {
        fun toggle(title: String, sub: String, key: String, def: Boolean, onChange: (Boolean) -> Unit = {}): View {
            val r = hbox().apply { background = interactiveBg(Color.TRANSPARENT, 0); setPadding(dp(20), dp(12), dp(20), dp(12)) }
            val col = vbox()
            col.addView(text(title, 16f))
            col.addView(text(sub, 13f, muted()).apply { setPadding(0, dp(3), 0, 0) })
            r.addView(col, lp(0, WRAP) { weight = 1f })
            val sw = androidx.appcompat.widget.SwitchCompat(this).apply { isChecked = prefs.getBoolean(key, def); isFocusable = false; isClickable = false }
            r.addView(sw)
            clickable(r) {
                sw.isChecked = !sw.isChecked
                prefs.edit().putBoolean(key, sw.isChecked).apply()
                onChange(sw.isChecked)
            }
            pop(r, TvPop.ROW)
            return r.apply { layoutParams = rowParams() }
        }
        fun action(title: String, sub: String, onClick: (TextView) -> Unit): View {
            val r = vbox().apply { background = interactiveBg(Color.TRANSPARENT, 0); setPadding(dp(20), dp(12), dp(20), dp(12)) }
            r.addView(text(title, 16f))
            val s = text(sub, 13f, muted()).apply { setPadding(0, dp(3), 0, 0) }
            r.addView(s)
            clickable(r) { onClick(s) }
            pop(r, TvPop.ROW)
            return r.apply { layoutParams = rowParams() }
        }
        body.addView(sectionTitle("Playback"))
        val heights = listOf(2160, 1440, 1080, 720, 480, 360)
        body.addView(action("Default quality", "${prefs.getInt(PREF_YT_MAX_HEIGHT, 1080)}p (lower automatically when not available)") { s ->
            AlertDialog.Builder(this).setTitle("Default quality").setItems(heights.map { "${it}p" }.toTypedArray()) { _, i ->
                prefs.edit().putInt(PREF_YT_MAX_HEIGHT, heights[i]).apply()
                s.text = "${heights[i]}p"
            }.show()
        })
        body.addView(toggle("Autoplay", "Play the next video in the queue or the first related one", PREF_AUTOPLAY, true))
        body.addView(toggle("Background playback", "Keep playing audio with a media notification when you leave the app", PREF_BACKGROUND, true))
        body.addView(toggle("Captions", "Turn on captions in your language when the channel provides them", PREF_CAPTIONS, false))
        body.addView(toggle("Watch history", "Remember watched videos and resume positions on this device", PREF_HISTORY, true) { lib.historyEnabled = it })
        body.addView(action("Clear watch history", "${lib.history.size} videos") { s ->
            lib.clearHistory()
            s.text = tr("Cleared")
        })
        body.addView(sectionTitle("SponsorBlock"))
        body.addView(note("Crowd-sourced segments from sponsor.ajay.app. Only a 4-character hash prefix of the video id is sent."))
        body.addView(toggle("SponsorBlock", "Skip sponsors and other segments", PREF_SB, true))
        for ((cat, label) in SponsorBlock.CATEGORIES) {
            val mode = sbMode(cat)
            body.addView(action(label, modeLabel(mode)) { s ->
                val modes = SponsorBlock.Mode.entries
                AlertDialog.Builder(this).setTitle(label).setItems(modes.map { modeLabel(it) }.toTypedArray()) { _, i ->
                    prefs.edit().putString(PREF_SB_CAT + cat, modes[i].name).apply()
                    s.text = tr(modeLabel(modes[i]))
                }.show()
            })
        }
        body.addView(toggle("Return YouTube Dislike", "Show estimated dislikes (returnyoutubedislike.com)", PREF_RYD, false))
        body.addView(sectionTitle("Downloads (yt-dlp)"))
        body.addView(action("Update yt-dlp", "Fetch the newest yt-dlp release (YouTube changes often)") { s ->
            s.text = tr("Updating…")
            runNet {
                val msg = YtDlp.update(this)
                main.post { s.text = AppI18n.t(msg) }
            }
        })
        val ver = text("", 13f, muted()).apply { setPadding(dp(20), 0, dp(20), dp(8)) }
        body.addView(ver)
        runNet {
            val line = YtDlp.versionLine(this)
            main.post { ver.text = AppI18n.t(line) }
        }
        body.addView(note("No Google account is used: subscriptions, history and Watch later stay on this device. " +
            "Videos stream straight from YouTube without ads; age-restricted, members-only and region-blocked videos are not played."))
    }

    private fun sbMode(cat: String): SponsorBlock.Mode =
        prefs.getString(PREF_SB_CAT + cat, null)?.let { runCatching { SponsorBlock.Mode.valueOf(it) }.getOrNull() } ?: SponsorBlock.defaultMode(cat)

    private fun modeLabel(m: SponsorBlock.Mode) = when (m) {
        SponsorBlock.Mode.SKIP -> "Skip automatically"
        SponsorBlock.Mode.BUTTON -> "Show a skip button"
        SponsorBlock.Mode.OFF -> "Off"
    }

    // endregion

    // region channel & playlist

    private fun renderChannel(url: String, name: String, tab: String? = null) {
        val body = page(name, true)
        val headBox = vbox()
        body.addView(headBox)
        val tabsBox = vbox()
        body.addView(tabsBox)
        val list = vbox()
        body.addView(list)
        headBox.addView(note("Loading channel…"))
        load({ YouTube.channel(url) }) { r ->
            headBox.removeAllViews()
            r.onFailure { e -> headBox.addView(note(errorText(e))) }
            r.onSuccess { c ->
                val head = hbox().apply { setPadding(dp(20), dp(4), dp(20), dp(8)) }
                val img = ImageView(this).apply { background = rounded(surface(), 999); clipToOutline = true; scaleType = ImageView.ScaleType.CENTER_CROP }
                head.addView(img, lp(dp(64), dp(64)))
                bindImage(img, c.avatar, dp(64), dp(64))
                val col = vbox().apply { setPadding(dp(14), 0, 0, 0) }
                col.addView(raw(c.name + if (c.verified) " ✓" else "", 18f, fg(), tfBold))
                col.addView(raw(count(c.subscribers, "subscribers"), 13.5f, muted()).apply { setPadding(0, dp(4), 0, 0) })
                head.addView(col, lp(0, WRAP) { weight = 1f })
                lateinit var sub: TextView
                fun label() = if (lib.isSubscribed(c.url)) "Subscribed" else "Subscribe"
                sub = pill(label(), primary = !lib.isSubscribed(c.url)) {
                    if (lib.isSubscribed(c.url)) lib.unsubscribe(c.url) else lib.subscribe(YtSubscription(c.url, c.name, c.avatar))
                    feedCache = null
                    sub.text = tr(label())
                }
                head.addView(sub)
                headBox.addView(head)
                if (c.description.isNotBlank()) headBox.addView(raw(c.description, 13.5f, muted()).apply {
                    maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(20), 0, dp(20), dp(8))
                })
                val names = mapOf("videos" to "Videos", "shorts" to "Shorts", "livestreams" to "Live", "playlists" to "Playlists", "podcasts" to "Podcasts")
                val tabs = c.tabs.filter { it.first in names }
                val selected = tabs.firstOrNull { it.first == tab } ?: tabs.firstOrNull()
                tabsBox.addView(chipRow(tabs.map { (id, _) -> chip(names[id] ?: id, id == selected?.first) { show { renderChannel(url, name, id) } } }))
                val handler: ListLinkHandler = selected?.second ?: return@onSuccess
                paged(list, "Nothing here.") { p -> YouTube.channelTab(handler, p) }
            }
        }
    }

    private fun renderPlaylist(url: String, title: String) {
        val body = page(title, true)
        val head = vbox()
        body.addView(head)
        val list = vbox()
        body.addView(list)
        head.addView(note("Loading playlist…"))
        val queue = ArrayList<YtItem>()
        load({ YouTube.playlist(url) }) { r ->
            head.removeAllViews()
            r.onFailure { head.addView(note(errorText(it))) }
            r.onSuccess { pl ->
                head.addView(raw(pl.title, 18f, fg(), tfBold).apply { setPadding(dp(20), 0, dp(20), dp(4)) })
                head.addView(raw(listOf(pl.uploader, if (pl.count >= 0) count(pl.count.toLong(), "videos") else "").filter { it.isNotBlank() }.joinToString(" · "), 13.5f, muted()).apply {
                    setPadding(dp(20), 0, dp(20), dp(8))
                })
                head.addView(pill("Play all", primary = true) { queue.firstOrNull()?.let { openVideo(it, queue.toList(), 0) } },
                    lp(WRAP, WRAP) { setMargins(dp(20), 0, 0, dp(8)) })
                paged(list, "This playlist is empty.", onPage = { queue += it.filter { i -> i.kind == YtItem.Kind.VIDEO } }, first = pl.page) { p ->
                    YouTube.playlistMore(url, p ?: throw IllegalStateException("no page"))
                }
            }
        }
    }

    // endregion

    // region video page & player

    private var player: MpvPlayer? = null
    private val playbackFocus = PlaybackAudioFocus(this) { player }
    private var playerBox: FrameLayout? = null
    private var detailsView: View? = null
    private var fullscreen = false
    private var tickRunnable: Runnable? = null
    private var hideRunnable: Runnable? = null
    private var nowItem: YtItem? = null
    private var nowVideo: YtVideo? = null
    private var artwork: Bitmap? = null
    private var queue: List<YtItem> = emptyList()
    private var queueIndex = -1
    /** The current video plays its audio stream only (quality "Audio only"). */
    private var audioOnlyMode = false

    /** Records the position of the current video and releases the player (leaving the page / switching video). */
    private fun releaseVideo(keepService: Boolean = false) {
        val p = player ?: return
        p.poll()
        val item = nowItem
        if (item != null && p.durationMs > 0) lib.recordWatch(item, p.positionMs, p.durationMs)
        tickRunnable?.let { main.removeCallbacks(it) }
        hideRunnable?.let { main.removeCallbacks(it) }
        tickRunnable = null
        playbackFocus.release()
        p.release()
        player = null
        playerBox = null
        nowVideo = null
        playerHudOverlay = null
        playerSkipOverlay = null
        playerToastOverlay = null
        refreshYouTubePipParams()
        // The radio may own the media session now (it stops when YouTube takes it): leave its service alone.
        val radioOwns = YtPlaybackBridge.controller === RadioPlayer.bridge
        if (!radioOwns) YtPlaybackBridge.controller = null
        // Autoplay to the next video keeps the media service (it may not be startable again from the background).
        if (!keepService && !radioOwns) YtPlaybackService.stop(this)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (fullscreen) setFullscreen(false)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    private fun nextItem(): YtItem? {
        if (queueIndex >= 0 && queueIndex + 1 < queue.size) return queue[queueIndex + 1]
        if (!prefs.getBoolean(PREF_AUTOPLAY, true)) return null
        val v = nowVideo ?: return null
        val watched = lib.history.take(50).mapNotNull { it.videoId }.toSet()
        return v.related.firstOrNull { it.kind == YtItem.Kind.VIDEO && !it.isShort && !it.isLive && it.videoId !in watched }
            ?: v.related.firstOrNull { it.kind == YtItem.Kind.VIDEO }
    }

    private fun playNext() {
        val n = nextItem() ?: return
        releaseVideo(keepService = true)
        if (queueIndex >= 0 && queueIndex + 1 < queue.size) openVideo(n, queue, queueIndex + 1, replace = true) else openVideo(n, replace = true)
    }

    /** Opens the video page (and starts playback). [replace]: swap the current video page instead of stacking another. */
    private fun openVideo(item: YtItem, q: List<YtItem> = emptyList(), index: Int = -1, replace: Boolean = false) {
        // TV: videos play in the app's main player (its HUD, picture settings and remote controls), not on this page;
        // this page stays underneath and comes back as it was when the player closes.
        if (isTvDevice() && item.kind == YtItem.Kind.VIDEO) {
            releaseVideo()
            startActivity(Intent(this, CosmiStreamActivity::class.java)
                .setAction(CosmiStreamActivity.ACTION_PLAY_YOUTUBE)
                .putExtra(CosmiStreamActivity.EXTRA_YT_URL, item.url)
                .putExtra(CosmiStreamActivity.EXTRA_YT_TITLE, item.title)
                .putExtra(CosmiStreamActivity.EXTRA_YT_UPLOADER, item.uploader)
                .putExtra(CosmiStreamActivity.EXTRA_YT_THUMB, item.thumbnail)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            return
        }
        val page = { renderVideo(item, q, index) }
        releaseVideo()
        if (replace) show(page) else go(page)
    }

    private fun isTvDevice(): Boolean = BuildConfig.TV_BUILD ||
        (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun layoutPlayer() {
        val box = playerBox ?: return
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        val full = fullscreen || inPipMode()
        box.layoutParams = if (full) LinearLayout.LayoutParams(MATCH, h) else LinearLayout.LayoutParams(MATCH, minOf(w * 9 / 16, (h * 0.62f).toInt()))
        detailsView?.visibility = if (full) View.GONE else View.VISIBLE
        box.requestLayout()
    }

    private fun setFullscreen(on: Boolean) {
        fullscreen = on
        val ctl = WindowInsetsControllerCompat(window, window.decorView)
        if (on) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ctl.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        layoutPlayer()
        ViewCompat.requestApplyInsets(rootContainer)
    }

    private fun renderVideo(item: YtItem, q: List<YtItem>, index: Int) {
        queue = q
        queueIndex = index
        serial++
        val s = serial
        backHandler = { if (fullscreen) { setFullscreen(false); true } else false }
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg()) }
        val box = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        outer.addView(box)
        playerBox = box
        val scroll = ScrollView(this)
        val details = vbox().apply { setPadding(0, dp(8), 0, dp(32)) }
        scroll.addView(details)
        outer.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        detailsView = scroll
        rootContainer.removeAllViews()
        rootContainer.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        layoutPlayer()

        nowItem = item
        val openingThumb = ArtView(this).setArt(Color.parseColor("#181C2E"), Color.parseColor("#080A12"), item.url.hashCode()).also { art ->
            val ytId = YouTube.videoIdOf(item.url)
            val thumb = item.thumbnail ?: ytId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
            if (thumb != null) images.load(thumb, dp(480), dp(270)) { bmp -> if (bmp != null) art.setImage(bmp, fadeIn = true) }
        }
        val openingOverlay = TorrentBufferOverlay(
            this,
            item.title.ifBlank { "YouTube" },
            item.uploader,
            accent(),
            openingThumb,
            compact = true
        )
        openingOverlay.reset("Loading video…")
        box.addView(openingOverlay, FrameLayout.LayoutParams(MATCH, MATCH))
        details.addView(raw(item.title.ifBlank { tr("Loading…") }, 19f, fg(), tfBold).apply { setPadding(dp(16), dp(8), dp(16), 0) })
        if (item.uploader.isNotBlank()) details.addView(raw(item.uploader, 14f, muted()).apply { setPadding(dp(16), dp(6), dp(16), 0) })

        YouTube.preferHdr = Hdr.passthrough(this)
        load({ YouTube.hardwareDecoders = VideoDecoders.hardware; YouTube.video(item.url) }) { r ->
            r.onFailure { e ->
                box.removeView(openingOverlay)
                box.addView(text(errorText(e), 15f, Color.WHITE).apply { gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), 0) },
                    FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
                details.addView(pill("Retry") { show { renderVideo(item, q, index) } }, lp(WRAP, WRAP) { setMargins(dp(16), dp(12), 0, 0) })
            }
            r.onSuccess { v ->
                if (s != serial) return@onSuccess
                val full = item.copy(title = v.title, uploader = v.uploader, uploaderUrl = v.uploaderUrl, thumbnail = item.thumbnail ?: v.thumbnail,
                    durationSec = v.durationSec, views = v.views, uploadedAt = v.uploadedAt, verified = v.uploaderVerified, isLive = v.isLive)
                nowItem = full
                nowVideo = v
                artwork = null
                v.thumbnail?.let { t -> images.load(t, dp(320), dp(180)) { artwork = it } }
                startPlayer(box, full, v)
                openingOverlay.bringToFront()
                openingOverlay.hideSmoothly()
                fillDetails(details, full, v)
            }
        }
    }

    private fun fillDetails(details: LinearLayout, item: YtItem, v: YtVideo) {
        details.removeAllViews()
        details.addView(raw(v.title, 19f, fg(), tfBold).apply { setPadding(dp(16), dp(8), dp(16), 0); setLineSpacing(0f, 1.1f) })
        val metaView = raw(listOf(count(v.views, if (v.isLive) "watching" else "views"), uploaded(v.uploadedText, v.uploadedAt),
            if (v.likes >= 0) "👍 " + count(v.likes, "").trim() else "").filter { it.isNotBlank() }.joinToString(" · "), 13.5f, muted()).apply {
            setPadding(dp(16), dp(6), dp(16), dp(4))
        }
        details.addView(metaView)
        if (prefs.getBoolean(PREF_RYD, false)) {
            val s = serial
            runNet {
                val votes = runCatching { SponsorBlock.votes(v.id, UA) }.getOrNull()
                main.post {
                    if (s == serial && votes != null && votes.second >= 0) metaView.append(" · 👎 " + count(votes.second, "").trim())
                }
            }
        }
        // Channel row + subscribe.
        val ch = hbox().apply { setPadding(dp(8), dp(6), dp(16), dp(6)) }
        val chRow = channelRow(v.uploaderUrl ?: "", v.uploader + if (v.uploaderVerified) " ✓" else "", v.uploaderAvatar, count(v.subscribers, "subscribers"))
        if (v.uploaderUrl == null) chRow.isClickable = false
        ch.addView(chRow, lp(0, WRAP) { weight = 1f })
        v.uploaderUrl?.let { cu ->
            lateinit var sub: TextView
            fun label() = if (lib.isSubscribed(cu)) "Subscribed" else "Subscribe"
            sub = pill(label(), primary = !lib.isSubscribed(cu)) {
                if (lib.isSubscribed(cu)) lib.unsubscribe(cu) else lib.subscribe(YtSubscription(cu, v.uploader, v.uploaderAvatar))
                feedCache = null
                sub.text = tr(label())
            }
            ch.addView(sub)
        }
        details.addView(ch)
        // Actions.
        lateinit var later: View
        later = chip(laterLabel(lib.isWatchLater(item.url)), false) {
            val on = lib.toggleWatchLater(item)
            (later as TextView).text = laterLabel(on)
        }
        val actions = mutableListOf(later)
        if (!isTv()) actions += chip("Download", false) { YtDownloadDialog.show(this, v.title, v.uploader, "YouTube", v.url) }
        actions += chip("Share", false) { share(v.title, v.url) }
        if (v.chapters.isNotEmpty()) actions += chip("Chapters (${v.chapters.size})", false) { showChapters(v) }
        details.addView(chipRow(actions))
        // Description with clickable timestamps.
        if (v.description.isNotBlank()) {
            val desc = raw(linkify(v.description), 14f, blend(muted(), fg(), 0.4f)).apply {
                setPadding(dp(16), dp(4), dp(16), dp(4))
                setLineSpacing(0f, 1.2f)
                maxLines = 5
                ellipsize = TextUtils.TruncateAt.END
                movementMethod = LinkMovementMethod.getInstance()
            }
            details.addView(desc)
            var expanded = false
            lateinit var more: TextView
            more = clickable(text("Show more", 14f, accent(), tfBold).apply { setPadding(dp(16), dp(6), dp(16), dp(8)); pop(this, TvPop.BUTTON) }) {
                expanded = !expanded
                desc.maxLines = if (expanded) Int.MAX_VALUE else 5
                more.text = tr(if (expanded) "Show less" else "Show more")
            }
            details.addView(more)
        }
        if (v.chapters.isNotEmpty()) {
            details.addView(sectionTitle("Chapters"))
            for (c in v.chapters) {
                details.addView(clickable(hbox().apply {
                    background = interactiveBg(Color.TRANSPARENT, 10)
                    pop(this, TvPop.ROW)
                    layoutParams = rowParams()
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                    addView(raw(clock(c.startMs), 13.5f, accent(), tfBold), lp(dp(64), WRAP))
                    addView(raw(c.title, 14.5f, fg()), lp(0, WRAP) { weight = 1f })
                }) { player?.seekTo(c.startMs) })
            }
        }
        if (queueIndex >= 0 && queue.size > 1) {
            details.addView(sectionTitle("Queue · ${queueIndex + 1} / ${queue.size}"))
            queue.forEachIndexed { i, qi ->
                if (i > queueIndex && i <= queueIndex + 10) details.addView(itemRow(qi) { openVideo(qi, queue, i, replace = true) })
            }
        }
        val related = v.related.filter { it.kind != YtItem.Kind.CHANNEL }
        if (related.isNotEmpty()) {
            val head = hbox().apply { setPadding(0, 0, dp(16), 0) }
            head.addView(sectionTitle("Up next"), lp(0, WRAP) { weight = 1f })
            lateinit var auto: TextView
            auto = chip(if (prefs.getBoolean(PREF_AUTOPLAY, true)) "Autoplay: on" else "Autoplay: off", false) {
                val on = !prefs.getBoolean(PREF_AUTOPLAY, true)
                prefs.edit().putBoolean(PREF_AUTOPLAY, on).apply()
                auto.text = tr(if (on) "Autoplay: on" else "Autoplay: off")
            } as TextView
            head.addView(auto)
            details.addView(head)
            addItemCollection(details, related) { ri ->
                if (ri.kind == YtItem.Kind.VIDEO) openVideo(ri, replace = true) else go { renderPlaylist(ri.url, ri.title) }
            }
        }
    }

    private val TIMESTAMP = Regex("(?<![\\d:])(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?![\\d:])")
    private val URL_RE = Regex("https?://[^\\s]+")

    /** Description text with tappable timestamps (seek) and links (YouTube links open here, others in the browser). */
    private fun linkify(desc: String): CharSequence {
        val sb = SpannableStringBuilder(desc)
        for (m in TIMESTAMP.scan(desc)) {
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val ms = ((h * 3600) + m.groupValues[2].toLong() * 60 + m.groupValues[3].toLong()) * 1000
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) { player?.seekTo(ms) }
            }, m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for (m in URL_RE.scan(desc)) {
            val url = m.value.trimEnd('.', ',', ')')
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    when {
                        YouTube.videoIdOf(url) != null && ("youtube.com" in url || "youtu.be" in url) -> openVideo(YtItem(YtItem.Kind.VIDEO, url, ""), replace = true)
                        else -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    }
                }
            }, m.range.first, m.range.first + url.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    private fun showChapters(v: YtVideo) {
        val labels = v.chapters.map { clock(it.startMs) + "  " + it.title }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Chapters").setItems(labels) { _, i -> player?.seekTo(v.chapters[i].startMs) }.show()
    }

    /**
     * Caption languages in priority order: the shared "preferred subtitle languages" setting
     * (ISO 639-2 codes, see OnlineSubtitles) converted to YouTube's 2-letter codes, then device language, then English.
     */
    private fun preferredLangs(): List<String> {
        val fromSettings = OnlineSubtitles.preferred(prefs).mapNotNull { iso639_1(it) }
        return (fromSettings + listOfNotNull(prefs.getString("subtitle_language", null)?.takeIf { it.isNotBlank() },
            Locale.getDefault().language, "en")).distinct()
    }

    /** "tur" -> "tr"; 2-letter codes pass through; unknown codes are dropped. */
    private fun iso639_1(code: String): String? {
        val c = code.lowercase(Locale.ROOT)
        if (c.length == 2) return c
        return Locale.getISOLanguages().firstOrNull { iso1 ->
            runCatching { Locale(iso1).isO3Language }.getOrNull() == c
        }
    }

    /** Creates the mpv player in [box], loads [v] and wires controls, SponsorBlock and background playback. */
    private fun startPlayer(box: FrameLayout, item: YtItem, v: YtVideo) {
        var onState: () -> Unit = {}
        var onError: (String) -> Unit = {}
        var onTracks: () -> Unit = {}
        val firstQuality = v.defaultQuality(prefs.getInt(PREF_YT_MAX_HEIGHT, 1080)) ?: v.qualities.first()
        val p = try {
            MpvPlayer(this, object : MpvPlayer.Listener {
                override fun onStateChanged() {
                    onState()
                    player?.let { playbackFocus.onState(it) }
                }
                override fun onTracksChanged() = onTracks()
                override fun onChaptersChanged() = Unit
                override fun onError(message: String, httpStatus: Int) = onError(message)
                // HDR formats (picked only on an HDR screen): ExoPlayer, for native HDR output; mpv stays the fallback.
            }, preferExo = (firstQuality.hdr && Hdr.passthrough(this)) || TvPicture.nativePipeline(this))
        } catch (t: Throwable) {
            box.addView(text("Player unavailable: ${t.message}", 14f, Color.WHITE).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            return
        }
        player = p
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        box.addView(p.view, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        box.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (player === p && (l != ol || t != ot || r != or || b != ob)) refreshYouTubePipParams()
        }

        audioOnlyMode = prefs.getBoolean("yt_audio_only", false)
        var audioOnly by ::audioOnlyMode
        var quality: YtQuality = firstQuality
        val langs = preferredLangs()
        // "Captions" setting (PREF_CAPTIONS): once each load's tracks are in, show the caption in the preferred
        // language when on, or keep captions off (still listed in the subtitle picker) when off.
        var captionsPending = false
        onTracks = {
            refreshYouTubePipParams()
            if (captionsPending && p.fileLoaded) {
                captionsPending = false
                val subs = p.tracks.filter { it.type == "sub" }
                if (!prefs.getBoolean(PREF_CAPTIONS, false)) {
                    if (subs.any { it.selected }) p.selectTrack("sub", null)
                } else if (subs.isNotEmpty() && subs.none { it.selected }) {
                    val pick = langs.firstNotNullOfOrNull { l ->
                        subs.firstOrNull { s -> s.lang?.lowercase(Locale.ROOT)?.let { it.startsWith(l) || iso639_1(it) == l } == true }
                    }
                    pick?.let { p.selectTrack("sub", it.id) }
                }
            }
        }
        fun loadAt(ms: Long) {
            captionsPending = true
            val q = YtStreamProxy.playable(if (audioOnly) v.audioOnly ?: quality else quality, LocalMedia.server, v.url)
            val extras = StreamExtras.forYouTube(q, v.subtitles, langs)
            p.setStreamOptions(extras.userAgent, null, if (q.height == 0) emptyList() else extras.audioUrls)
            p.setExternalSubtitles(extras.subtitles)
            p.setVideoEnabled(!audioOnly)
            p.load(q.url, ms)
        }
        loadAt(if (v.isLive) 0L else lib.resumeMs(v.url))

        // Overlay controls.
        val tvPlayer = isTv()
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(85, 0, 0, 0))
            if (tvPlayer) { clipChildren = false; clipToPadding = false }
        }
        box.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        val bottom = vbox().apply {
            val padH = dp(if (tvPlayer) 24 else 12)
            setPadding(padH, dp(22), padH, dp(if (tvPlayer) 18 else 8))
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.argb(225, 0, 0, 0), Color.argb(120, 0, 0, 0), Color.TRANSPARENT)
            )
            if (tvPlayer) { clipChildren = false; clipToPadding = false }
        }
        overlay.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        val segBar = SegmentBar(this)
        val seek = SeekBar(this).apply {
            max = 1
            progressTintList = ColorStateList.valueOf(Color.parseColor("#FF0033"))
            thumbTintList = ColorStateList.valueOf(Color.parseColor("#FF0033"))
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 70))
            keyProgressIncrement = 10_000
            contentDescription = tr("Seek")
        }
        val seekFrame = FrameLayout(this)
        seekFrame.addView(segBar, FrameLayout.LayoutParams(MATCH, dp(4), Gravity.CENTER_VERTICAL).apply { setMargins(dp(16), 0, dp(16), 0) })
        seekFrame.addView(seek, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
        bottom.addView(seekFrame, lp(MATCH, dp(32)))
        val row = hbox()
        fun ctl(res: Int, desc: String, mirror: Boolean = false, onClick: () -> Unit): FrameLayout = clickable(FrameLayout(this).apply {
            background = interactiveBg(Color.argb(110, 0, 0, 0), 999)
            addView(icon(res, 22, Color.WHITE).apply { if (mirror) scaleX = -1f }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            contentDescription = tr(desc)
            pop(this, TvPop.BUTTON)
        }, onClick)
        val playBtn = ctl(R.drawable.ic_pause, "Play / pause") { p.togglePause() }
        row.addView(ctl(R.drawable.ic_replay10, "Back 10 seconds") { p.seekBy(-10_000) }, lp(dp(42), dp(42)))
        row.addView(playBtn, lp(dp(46), dp(46)) { marginStart = dp(8); marginEnd = dp(8) })
        row.addView(ctl(R.drawable.ic_replay10, "Forward 10 seconds", mirror = true) { p.seekBy(10_000) }, lp(dp(42), dp(42)))
        val time = text("0:00 / --:--", 12.5f, Color.WHITE, tfMedium).apply { setPadding(dp(10), 0, 0, 0) }
        row.addView(time, lp(0, WRAP) { weight = 1f })
        fun small(label: String, onClick: (TextView) -> Unit): TextView = text(label, 12.5f, Color.WHITE, tfBold).apply {
            background = interactiveBg(Color.argb(110, 0, 0, 0), 999)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            clickable(this) { onClick(this) }
            pop(this, TvPop.BUTTON)
        }
        val qualityBtn = small(if (audioOnly) "Audio" else quality.label) { tv ->
            val opts = v.qualities
            AlertDialog.Builder(this).setTitle("Quality").setItems(opts.map { it.label + (it.codec?.let { c -> "  ·  " + c.substringBefore('.') } ?: "") }.toTypedArray()) { _, i ->
                p.poll()
                val pos = p.positionMs
                val pick = opts[i]
                audioOnly = pick.height == 0
                prefs.edit().putBoolean("yt_audio_only", audioOnly).apply()
                if (!audioOnly) {
                    quality = pick
                    if (pick.height in 1..4320) prefs.edit().putInt(PREF_YT_MAX_HEIGHT, maxOf(pick.height, 144)).apply()
                }
                tv.text = if (audioOnly) tr("Audio") else pick.label
                loadAt(if (v.isLive) 0L else pos)
            }.show()
        }
        val ccBtn = small("CC") { _ ->
            val subs = p.tracks.filter { it.type == "sub" }
            val labels = listOf("Off") + subs.map { it.label() }
            AlertDialog.Builder(this).setTitle("Captions").setItems(labels.toTypedArray()) { _, i ->
                p.selectTrack("sub", if (i == 0) null else subs[i - 1].id)
            }.show()
        }
        val speedBtn = small("1×") { tv ->
            val speeds = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
            AlertDialog.Builder(this).setTitle("Speed").setItems(speeds.map { "${it}×" }.toTypedArray()) { _, i ->
                p.speed = speeds[i]
                tv.text = "${speeds[i]}×".replace(".0×", "×")
            }.show()
        }
        val nextBtn = ctl(R.drawable.ic_skip_next, "Next video") { playNext() }
        val pipBtn = if (canUsePip()) ctl(R.drawable.ic_pip, "Picture-in-Picture") { enterYouTubePip() } else null
        val fsBtn = small("⛶") { setFullscreen(!fullscreen) }
        for (b in listOf<View>(ccBtn, speedBtn, qualityBtn)) row.addView(b, lp(WRAP, WRAP) { marginStart = dp(6) })
        row.addView(nextBtn, lp(dp(38), dp(38)) { marginStart = dp(6) })
        pipBtn?.let { row.addView(it, lp(dp(38), dp(38)) { marginStart = dp(6) }) }
        row.addView(fsBtn, lp(WRAP, WRAP) { marginStart = dp(6) })
        bottom.addView(row, lp(MATCH, WRAP))
        playerHudOverlay = overlay
        val chapterLabel = text("", 12.5f, withAlpha(Color.WHITE, 220), tfMedium).apply { setPadding(dp(14), dp(10), dp(14), 0) }
        overlay.addView(chapterLabel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        // SponsorBlock skip button + toast.
        val skipBtn = text("", 13.5f, Color.BLACK, tfBold).apply {
            background = interactiveBg(Color.WHITE, 999)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            visibility = View.GONE
            pop(this, TvPop.BUTTON)
        }
        box.addView(skipBtn, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, dp(16), dp(90)) })
        playerSkipOverlay = skipBtn
        val toast = text("", 13.5f, Color.WHITE, tfMedium).apply {
            background = rounded(Color.argb(220, 20, 20, 24), 999)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            visibility = View.GONE
        }
        box.addView(toast, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START or Gravity.BOTTOM).apply { setMargins(dp(16), 0, 0, dp(90)) })
        playerToastOverlay = toast
        var segments: List<SponsorBlock.Segment> = emptyList()
        val handled = HashSet<String>()
        var undo: SponsorBlock.Segment? = null
        val hideToast = Runnable { toast.visibility = View.GONE; undo = null }
        clickable(toast) { undo?.let { u -> p.seekTo(u.startMs) }; toast.visibility = View.GONE }
        if (prefs.getBoolean(PREF_SB, true) && !v.isLive) {
            val cats = SponsorBlock.CATEGORIES.map { it.first }.filter { sbMode(it) != SponsorBlock.Mode.OFF }
            val s = serial
            runNet {
                val segs = runCatching { SponsorBlock.segments(v.id, cats, UA) }.getOrDefault(emptyList())
                main.post {
                    if (s != serial || player !== p) return@post
                    segments = segs
                    segBar.segments = segs
                }
            }
        }

        var dragging = false
        var shownSecond = -1L
        var shownDuration = -1L
        var shownPaused: Boolean? = null
        var shownChapter: String? = null
        // The controls' position, time, button and chapter, touched only when they can be seen and have changed.
        fun refreshControls() {
            if (overlay.visibility != View.VISIBLE) return
            val pos = p.positionMs
            val dur = p.durationMs
            if (!dragging && dur > 0 && (pos / 1000 != shownSecond || dur != shownDuration)) {
                seek.max = dur.toInt()
                seek.progress = pos.toInt()
                segBar.durationMs = dur
            }
            if (!dragging && (pos / 1000 != shownSecond || dur != shownDuration)) {
                shownSecond = pos / 1000
                shownDuration = dur
                time.text = clock(pos) + " / " + if (dur > 0) clock(dur) else if (v.isLive) "LIVE" else "--:--"
            }
            val paused = p.paused || p.eofReached
            if (paused != shownPaused) {
                shownPaused = paused
                (playBtn.getChildAt(0) as ImageView).setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
            }
            val chapter = v.chapters.lastOrNull { it.startMs <= pos }?.title
            if (chapter != null && chapter != shownChapter) {
                shownChapter = chapter
                chapterLabel.text = chapter
            }
        }

        // Show / hide controls.
        fun showControls(focus: Boolean) {
            overlay.visibility = View.VISIBLE
            refreshControls()
            hideRunnable?.let { main.removeCallbacks(it) }
            val r = Runnable { if (!p.paused && player === p) overlay.visibility = View.GONE }
            hideRunnable = r
            main.postDelayed(r, 4000)
            if (focus && !playBtn.hasFocus()) playBtn.requestFocus()
        }
        p.view.setOnClickListener { if (overlay.visibility == View.VISIBLE) overlay.visibility = View.GONE else showControls(false) }
        overlay.setOnClickListener { overlay.visibility = View.GONE }
        showControls(false)

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) { time.text = clock(progress.toLong()) + " / " + clock(p.durationMs); showControls(false) }
            }
            override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) { dragging = false; shownSecond = -1L; p.seekTo(sb.progress.toLong()) }
        })
        seek.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                p.seekBy(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -10_000 else 10_000)
                showControls(false)
                true
            } else false
        }

        onError = { msg ->
            toast.text = tr("Playback error: $msg")
            toast.visibility = View.VISIBLE
        }
        var lastRecord = 0L
        var lastPlaying = false
        val tick = object : Runnable {
            override fun run() {
                if (player !== p) return
                p.poll()
                val dur = p.durationMs
                refreshControls()
                // SponsorBlock.
                val seg = SponsorBlock.segmentAt(segments, p.positionMs)
                if (seg != null && seg.uuid !in handled) {
                    when (sbMode(seg.category)) {
                        SponsorBlock.Mode.SKIP -> {
                            handled += seg.uuid
                            p.seekTo(seg.endMs)
                            undo = seg
                            toast.text = tr("Skipped ${segmentName(seg)} · Undo")
                            toast.visibility = View.VISIBLE
                            main.removeCallbacks(hideToast)
                            main.postDelayed(hideToast, 5000)
                        }
                        SponsorBlock.Mode.BUTTON -> {
                            if (skipBtn.visibility != View.VISIBLE) {
                                skipBtn.text = tr("Skip ${segmentName(seg)} ›")
                                skipBtn.visibility = View.VISIBLE
                                clickable(skipBtn) { handled += seg.uuid; p.seekTo(seg.endMs); skipBtn.visibility = View.GONE }
                            }
                        }
                        SponsorBlock.Mode.OFF -> Unit
                    }
                } else if (seg == null && skipBtn.visibility == View.VISIBLE) {
                    skipBtn.visibility = View.GONE
                }
                val now = System.currentTimeMillis()
                if (dur > 0 && now - lastRecord > 15_000) {
                    lastRecord = now
                    nowItem?.let { lib.recordWatch(it, p.positionMs, dur) }
                }
                val playing = p.fileLoaded && !p.paused && !p.eofReached
                if (playing != lastPlaying) {
                    lastPlaying = playing
                    refreshYouTubePipParams()
                    if (playing && prefs.getBoolean(PREF_BACKGROUND, true)) YtPlaybackService.start(this@YouTubeActivity)
                }
                if (p.eofReached && dur > 0 && !v.isLive) {
                    nowItem?.let { lib.recordWatch(it, dur, dur) }
                    if (nextItem() != null) { playNext(); return }
                }
                main.postDelayed(this, 250)
            }
        }
        tickRunnable = tick
        main.post(tick)
        onState = {
            refreshYouTubePipParams()
            if (p.paused && !inPipMode()) showControls(false)
        }
        refreshYouTubePipParams()

        YtPlaybackBridge.controller = object : YtPlaybackBridge.Controller {
            override val title get() = v.title
            override val artist get() = v.uploader
            override val artwork get() = this@YouTubeActivity.artwork
            override val isPlaying get() = player === p && p.fileLoaded && !p.paused && !p.eofReached
            override val positionMs get() = p.positionMs
            override val durationMs get() = p.durationMs
            override val hasNext get() = nextItem() != null
            override fun play() = p.play()
            override fun pause() = p.pause()
            override fun next() = playNext()
            override fun seekTo(ms: Long) = p.seekTo(ms)
            override fun stop() { p.pause() }
        }

        // D-pad on the player: OK shows the controls; left / right seek while they're hidden.
        box.isFocusable = true
        box.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN || player !== p) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { showControls(true); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (overlay.visibility != View.VISIBLE) { p.seekBy(-10_000); true } else false
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (overlay.visibility != View.VISIBLE) { p.seekBy(10_000); true } else false
                else -> false
            }
        }
        box.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val p = player
        if (p != null && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { p.togglePause(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { p.play(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { p.pause(); return true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { playNext(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p.seekBy(10_000); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { p.seekBy(-10_000); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // endregion
}

/** Thin bar under the seek bar marking SponsorBlock segments in their category colours. */
private class SegmentBar(ctx: android.content.Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var segments: List<SponsorBlock.Segment> = emptyList()
        set(value) { field = value; invalidate() }
    var durationMs: Long = 0L
        set(value) { if (field != value) { field = value; invalidate() } }

    override fun onDraw(canvas: Canvas) {
        val d = durationMs
        if (d <= 0) return
        for (s in segments) {
            paint.color = SponsorBlock.color(s.category)
            val l = width * (s.startMs.toFloat() / d)
            val r = width * (s.endMs.toFloat() / d)
            canvas.drawRect(l, 0f, maxOf(r, l + 2f), height.toFloat(), paint)
        }
    }
}
