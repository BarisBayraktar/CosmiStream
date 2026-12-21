package app.cosmistream.android

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.cosmistream.android.ArtView.Companion.blend
import app.cosmistream.android.ArtView.Companion.withAlpha
import app.cosmistream.metadata.ArtworkProvider
import app.cosmistream.metadata.MetadataProvider
import app.cosmistream.model.MediaId
import app.cosmistream.playback.EpisodeRef
import app.cosmistream.playback.NextEpisodeConfig
import app.cosmistream.playback.NextEpisodeController
import app.cosmistream.playback.NextEpisodeOverlayState
import app.cosmistream.playback.SkipBehavior
import app.cosmistream.playback.SkipController
import app.cosmistream.playback.SkipOverlayState
import app.cosmistream.playback.SkipPreferences
import app.cosmistream.playback.SkipSegment
import app.cosmistream.playback.SkipSegmentType
import app.cosmistream.sources.WebSource
import app.cosmistream.theme.AppTheme
import app.cosmistream.update.ReleaseAssetMatcher
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Nuvio / Stremio inspired Android & Android TV host activity.
 *
 * Layout: full-bleed hero home, floating pill bottom navigation (Home / Search / Library / Profile),
 * Nuvio-style grouped settings with sub-pages, Stremio-style dropdown filters and poster grids.
 * Supports touch + D-pad navigation, custom themes, Intro Skip, Next Episode, and Auto-Update.
 */
class CosmiStreamActivity : AppCompatActivity() {

    private data class ShowItem(
        val id: String,
        val title: String,
        val type: String,
        val year: Int,
        val rating: String,
        val quality: String,
        val genre: String,
        val certification: String,
        val language: String,
        val duration: String,
        val synopsis: String,
        val epCode: String?,
        val nextEpCode: String?,
        val nextEpTitle: String?,
        val progress: Int,
        val artTopHex: String,
        val artBottomHex: String
    ) {
        val isSeries: Boolean get() = type.equals("Series", ignoreCase = true)
        val seed: Int get() = id.hashCode()

        /** "S01E02" -> "S1 E2" (Nuvio style). */
        fun shortEp(code: String?): String? {
            if (code == null) return null
            val m = Regex("""S(\d+)E(\d+)""").find(code) ?: return code
            return "S${m.groupValues[1].toInt()} E${m.groupValues[2].toInt()}"
        }
    }

    private data class EpisodeRow(val number: Int, val title: String, val duration: String, val airDate: String, val overview: String, val watched: Boolean)

    private data class AddonRow(
        val id: String,
        val name: String,
        val description: String,
        val types: String,
        val tags: List<String>,
        val protected: Boolean
    )

    private val catalog = listOf(
        ShowItem("tt1727587", "Sintel", "Series", 2026, "8.9", "4K · DV", "Fantasy", "TV-14", "EN", "42m",
            "A lone wanderer crosses frozen realms searching for the dragon she once rescued.",
            "S01E02", "S01E03", "The Obsidian Gate", 64, "#7A2B45", "#12162A"),
        ShowItem("tt2285752", "Tears of Steel", "Movie", 2025, "8.4", "4K · HDR10", "Sci-Fi", "PG-13", "EN", "1h 54m",
            "Scientists race to rewrite a crucial memory inside a neon-drenched Amsterdam.",
            null, null, null, 38, "#1A4A70", "#0D1222"),
        ShowItem("tt4821368", "Cosmos Laundromat", "Series", 2026, "8.7", "4K · HDR10+", "Sci-Fi", "TV-PG", "EN", "38m",
            "A strange traveler offers a chance to live any life across infinite worlds.",
            "S01E04", "S01E05", "First Cycle", 82, "#3A3488", "#101428"),
        ShowItem("tt9054692", "Spring", "Movie", 2024, "8.6", "4K · HDR10", "Animation", "PG", "EN", "1h 28m",
            "A shepherdess and her hound confront ancient spirits above the mist.",
            null, null, null, 0, "#24635A", "#0F1822"),
        ShowItem("tt2184991", "Charge", "Series", 2026, "8.5", "4K · DV", "Action", "TV-14", "EN", "48m",
            "An intruder outsmarts autonomous guardians inside an orbital power plant.",
            "S02E01", "S02E02", "High Voltage", 21, "#7A4A1C", "#131524"),
        ShowItem("tt0807840", "Elephants Dream", "Movie", 2023, "8.1", "1080p", "Sci-Fi", "PG", "EN", "1h 42m",
            "Two explorers navigate the impossible gears and surreal corridors of an endless living machine.",
            null, null, null, 0, "#4A3F7A", "#0E1120"),
        ShowItem("tt1254207", "Big Buck Bunny", "Movie", 2024, "8.0", "4K · SDR", "Animation", "G", "EN", "1h 12m",
            "A peaceful woodland morning turns into an inventive chain of slapstick contraptions.",
            null, null, null, 0, "#2F6B3F", "#0E181C"),
        ShowItem("tt3091421", "Wing It!", "Series", 2025, "8.3", "4K · HDR10", "Comedy", "TV-G", "EN", "30m",
            "An ambitious inventor and a chaotic feline co-pilot attempt to launch a handmade rocket.",
            "S01E01", "S01E02", "Booster Ignition", 0, "#74407A", "#121324")
    )

    private val builtInAddons = listOf(
        AddonRow("core.introdb", "IntroDB Skip Segments", "Intro, recap & credits timestamps with chapter fallback.", "movie / series", listOf("Official", "Protected"), true),
        AddonRow("core.stremio", "Stremio HTTP Protocol", "Data-only catalog, metadata, stream & subtitle bridge.", "movie / series", listOf("Official", "Protected"), true),
        AddonRow("community.cinemeta", "Cinemeta", "The official add-on for movie and series catalogs.", "movie / series", listOf("Official"), false),
        AddonRow("community.opensubs", "OpenSubtitles v3", "Multi-language subtitles for movies and TV shows.", "series / movie / other", listOf("Official"), false),
        AddonRow("community.watchhub", "WatchHub", "Find where to stream your favourite movies and shows.", "movie / series", listOf("Community"), false)
    )

    private val iptvChannels = listOf(
        Triple("NASA TV UHD", "Science & Space", "ISS Live Earth Views (4K)"),
        Triple("Blender Open Cinema", "Movies", "Sintel · Director's Cut"),
        Triple("World News 24", "News", "Global Evening Briefing")
    )

    private enum class Tab { HOME, SEARCH, LIBRARY, PROFILE }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("cosmistream_prefs", MODE_PRIVATE) }

    private var activeTab = Tab.HOME
    private var settingsPage: String? = null
    private var activeProfile = "Default"
    private var profiles = mutableListOf("Default")
    private var heroIndex = 0
    private var searchQuery = ""
    private var discoverType = "All types"
    private var discoverSort = "Popular"
    private var discoverGenre = "All genres"
    private var libraryFilter = "All Types"
    private var librarySort = "Last Watched"
    private var activeTheme: AppTheme = AppTheme.BUILT_IN.first()
    private var customThemes = mutableListOf<AppTheme>()
    private var customWebSources = mutableListOf<WebSource>()
    private var libraryIds = mutableSetOf("tt1727587", "tt4821368")
    private var installedAddons = mutableSetOf("core.introdb", "core.stremio", "community.cinemeta")
    private var customAddonUrls = mutableSetOf<String>()
    private var latestVersion: String? = null
    private var latestApkUrl: String? = null
    private var latestReleaseUrl: String = RELEASES_PAGE_URL
    private var deepLinkNotice: String? = null
    private var playerTickRunnable: Runnable? = null
    private var heroRotateRunnable: Runnable? = null

    private var topInset = 0
    private var bottomInset = 0
    private var rerender: () -> Unit = {}
    private var backAction: (() -> Unit)? = null

    private lateinit var rootContainer: FrameLayout

    private val tfRegular: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    private val tfMedium: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val tfBold: Typeface by lazy { Typeface.create("sans-serif", Typeface.BOLD) }
    private val tfBlack: Typeface by lazy { Typeface.create("sans-serif-black", Typeface.NORMAL) }

    // region lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadSavedState()
        deepLinkNotice = parseMediaDeepLink(intent?.data)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        topInset = systemDimen("status_bar_height")

        rootContainer = FrameLayout(this)
        setContentView(rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            if (bars.top != topInset || bars.bottom != bottomInset) {
                topInset = bars.top
                bottomInset = bars.bottom
                rerender()
            }
            insets
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val action = backAction
                if (action != null) {
                    action()
                } else {
                    // Let the system handle it (finish / move task to back), then re-arm for when we resume.
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        val skipGate = deepLinkNotice != null ||
            (prefs.getBoolean("remember_profile", false) && prefs.contains("active_profile"))
        if (skipGate) renderShell() else renderProfileGate(fromShell = false)

        if (prefs.getBoolean("update_auto", true)) {
            checkForUpdates(interactive = false)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPlayerTick()
        stopHeroRotation()
        executor.shutdownNow()
    }

    private fun systemDimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    // endregion

    // region persistence

    private fun loadSavedState() {
        customThemes.clear()
        val rawCustom = prefs.getStringSet("custom_themes", emptySet()).orEmpty()
        for (entry in rawCustom) {
            runCatching { AppTheme.fromJson(entry) }.getOrNull()?.let { customThemes += it }
        }
        val savedThemeId = prefs.getString("theme_id", AppTheme.DEFAULT_ID) ?: AppTheme.DEFAULT_ID
        activeTheme = allThemes().firstOrNull { it.id == savedThemeId } ?: AppTheme.BUILT_IN.first()
        prefs.getStringSet("library_ids", null)?.let { libraryIds = it.toMutableSet() }
        prefs.getStringSet("installed_addons", null)?.let { installedAddons = it.toMutableSet() }
        prefs.getStringSet("custom_addon_urls", null)?.let { customAddonUrls = it.toMutableSet() }
        val savedProfiles = prefs.getStringSet("profiles", null)?.filter { it.isNotBlank() }?.sorted()
        if (!savedProfiles.isNullOrEmpty()) {
            profiles = savedProfiles.toMutableList()
        }
        activeProfile = prefs.getString("active_profile", profiles.first())?.takeIf { it in profiles } ?: profiles.first()
        customWebSources.clear()
        for (raw in prefs.getStringSet("custom_web_sources", emptySet()).orEmpty()) {
            val parts = raw.split("|")
            if (parts.size >= 4) {
                runCatching {
                    WebSource(parts[0], parts[1], parts[2], parts[3], parts.getOrElse(4) { "Custom HTTPS source" }, false)
                }.getOrNull()?.let { customWebSources += it }
            }
        }
    }

    private fun allWebSources(): List<WebSource> = WebSource.BUILT_IN_OPEN_SOURCES + customWebSources

    private fun saveCustomWebSources() {
        val encoded = customWebSources.map {
            listOf(it.id, it.name, it.url, it.category, it.description).joinToString("|") { s -> s.replace("|", " ") }
        }.toSet()
        prefs.edit().putStringSet("custom_web_sources", encoded).apply()
    }

    private fun saveProfiles() {
        prefs.edit()
            .putStringSet("profiles", profiles.toSet())
            .putString("active_profile", activeProfile)
            .apply()
    }

    private fun saveLibrary() {
        prefs.edit().putStringSet("library_ids", libraryIds.toSet()).apply()
    }

    private fun toggleLibrary(item: ShowItem) {
        if (item.id in libraryIds) libraryIds.remove(item.id) else libraryIds.add(item.id)
        saveLibrary()
    }

    private fun activeMetadataProviderFor(item: ShowItem): MetadataProvider {
        val override = prefs.getString("meta_override_${item.id}", null)
        val raw = override ?: if (item.isSeries) {
            prefs.getString("meta_series_provider", MetadataProvider.TMDB.name)
        } else {
            prefs.getString("meta_movie_provider", MetadataProvider.TMDB.name)
        }
        return runCatching { MetadataProvider.valueOf(raw ?: MetadataProvider.TMDB.name) }
            .getOrDefault(MetadataProvider.TMDB)
    }

    private fun allThemes(): List<AppTheme> = AppTheme.BUILT_IN + customThemes

    private fun saveCustomThemes() {
        val set = customThemes.map { AppTheme.toJson(it) }.toSet()
        prefs.edit().putStringSet("custom_themes", set).apply()
    }

    // endregion

    // region colors & primitives

    private fun bgColor() = Color.parseColor(activeTheme.backgroundHex)
    private fun surfaceColor() = Color.parseColor(activeTheme.surfaceHex)
    private fun accentColor() = Color.parseColor(activeTheme.accentHex)
    private fun textColor() = Color.parseColor(activeTheme.textHex)
    private fun mutedColor() = Color.parseColor(activeTheme.mutedTextHex)
    private fun dividerColor() = blend(surfaceColor(), textColor(), 0.07f)
    private fun raisedColor() = blend(surfaceColor(), textColor(), 0.06f)

    private fun isLight(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0 > 0.52

    private fun onAccentColor(): Int = if (isLight(accentColor())) Color.parseColor("#0B132B") else Color.WHITE

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float): Float = v * resources.displayMetrics.density

    private fun screenW(): Int = resources.displayMetrics.widthPixels
    private fun screenH(): Int = resources.displayMetrics.heightPixels

    private fun rounded(fill: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dpf(radiusDp.toFloat())
            if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
        }

    /** Fill + D-pad focus ring + touch ripple. */
    private fun interactiveBg(fill: Int, radiusDp: Int, strokeColor: Int? = null): Drawable {
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(blend(fill, textColor(), 0.06f), radiusDp, accentColor(), 2))
            addState(intArrayOf(), rounded(fill, radiusDp, strokeColor))
        }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(textColor(), 36)), states, rounded(Color.WHITE, radiusDp))
    }

    private fun focusRingForeground(radiusDp: Int): Drawable {
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(Color.TRANSPARENT, radiusDp, accentColor(), 3))
            addState(intArrayOf(), rounded(Color.TRANSPARENT, radiusDp))
        }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(Color.WHITE, 40)), states, rounded(Color.WHITE, radiusDp))
    }

    private fun clickable(v: View, onClick: () -> Unit): View {
        v.isFocusable = true
        v.isClickable = true
        v.setOnClickListener { onClick() }
        return v
    }

    private fun text(value: String, sizeSp: Float, color: Int, face: Typeface = tfRegular): TextView =
        TextView(this).apply {
            text = value
            textSize = sizeSp
            setTextColor(color)
            typeface = face
            includeFontPadding = false
        }

    private fun icon(res: Int, sizeDp: Int, tint: Int): ImageView = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    private fun lp(w: Int, h: Int, block: LinearLayout.LayoutParams.() -> Unit = {}) =
        LinearLayout.LayoutParams(w, h).apply(block)

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun hbox(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun spacer(hDp: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(hDp)) }

    private fun applySystemBarAppearance(lightContent: Boolean) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !lightContent
            isAppearanceLightNavigationBars = !lightContent
        }
    }

    private fun avatarColor(name: String): Int {
        val palette = listOf("#3E60B2", "#AC722E", "#308A6C", "#8E4286", "#B83E4A", "#2F7FA8")
        return Color.parseColor(palette[(name.hashCode() and 0x7FFFFFFF) % palette.size])
    }

    private fun avatar(name: String, sizeDp: Int, ring: Boolean): View {
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            if (ring) background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), accentColor())
            }
        }
        val inset = if (ring) dp(3) else 0
        val inner = TextView(this).apply {
            text = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            textSize = sizeDp * 0.38f
            typeface = tfBold
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                colors = intArrayOf(blend(avatarColor(name), Color.WHITE, 0.15f), avatarColor(name))
                gradientType = GradientDrawable.LINEAR_GRADIENT
            }
        }
        frame.addView(inner, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(inset, inset, inset, inset) })
        return frame
    }

    // endregion

    // region shell & navigation

    private fun resetTransientState() {
        stopPlayerTick()
        stopHeroRotation()
    }

    private fun renderShell() {
        resetTransientState()
        rerender = { renderShell() }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val body = vbox()
        when (activeTab) {
            Tab.HOME -> buildHome(body)
            Tab.SEARCH -> buildSearch(body)
            Tab.LIBRARY -> buildLibrary(body)
            Tab.PROFILE -> buildSettings(body)
        }
        body.addView(spacer(120 + (bottomInset / resources.displayMetrics.density).toInt()))
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(buildBottomNav(compact = activeTab == Tab.PROFILE && settingsPage != null))

        backAction = when {
            activeTab == Tab.PROFILE && settingsPage != null -> { { settingsPage = null; renderShell() } }
            activeTab != Tab.HOME -> { { activeTab = Tab.HOME; renderShell() } }
            else -> null
        }

        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun switchTab(tab: Tab) {
        if (tab == activeTab && tab == Tab.PROFILE && settingsPage != null) {
            settingsPage = null
        } else if (tab != activeTab) {
            settingsPage = null
        }
        activeTab = tab
        renderShell()
    }

    /** Floating Nuvio-style pill navigation bar. Compact (icon-only) on settings sub-pages. */
    private fun buildBottomNav(compact: Boolean): View {
        val navHeight = if (compact) 64 else 70
        val sideMargin = if (compact) 64 else 28
        val bar = hbox().apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    withAlpha(blend(surfaceColor(), accentColor(), 0.10f), 245),
                    withAlpha(blend(bgColor(), surfaceColor(), 0.6f), 245)
                )
            ).apply {
                cornerRadius = dpf(999f)
                setStroke(dp(1), withAlpha(blend(surfaceColor(), accentColor(), 0.35f), 200))
            }
            elevation = dpf(16f)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val items = listOf(
            Triple(Tab.HOME, "Home", R.drawable.ic_home),
            Triple(Tab.SEARCH, "Search", R.drawable.ic_search),
            Triple(Tab.LIBRARY, "Library", R.drawable.ic_library),
            Triple(Tab.PROFILE, "Profile", 0)
        )
        for ((tab, label, iconRes) in items) {
            val active = tab == activeTab
            val tint = if (active) accentColor() else blend(mutedColor(), textColor(), 0.25f)
            val cell = vbox().apply {
                gravity = Gravity.CENTER
                background = if (active) {
                    rounded(withAlpha(accentColor(), 46), 999)
                } else interactiveBg(Color.TRANSPARENT, 999)
                contentDescription = label
            }
            if (iconRes != 0) {
                cell.addView(icon(iconRes, 26, tint))
            } else {
                cell.addView(avatar(activeProfile, 28, ring = active))
            }
            if (!compact) {
                cell.addView(text(label, 12.5f, tint, if (active) tfBold else tfMedium).apply {
                    setPadding(0, dp(3), 0, 0)
                })
            }
            clickable(cell) { switchTab(tab) }
            bar.addView(cell, lp(0, MATCH) { weight = 1f })
        }
        return bar.apply {
            layoutParams = FrameLayout.LayoutParams(MATCH, dp(navHeight), Gravity.BOTTOM).apply {
                setMargins(dp(sideMargin), 0, dp(sideMargin), dp(14) + bottomInset)
            }
        }
    }

    private fun pageHeader(body: LinearLayout, title: String, showBack: Boolean, onBack: () -> Unit = {}) {
        val row = hbox().apply { setPadding(dp(20), topInset + dp(if (showBack) 44 else 28), dp(20), dp(14)) }
        if (showBack) {
            val back = icon(R.drawable.ic_back, 28, textColor()).apply {
                setPadding(dp(2), dp(2), dp(2), dp(2))
                background = interactiveBg(Color.TRANSPARENT, 999)
                contentDescription = "Back"
            }
            clickable(back) { onBack() }
            row.addView(back, lp(dp(40), dp(40)) { marginEnd = dp(14) })
        }
        row.addView(text(title, if (showBack) 36f else 38f, textColor(), tfBlack).apply {
            letterSpacing = -0.02f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, lp(0, WRAP) { weight = 1f })
        body.addView(row)
    }

    private fun sectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null): View {
        val row = hbox().apply { setPadding(dp(20), dp(26), dp(16), dp(12)) }
        row.addView(text(title, 21f, textColor(), tfBold), lp(0, WRAP) { weight = 1f })
        if (action != null && onAction != null) {
            val btn = hbox().apply {
                setPadding(dp(10), dp(6), dp(4), dp(6))
                background = interactiveBg(Color.TRANSPARENT, 999)
            }
            btn.addView(text(action.uppercase(), 12.5f, mutedColor(), tfBold).apply { letterSpacing = 0.06f })
            btn.addView(icon(R.drawable.ic_chevron_right, 20, mutedColor()))
            clickable(btn, onAction)
            row.addView(btn)
        }
        return row
    }

    // endregion

    // region profile gate

    private fun renderProfileGate(fromShell: Boolean) {
        resetTransientState()
        rerender = { renderProfileGate(fromShell) }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))

        val root = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = screenW() * 1.1f
                setGradientCenter(0.85f, 0.05f)
                colors = intArrayOf(blend(bgColor(), accentColor(), 0.10f), bgColor())
            }
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val col = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), topInset + dp(64), dp(24), bottomInset + dp(32))
        }

        val logoRow = hbox().apply { gravity = Gravity.CENTER }
        logoRow.addView(ImageView(this).apply {
            setImageResource(if (isLight(bgColor())) R.drawable.ic_logo_light else R.drawable.ic_logo_dark)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        })
        logoRow.addView(text("cosmistream", 24f, textColor(), tfBold).apply {
            letterSpacing = 0.02f
            setPadding(dp(10), 0, 0, 0)
        })
        col.addView(logoRow)
        col.addView(text("Who's watching?", 32f, textColor(), tfBlack).apply {
            gravity = Gravity.CENTER
            letterSpacing = -0.01f
            setPadding(0, dp(26), 0, dp(40))
        })

        val cols = if (screenW() / resources.displayMetrics.density > 600) 4 else 2
        val cellSize = 132
        val grid = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val entries: List<String?> = profiles + listOf(null)
        for (rowItems in entries.chunked(cols)) {
            val row = hbox().apply { gravity = Gravity.CENTER }
            for (name in rowItems) {
                val cell = vbox().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(10), dp(8), dp(10), dp(16))
                }
                val ring = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(blend(bgColor(), surfaceColor(), 0.7f))
                        setStroke(dp(4), blend(surfaceColor(), textColor(), 0.08f))
                    }
                    foreground = StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(4), accentColor())
                        })
                    }
                }
                if (name != null) {
                    val inner = avatar(name, 96, ring = false)
                    ring.addView(inner, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
                } else {
                    ring.addView(icon(R.drawable.ic_add, 40, mutedColor()), FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
                }
                cell.addView(ring, lp(dp(cellSize), dp(cellSize)))
                cell.addView(text(name ?: "Add Profile", 17f, if (name != null) textColor() else mutedColor(), tfBold).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(14), 0, 0)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, lp(dp(cellSize), WRAP))
                clickable(ring) {
                    if (name != null) {
                        activeProfile = name
                        saveProfiles()
                        activeTab = Tab.HOME
                        settingsPage = null
                        renderShell()
                    } else {
                        promptProfileName("Add Profile", "") { clean ->
                            profiles.add(clean)
                            activeProfile = clean
                            saveProfiles()
                            renderProfileGate(fromShell)
                        }
                    }
                }
                row.addView(cell)
            }
            grid.addView(row)
        }
        col.addView(grid)

        val manage = text("Manage Profiles", 17f, mutedColor(), tfBold).apply {
            gravity = Gravity.CENTER
            setPadding(dp(30), dp(14), dp(30), dp(14))
            background = interactiveBg(Color.TRANSPARENT, 999, blend(bgColor(), textColor(), 0.28f))
        }
        clickable(manage) { showManageProfilesDialog { renderProfileGate(fromShell) } }
        col.addView(manage, lp(WRAP, WRAP) { topMargin = dp(24) })

        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        if (fromShell) {
            val back = FrameLayout(this).apply {
                background = interactiveBg(withAlpha(surfaceColor(), 230), 999)
                addView(icon(R.drawable.ic_back, 24, textColor()), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                contentDescription = "Back"
            }
            clickable(back) { renderShell() }
            root.addView(back, FrameLayout.LayoutParams(dp(48), dp(48)).apply {
                setMargins(dp(18), topInset + dp(16), 0, 0)
            })
            backAction = { renderShell() }
        } else {
            backAction = null
        }

        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun promptProfileName(title: String, initial: String, onValid: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = "Profile name"
            setText(initial)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                val clean = input.text.toString().trim().take(32)
                when {
                    clean.isEmpty() -> Toast.makeText(this, "Name can't be empty", Toast.LENGTH_SHORT).show()
                    profiles.any { it.equals(clean, ignoreCase = true) && !it.equals(initial, ignoreCase = true) } ->
                        Toast.makeText(this, "A profile named $clean already exists", Toast.LENGTH_SHORT).show()
                    else -> onValid(clean)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showManageProfilesDialog(onChanged: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Manage Profiles")
            .setItems(profiles.toTypedArray()) { _, which -> showProfileActions(profiles[which], onChanged) }
            .setNegativeButton("Done", null)
            .show()
    }

    private fun showProfileActions(name: String, onChanged: () -> Unit) {
        val actions = if (profiles.size > 1) arrayOf("Rename", "Delete") else arrayOf("Rename")
        AlertDialog.Builder(this)
            .setTitle(name)
            .setItems(actions) { _, which ->
                when (actions[which]) {
                    "Rename" -> promptProfileName("Rename Profile", name) { clean ->
                        val idx = profiles.indexOf(name)
                        if (idx >= 0) profiles[idx] = clean
                        if (activeProfile == name) activeProfile = clean
                        saveProfiles()
                        onChanged()
                    }
                    "Delete" -> AlertDialog.Builder(this)
                        .setTitle("Delete $name?")
                        .setMessage("This removes the profile from this device.")
                        .setPositiveButton("Delete") { _, _ ->
                            profiles.remove(name)
                            if (activeProfile == name) activeProfile = profiles.first()
                            saveProfiles()
                            onChanged()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            .show()
    }

    // endregion

    // region home

    private class HeroViews(
        val art: ArtView,
        val content: LinearLayout,
        val title: TextView,
        val meta: TextView,
        val badges: LinearLayout,
        val dots: LinearLayout
    )

    private fun buildHome(body: LinearLayout) {
        val heroHeight = (screenH() * 0.68f).toInt().coerceIn(dp(460), dp(720))
        val hero = FrameLayout(this)
        val art = ArtView(this).setFade(bgColor(), 0.42f, topScrim = true)
        hero.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))

        val content = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), 0, dp(24), dp(18))
        }
        val title = text("", 46f, Color.WHITE, tfBlack).apply {
            gravity = Gravity.CENTER
            letterSpacing = -0.03f
            setLineSpacing(0f, 0.88f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(dpf(16f), 0f, dpf(4f), Color.argb(140, 0, 0, 0))
        }
        val meta = text("", 17f, Color.WHITE, tfBold).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
            setShadowLayer(dpf(8f), 0f, dpf(2f), Color.argb(120, 0, 0, 0))
        }
        val badges = hbox().apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        val viewDetails = text("View Details", 18f, Color.BLACK, tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(Color.WHITE, 999)
            setPadding(dp(40), 0, dp(40), 0)
        }
        clickable(viewDetails) { openDetailsView(catalog[heroIndex.mod(catalog.size)]) }
        val dots = hbox().apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        }
        content.addView(title)
        content.addView(meta)
        content.addView(badges)
        content.addView(viewDetails, lp(WRAP, dp(54)) { topMargin = dp(22) })
        content.addView(dots)
        hero.addView(content, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        val views = HeroViews(art, content, title, meta, badges, dots)
        bindHero(views, animate = false)

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (kotlin.math.abs(velocityX) < kotlin.math.abs(velocityY) || kotlin.math.abs(velocityX) < 600f) return false
                heroIndex = (heroIndex + if (velocityX < 0) 1 else -1).mod(catalog.size)
                bindHero(views, animate = true)
                scheduleHeroRotation(views)
                return true
            }
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                openDetailsView(catalog[heroIndex.mod(catalog.size)])
                return true
            }
        })
        hero.setOnTouchListener { _, ev -> detector.onTouchEvent(ev) }
        body.addView(hero, lp(MATCH, heroHeight))
        scheduleHeroRotation(views)

        if (latestVersion != null) body.addView(buildUpdateBanner())
        deepLinkNotice?.let { mediaId ->
            body.addView(text("Opened from link: $mediaId", 13f, accentColor(), tfMedium).apply {
                setPadding(dp(20), dp(12), dp(20), 0)
            })
        }

        val continueItems = catalog.filter { it.progress > 0 }
        if (continueItems.isNotEmpty()) {
            body.addView(sectionTitle("Continue Watching"))
            body.addView(continueRow(continueItems))
        }
        body.addView(sectionTitle("Trending Now", "See all") { switchTab(Tab.SEARCH) })
        body.addView(posterRow(catalog.sortedByDescending { it.rating }))
        body.addView(sectionTitle("Popular Series", "See all") {
            discoverType = "Series"; switchTab(Tab.SEARCH)
        })
        body.addView(posterRow(catalog.filter { it.isSeries }))
        body.addView(sectionTitle("Popular Movies", "See all") {
            discoverType = "Movies"; switchTab(Tab.SEARCH)
        })
        body.addView(posterRow(catalog.filter { !it.isSeries }))
    }

    private fun bindHero(v: HeroViews, animate: Boolean) {
        val item = catalog[heroIndex.mod(catalog.size)]
        val apply = {
            v.art.setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            v.title.text = item.title
            v.meta.text = listOf(item.type, item.genre, item.duration, item.year.toString()).joinToString("  •  ")
            v.badges.removeAllViews()
            buildBadges(item, v.badges)
            v.dots.removeAllViews()
            for (i in catalog.indices) {
                val active = i == heroIndex.mod(catalog.size)
                v.dots.addView(View(this).apply {
                    background = rounded(if (active) Color.WHITE else withAlpha(Color.WHITE, 200), 999)
                }, lp(dp(if (active) 30 else 9), dp(9)) { marginStart = dp(4); marginEnd = dp(4) })
            }
        }
        if (!animate) {
            apply()
            return
        }
        v.content.animate().alpha(0f).setDuration(140).withEndAction {
            apply()
            v.content.animate().alpha(1f).setDuration(220).start()
        }.start()
        v.art.animate().alpha(0.35f).setDuration(140).withEndAction {
            v.art.animate().alpha(1f).setDuration(260).start()
        }.start()
    }

    private fun buildBadges(item: ShowItem, row: LinearLayout) {
        val status = if (item.isSeries && item.nextEpCode != null) "RETURNING" else "RELEASED"
        val outlined = hbox().apply {
            background = rounded(Color.TRANSPARENT, 10, withAlpha(Color.WHITE, 170), 2)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        outlined.addView(text(item.certification, 15f, Color.WHITE, tfBold).apply { letterSpacing = 0.06f })
        outlined.addView(View(this).apply { setBackgroundColor(withAlpha(Color.WHITE, 140)) }, lp(dp(1), dp(16)) {
            marginStart = dp(10); marginEnd = dp(10)
        })
        outlined.addView(text(status, 15f, Color.WHITE, tfBold).apply { letterSpacing = 0.08f })
        row.addView(outlined)
        row.addView(dotSeparator())
        row.addView(text("IMDb", 12f, Color.BLACK, tfBlack).apply {
            background = rounded(Color.parseColor("#F5C518"), 4)
            setPadding(dp(5), dp(2), dp(5), dp(2))
        })
        row.addView(text(item.rating, 17f, Color.parseColor("#F5C518"), tfBold).apply { setPadding(dp(6), 0, 0, 0) })
        row.addView(dotSeparator())
        row.addView(text(item.language, 17f, Color.WHITE, tfBold))
    }

    private fun dotSeparator(): View = View(this).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(withAlpha(Color.WHITE, 170)) }
        layoutParams = lp(dp(5), dp(5)) { marginStart = dp(10); marginEnd = dp(10) }
    }

    private fun scheduleHeroRotation(v: HeroViews) {
        stopHeroRotation()
        val r = object : Runnable {
            override fun run() {
                heroIndex = (heroIndex + 1).mod(catalog.size)
                bindHero(v, animate = true)
                mainHandler.postDelayed(this, HERO_ROTATE_MS)
            }
        }
        heroRotateRunnable = r
        mainHandler.postDelayed(r, HERO_ROTATE_MS)
    }

    private fun stopHeroRotation() {
        heroRotateRunnable?.let { mainHandler.removeCallbacks(it) }
        heroRotateRunnable = null
    }

    private fun buildUpdateBanner(): View {
        val bar = hbox().apply {
            background = rounded(surfaceColor(), 20)
            setPadding(dp(16), dp(14), dp(12), dp(14))
            layoutParams = lp(MATCH, WRAP) { setMargins(dp(18), dp(18), dp(18), 0) }
        }
        bar.addView(iconTile(R.drawable.ic_download, 40))
        val col = vbox().apply { setPadding(dp(14), 0, dp(10), 0) }
        col.addView(text("Update available", 16f, textColor(), tfBold))
        col.addView(text("CosmiStream v$latestVersion is ready to install", 13.5f, mutedColor(), tfRegular).apply {
            setPadding(0, dp(3), 0, 0)
        })
        bar.addView(col, lp(0, WRAP) { weight = 1f })
        bar.addView(pill("Get APK", primary = true) { openUrl(latestApkUrl ?: latestReleaseUrl) })
        return bar
    }

    /** Nuvio Continue Watching: landscape art cards with overlaid text and a "Next Up" chip. */
    private fun continueRow(items: List<ShowItem>): View {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(20), 0, dp(8), 0)
        }
        val row = hbox()
        val w = minOf((screenW() * 0.66f).toInt(), dp(360))
        val h = (w * 0.56f).toInt()
        for (item in items) {
            val card = FrameLayout(this).apply {
                foreground = focusRingForeground(18)
                contentDescription = item.title
            }
            card.addView(ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
                .setCornerRadius(dpf(18f)), FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, Color.argb(70, 0, 0, 0), Color.argb(215, 0, 0, 0))).apply {
                    cornerRadius = dpf(18f)
                }
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            if (item.nextEpCode != null) {
                card.addView(text("Next Up", 13f, Color.WHITE, tfBold).apply {
                    background = rounded(Color.argb(225, 0, 0, 0), 8)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(10), dp(10), 0) })
            }
            val info = vbox().apply { setPadding(dp(14), 0, dp(14), dp(16)) }
            item.shortEp(item.epCode)?.let { info.addView(text(it, 13.5f, Color.WHITE, tfBold)) }
            info.addView(text(item.title, 18f, Color.WHITE, tfBold).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(5), 0, dp(4))
            })
            info.addView(text(item.nextEpTitle ?: "${item.progress}% watched · ${item.duration}", 13.5f, withAlpha(Color.WHITE, 190), tfMedium).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            card.addView(info, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = item.progress
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 90))
            }, FrameLayout.LayoutParams(MATCH, dp(4), Gravity.BOTTOM).apply { setMargins(dp(14), 0, dp(14), dp(6)) })
            clickable(card) { openPlayerOverlay(item) }
            card.setOnLongClickListener { openDetailsView(item); true }
            row.addView(card, lp(w, h) { marginEnd = dp(14) })
        }
        hsv.addView(row)
        return hsv
    }

    private fun posterRow(items: List<ShowItem>): View {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(20), 0, dp(8), 0)
        }
        val row = hbox()
        val w = dp(128)
        for (item in items) {
            row.addView(posterCard(item, w), lp(w, (w * 1.5f).toInt()) { marginEnd = dp(12) })
        }
        hsv.addView(row)
        return hsv
    }

    /** 2:3 poster with the title rendered as a logo-style wordmark. */
    private fun posterCard(item: ShowItem, widthPx: Int): View {
        val card = FrameLayout(this).apply {
            foreground = focusRingForeground(16)
            contentDescription = item.title
        }
        card.addView(ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            .setFade(Color.argb(200, 0, 0, 0), 0.55f)
            .setCornerRadius(dpf(16f)), FrameLayout.LayoutParams(MATCH, MATCH))
        val scale = widthPx / dpf(128f)
        card.addView(text(item.title.uppercase(), 17f * scale, Color.WHITE, tfBlack).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.02f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(dpf(6f), 0f, dpf(2f), Color.argb(160, 0, 0, 0))
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(8), 0, dp(8), (dp(18) * scale).toInt()) })
        if (item.id in libraryIds) {
            card.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accentColor()) }
                addView(icon(R.drawable.ic_check, 14, onAccentColor()), FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        }
        if (item.progress in 1..99) {
            card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = item.progress
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 70))
            }, FrameLayout.LayoutParams(MATCH, dp(4), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(6)) })
        }
        clickable(card) { openDetailsView(item) }
        return card
    }

    private fun posterGrid(items: List<ShowItem>): View {
        val sidePad = dp(20)
        val gap = dp(12)
        val widthDp = screenW() / resources.displayMetrics.density
        val cols = maxOf(3, (widthDp / 150f).toInt())
        val cellW = (screenW() - sidePad * 2 - gap * (cols - 1)) / cols
        val cellH = (cellW * 1.5f).toInt()
        val grid = vbox().apply { setPadding(sidePad, dp(4), sidePad, 0) }
        for (chunk in items.chunked(cols)) {
            val row = hbox().apply { gravity = Gravity.TOP }
            for ((i, item) in chunk.withIndex()) {
                row.addView(posterCard(item, cellW), lp(cellW, cellH) { if (i > 0) marginStart = gap })
            }
            grid.addView(row, lp(MATCH, WRAP) { bottomMargin = gap })
        }
        return grid
    }

    // endregion

    // region search / library

    private fun dropdownChip(label: String, options: List<String>, onPick: (String) -> Unit): View {
        val chip = hbox().apply {
            background = interactiveBg(surfaceColor(), 999)
            setPadding(dp(18), dp(11), dp(12), dp(11))
        }
        chip.addView(text(label, 16f, textColor(), tfBold))
        chip.addView(icon(R.drawable.ic_dropdown, 22, textColor()).apply { setPadding(dp(4), 0, 0, 0) }, lp(dp(26), dp(22)))
        clickable(chip) {
            val menu = PopupMenu(this, chip)
            options.forEachIndexed { i, o -> menu.menu.add(0, i, i, o) }
            menu.setOnMenuItemClickListener { mi -> onPick(options[mi.itemId]); true }
            menu.show()
        }
        return chip
    }

    private fun chipRow(vararg chips: View): View {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(20), dp(4), dp(20), dp(18))
        }
        val row = hbox()
        chips.forEachIndexed { i, c -> row.addView(c, lp(WRAP, WRAP) { if (i > 0) marginStart = dp(10) }) }
        hsv.addView(row)
        return hsv
    }

    private fun filteredDiscover(): List<ShowItem> {
        var items = catalog.filter {
            when (discoverType) {
                "Movies" -> !it.isSeries
                "Series" -> it.isSeries
                else -> true
            }
        }
        if (discoverGenre != "All genres") items = items.filter { it.genre == discoverGenre }
        val q = searchQuery.trim()
        if (q.isNotEmpty()) items = items.filter { it.title.contains(q, ignoreCase = true) || it.genre.contains(q, ignoreCase = true) }
        return when (discoverSort) {
            "Top Rated" -> items.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            "Newest" -> items.sortedByDescending { it.year }
            "A-Z" -> items.sortedBy { it.title }
            else -> items
        }
    }

    private fun buildSearch(body: LinearLayout) {
        pageHeader(body, "Search", showBack = false)

        val field = hbox().apply {
            background = rounded(surfaceColor(), 999)
            setPadding(dp(18), 0, dp(8), 0)
        }
        field.addView(icon(R.drawable.ic_search, 24, mutedColor()))
        val input = EditText(this).apply {
            hint = "Search movies & series"
            setText(searchQuery)
            setSelection(searchQuery.length)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 17f
            typeface = tfMedium
            background = null
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(12), 0, dp(8), 0)
        }
        field.addView(input, lp(0, MATCH) { weight = 1f })
        val clear = icon(R.drawable.ic_close, 22, mutedColor()).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
            contentDescription = "Clear search"
        }
        field.addView(clear, lp(dp(40), dp(40)))
        body.addView(field, lp(MATCH, dp(56)) { setMargins(dp(20), 0, dp(20), dp(16)) })

        val genres = listOf("All genres") + catalog.map { it.genre }.distinct().sorted()
        body.addView(chipRow(
            dropdownChip(discoverType, listOf("All types", "Movies", "Series")) { discoverType = it; renderShell() },
            dropdownChip(discoverSort, listOf("Popular", "Top Rated", "Newest", "A-Z")) { discoverSort = it; renderShell() },
            dropdownChip(discoverGenre, genres) { discoverGenre = it; renderShell() }
        ))

        val results = vbox()
        fun refresh() {
            results.removeAllViews()
            val items = filteredDiscover()
            if (items.isEmpty()) {
                results.addView(emptyState(R.drawable.ic_search, "No results", "Try a different title or clear the filters."))
            } else {
                results.addView(posterGrid(items))
            }
        }
        refresh()
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString().orEmpty()
                clear.visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                refresh()
            }
        })
        clickable(clear) { input.setText("") }
        body.addView(results)
    }

    private fun buildLibrary(body: LinearLayout) {
        pageHeader(body, "Library", showBack = false)
        body.addView(chipRow(
            dropdownChip(libraryFilter, listOf("All Types", "Movies", "Series")) { libraryFilter = it; renderShell() },
            dropdownChip(librarySort, listOf("Last Watched", "A-Z", "Z-A", "Rating")) { librarySort = it; renderShell() }
        ))
        var items = catalog.filter {
            it.id in libraryIds && when (libraryFilter) {
                "Movies" -> !it.isSeries
                "Series" -> it.isSeries
                else -> true
            }
        }
        items = when (librarySort) {
            "A-Z" -> items.sortedBy { it.title }
            "Z-A" -> items.sortedByDescending { it.title }
            "Rating" -> items.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            else -> items.sortedByDescending { it.progress }
        }
        if (items.isEmpty()) {
            body.addView(emptyState(R.drawable.ic_library, "Nothing here yet",
                "Titles you add from a details page show up in $activeProfile's library."))
        } else {
            body.addView(posterGrid(items))
        }
    }

    private fun emptyState(iconRes: Int, title: String, subtitle: String): View {
        val col = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(40), dp(56), dp(40), dp(24))
        }
        col.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(surfaceColor()) }
            addView(icon(iconRes, 34, mutedColor()), FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        }, lp(dp(84), dp(84)))
        col.addView(text(title, 20f, textColor(), tfBold).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(6)) })
        col.addView(text(subtitle, 15f, mutedColor(), tfRegular).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f) })
        return col
    }

    // endregion

    // region details

    private fun episodesFor(item: ShowItem): List<EpisodeRow> {
        val current = Regex("""E(\d+)""").find(item.epCode ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val titles = listOf("Pilot: Beyond the Horizon", "Echoes of the Gate", item.nextEpTitle ?: "The Fracture", "Orbital Silence", "First Light")
        val overviews = listOf(
            "An unexpected signal pulls the crew into uncharted territory.",
            item.synopsis,
            "New alliances form as the countdown accelerates toward the core.",
            "Trapped between two worlds, every choice carries an irreversible cost.",
            "The season finale converges on the truth hidden since the beginning."
        )
        val dates = listOf("Oct 04", "Oct 11", "Oct 18", "Oct 25", "Nov 01")
        return titles.indices.map { i ->
            EpisodeRow(i + 1, titles[i], item.duration, dates[i], overviews[i], watched = i + 1 < current)
        }
    }

    /** Full-screen Nuvio-style details: full-bleed backdrop, centered title block, episodes and streams. */
    private fun openDetailsView(item: ShowItem) {
        resetTransientState()
        rerender = { openDetailsView(item) }
        applySystemBarAppearance(lightContent = true)

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val col = vbox()

        val backdropH = (screenH() * 0.6f).toInt().coerceIn(dp(400), dp(640))
        val backdrop = FrameLayout(this)
        backdrop.addView(ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            .setFade(bgColor(), 0.4f, topScrim = true), FrameLayout.LayoutParams(MATCH, MATCH))
        val titleBlock = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), 0, dp(24), dp(8))
        }
        titleBlock.addView(text(item.title, 44f, Color.WHITE, tfBlack).apply {
            gravity = Gravity.CENTER
            letterSpacing = -0.03f
            setLineSpacing(0f, 0.88f)
            setShadowLayer(dpf(16f), 0f, dpf(4f), Color.argb(140, 0, 0, 0))
        })
        titleBlock.addView(text(listOf(item.type, item.genre, item.duration, item.year.toString()).joinToString("  •  "),
            16f, Color.WHITE, tfBold).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
        val badges = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }
        buildBadges(item, badges)
        titleBlock.addView(badges)
        backdrop.addView(titleBlock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        col.addView(backdrop, lp(MATCH, backdropH))

        val content = vbox().apply { setPadding(dp(20), dp(18), dp(20), 0) }

        val playLabel = item.shortEp(item.epCode)?.let { "Play $it" } ?: if (item.progress > 0) "Resume" else "Play"
        val play = hbox().apply {
            gravity = Gravity.CENTER
            background = interactiveBg(Color.WHITE, 999)
        }
        play.addView(icon(R.drawable.ic_play, 26, Color.BLACK))
        play.addView(text(playLabel, 18f, Color.BLACK, tfBold).apply { setPadding(dp(8), 0, 0, 0) })
        clickable(play) { openPlayerOverlay(item) }
        content.addView(play, lp(MATCH, dp(54)))

        val inLib = item.id in libraryIds
        val actions = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(4)) }
        actions.addView(roundAction(if (inLib) R.drawable.ic_check else R.drawable.ic_add, if (inLib) "In Library" else "Library", inLib) {
            toggleLibrary(item)
            openDetailsView(item)
        }, lp(0, WRAP) { weight = 1f })
        val curProv = activeMetadataProviderFor(item)
        actions.addView(roundAction(R.drawable.ic_movie, curProv.name, false) { showMetadataPicker(item) }, lp(0, WRAP) { weight = 1f })
        actions.addView(roundAction(R.drawable.ic_open_in_new, "Share", false) {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "${item.title} (${item.year}) · cosmistream://media/${item.id}")
            }
            runCatching { startActivity(Intent.createChooser(share, "Share ${item.title}")) }
        }, lp(0, WRAP) { weight = 1f })
        content.addView(actions)

        content.addView(text(item.synopsis, 16f, blend(mutedColor(), textColor(), 0.35f), tfRegular).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(14), 0, 0)
        })
        val curLang = prefs.getString("meta_language", "en-US") ?: "en-US"
        val ratingsLine = buildString {
            append("Metadata: ${curProv.displayName} · $curLang")
            if (prefs.getBoolean("meta_mdblist", true)) append("  ·  RT 91%  ·  MC 84")
        }
        content.addView(text(ratingsLine, 13.5f, mutedColor(), tfMedium).apply { setPadding(0, dp(10), 0, 0) })
        col.addView(content)

        if (item.isSeries) {
            col.addView(sectionTitle("Episodes"))
            col.addView(chipRow(dropdownChip("Season 1", listOf("Season 1")) {}))
            val eps = vbox().apply { setPadding(dp(20), 0, dp(20), 0) }
            for (ep in episodesFor(item)) eps.addView(episodeCard(item, ep))
            col.addView(eps)
        }

        col.addView(sectionTitle("Streams"))
        val streams = listOf(
            Triple("Open Cinema" to "4K DV", "${item.title}.2160p.DV.HDR10+.HEVC", "4.8 GB · Direct HTTPS · IntroDB Skip"),
            Triple("Torrentio" to "4K HDR", "${item.title}.2160p.WEB-DL.x265", "6.2 GB · 284 seeders · Multi-Sub"),
            Triple("Jellyfin" to "Direct", "${item.title} (Local Server)", "5.4 GB · Zero Transcoding")
        )
        val streamCol = vbox().apply { setPadding(dp(20), 0, dp(20), 0) }
        for ((src, title, sub) in streams) streamCol.addView(streamCard(src.first, src.second, title, sub) { openPlayerOverlay(item) })
        col.addView(streamCol)
        col.addView(spacer(40 + (bottomInset / resources.displayMetrics.density).toInt()))

        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        val back = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(120, 0, 0, 0), 999)
            addView(icon(R.drawable.ic_back, 24, Color.WHITE), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = "Back"
        }
        clickable(back) { renderShell() }
        root.addView(back, FrameLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(dp(16), topInset + dp(10), 0, 0) })
        backAction = { renderShell() }

        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun showMetadataPicker(item: ShowItem) {
        val allProvs = MetadataProvider.entries
        val labels = (listOf("Auto (Settings Default)") + allProvs.map { it.displayName }).toTypedArray()
        val override = prefs.getString("meta_override_${item.id}", null)
        val checked = if (override == null) 0 else allProvs.indexOfFirst { it.name == override } + 1
        AlertDialog.Builder(this)
            .setTitle("Metadata · ${item.title}")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val ed = prefs.edit()
                if (which == 0) ed.remove("meta_override_${item.id}")
                else ed.putString("meta_override_${item.id}", allProvs[which - 1].name)
                ed.apply()
                dialog.dismiss()
                openDetailsView(item)
            }
            .show()
    }

    private fun roundAction(iconRes: Int, label: String, active: Boolean, onClick: () -> Unit): View {
        val col = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val circle = FrameLayout(this).apply {
            background = interactiveBg(if (active) withAlpha(accentColor(), 60) else surfaceColor(), 999)
            addView(icon(iconRes, 24, if (active) accentColor() else textColor()), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }
        col.addView(circle, lp(dp(52), dp(52)))
        col.addView(text(label, 13f, mutedColor(), tfMedium).apply {
            setPadding(0, dp(8), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        clickable(circle, onClick)
        return col
    }

    private fun episodeCard(item: ShowItem, ep: EpisodeRow): View {
        val card = hbox().apply {
            gravity = Gravity.TOP
            background = interactiveBg(Color.TRANSPARENT, 16)
            setPadding(0, dp(8), 0, dp(8))
        }
        val thumbW = dp(132)
        val thumb = FrameLayout(this)
        thumb.addView(ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed + ep.number * 7919)
            .setCornerRadius(dpf(12f)), FrameLayout.LayoutParams(MATCH, MATCH))
        thumb.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(140, 0, 0, 0)) }
            addView(icon(R.drawable.ic_play, 20, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        card.addView(thumb, lp(thumbW, (thumbW * 0.56f).toInt()))
        val info = vbox().apply { setPadding(dp(14), dp(2), 0, 0) }
        info.addView(text("${ep.number}. ${ep.title}", 15.5f, textColor(), tfBold).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        val metaRow = hbox().apply { setPadding(0, dp(5), 0, dp(5)) }
        metaRow.addView(text("${ep.airDate} · ${ep.duration}", 13f, mutedColor(), tfMedium))
        if (ep.watched) {
            metaRow.addView(text("Watched", 11.5f, onAccentColor(), tfBold).apply {
                background = rounded(accentColor(), 6)
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }, lp(WRAP, WRAP) { marginStart = dp(8) })
        }
        info.addView(metaRow)
        info.addView(text(ep.overview, 13f, mutedColor(), tfRegular).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        card.addView(info, lp(0, WRAP) { weight = 1f })
        clickable(card) { openPlayerOverlay(item) }
        return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(4) } }
    }

    private fun streamCard(provider: String, quality: String, title: String, sub: String, onClick: () -> Unit): View {
        val card = hbox().apply {
            background = interactiveBg(surfaceColor(), 18)
            setPadding(dp(16), dp(14), dp(14), dp(14))
        }
        val left = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        left.addView(text(provider, 13f, textColor(), tfBold).apply { gravity = Gravity.CENTER })
        left.addView(text(quality, 12f, accentColor(), tfBold).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
        card.addView(left, lp(dp(84), WRAP))
        card.addView(View(this).apply { setBackgroundColor(dividerColor()) }, lp(dp(1), dp(40)) { marginStart = dp(10); marginEnd = dp(14) })
        val right = vbox()
        right.addView(text(title, 14.5f, textColor(), tfMedium).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        right.addView(text(sub, 12.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(4), 0, 0) })
        card.addView(right, lp(0, WRAP) { weight = 1f })
        card.addView(icon(R.drawable.ic_play, 22, accentColor()), lp(dp(22), dp(22)) { marginStart = dp(8) })
        clickable(card, onClick)
        return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(10) } }
    }

    // endregion

    // region settings

    private fun iconTile(res: Int, sizeDp: Int = 44): View = FrameLayout(this).apply {
        background = rounded(withAlpha(accentColor(), 40), (sizeDp * 0.32f).toInt())
        addView(icon(res, (sizeDp * 0.55f).toInt(), accentColor()),
            FrameLayout.LayoutParams(dp((sizeDp * 0.55f).toInt()), dp((sizeDp * 0.55f).toInt()), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    private fun groupLabel(label: String): View = text(label.uppercase(), 14f, mutedColor(), tfBold).apply {
        letterSpacing = 0.08f
        setPadding(dp(36), dp(20), dp(20), dp(12))
    }

    /** Rounded Nuvio-style settings group with inset dividers between rows. */
    private fun group(rows: List<View>, hasIcons: Boolean): View {
        val card = vbox().apply {
            background = rounded(surfaceColor(), 28)
            clipToOutline = true
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) card.addView(View(this).apply { setBackgroundColor(dividerColor()) },
                lp(MATCH, dp(1)) { marginStart = dp(if (hasIcons) 84 else 20) })
            card.addView(r)
        }
        return card.apply { layoutParams = lp(MATCH, WRAP) { setMargins(dp(18), 0, dp(18), dp(14)) } }
    }

    private fun row(
        title: String,
        subtitle: String? = null,
        iconRes: Int? = null,
        trailing: View? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val r = hbox().apply {
            setPadding(dp(20), dp(16), dp(18), dp(16))
            minimumHeight = dp(72)
            if (onClick != null) background = interactiveBg(Color.TRANSPARENT, 0)
        }
        if (iconRes != null) r.addView(iconTile(iconRes), lp(dp(44), dp(44)) { marginEnd = dp(20) })
        val col = vbox()
        col.addView(text(title, 18f, textColor(), tfRegular))
        if (subtitle != null) col.addView(text(subtitle, 15f, mutedColor(), tfRegular).apply {
            setPadding(0, dp(5), 0, 0)
            setLineSpacing(0f, 1.12f)
        })
        r.addView(col, lp(0, WRAP) { weight = 1f })
        if (trailing != null) r.addView(trailing, lp(WRAP, WRAP) { marginStart = dp(12) })
        if (onClick != null) clickable(r, onClick)
        return r
    }

    private fun chevron(): View = icon(R.drawable.ic_chevron_right, 24, mutedColor())

    private fun valueText(v: String): View = text(v, 16f, accentColor(), tfMedium).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = dp(150)
    }

    private fun toggle(checked: Boolean, onChange: (Boolean) -> Unit): SwitchCompat = SwitchCompat(this).apply {
        isChecked = checked
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, blend(mutedColor(), textColor(), 0.2f)))
        trackTintList = ColorStateList(states, intArrayOf(accentColor(), blend(surfaceColor(), textColor(), 0.12f)))
        setOnCheckedChangeListener { _, v -> onChange(v) }
        isFocusable = false
        isClickable = false
    }

    private fun toggleRow(title: String, subtitle: String, key: String, default: Boolean, onChanged: (Boolean) -> Unit = {}): View {
        val sw = toggle(prefs.getBoolean(key, default)) {}
        return row(title, subtitle, trailing = sw) {
            val v = !sw.isChecked
            sw.isChecked = v
            prefs.edit().putBoolean(key, v).apply()
            onChanged(v)
        }
    }

    private fun choose(title: String, options: List<String>, current: String, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), options.indexOf(current).coerceAtLeast(0)) { d, which ->
                d.dismiss()
                onPick(which)
            }
            .show()
    }

    private fun openSettings(page: String) {
        settingsPage = page
        renderShell()
    }

    private fun buildSettings(body: LinearLayout) {
        when (settingsPage) {
            null -> buildSettingsRoot(body)
            else -> {
                pageHeader(body, settingsPage!!, showBack = true) { settingsPage = null; renderShell() }
                when (settingsPage) {
                    "Account" -> buildAccountPage(body)
                    "Appearance" -> buildAppearancePage(body)
                    "Content & Discovery" -> buildContentPage(body)
                    "Metadata" -> buildMetadataPage(body)
                    "Playback" -> buildPlaybackPage(body)
                    "Tracking" -> buildTrackingPage(body)
                    "Updates" -> buildUpdatesPage(body)
                    "Advanced" -> buildAdvancedPage(body)
                }
            }
        }
    }

    private fun buildSettingsRoot(body: LinearLayout) {
        pageHeader(body, "Settings", showBack = false)
        body.addView(group(listOf(
            row("Account", "$activeProfile · stored on this device", R.drawable.ic_person) { openSettings("Account") },
            row("Switch Profile", "Change to a different profile.", R.drawable.ic_group) { renderProfileGate(fromShell = true) }
        ), hasIcons = true))
        body.addView(group(listOf(
            row("Appearance", "Themes and custom colors · ${activeTheme.name}", R.drawable.ic_palette) { openSettings("Appearance") }
        ), hasIcons = true))
        body.addView(group(listOf(
            row("Content & Discovery", "Manage add-ons, web sources and live TV.", R.drawable.ic_explore) { openSettings("Content & Discovery") },
            row("Metadata", "Providers, language and artwork", R.drawable.ic_movie) { openSettings("Metadata") },
            row("Playback", "Intro skip and auto-play", R.drawable.ic_play) { openSettings("Playback") }
        ), hasIcons = true))
        body.addView(group(listOf(
            row("Tracking", "Connect tracking providers and ratings sources.", R.drawable.ic_sync) { openSettings("Tracking") }
        ), hasIcons = true))
        body.addView(group(listOf(
            row("Updates", if (latestVersion != null) "v$latestVersion available" else "v$CURRENT_VERSION · auto-update", R.drawable.ic_download) { openSettings("Updates") },
            row("Advanced", "Startup and local data", R.drawable.ic_build) { openSettings("Advanced") }
        ), hasIcons = true))
        body.addView(text("CosmiStream v$CURRENT_VERSION · GPLv3+", 13f, mutedColor(), tfMedium).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }, lp(MATCH, WRAP))
    }

    private fun buildAccountPage(body: LinearLayout) {
        val header = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(10))
        }
        header.addView(avatar(activeProfile, 96, ring = true))
        header.addView(text(activeProfile, 24f, textColor(), tfBold).apply { setPadding(0, dp(14), 0, dp(4)) })
        header.addView(text("${libraryIds.size} titles in library", 14f, mutedColor(), tfMedium))
        body.addView(header, lp(MATCH, WRAP))

        body.addView(groupLabel("Profile"))
        body.addView(group(listOf(
            row("Rename profile", null, trailing = chevron()) {
                promptProfileName("Rename Profile", activeProfile) { clean ->
                    val idx = profiles.indexOf(activeProfile)
                    if (idx >= 0) profiles[idx] = clean
                    activeProfile = clean
                    saveProfiles()
                    renderShell()
                }
            },
            row("Add profile", null, trailing = chevron()) {
                promptProfileName("Add Profile", "") { clean ->
                    profiles.add(clean)
                    activeProfile = clean
                    saveProfiles()
                    renderShell()
                }
            },
            row("Manage profiles", "${profiles.size} on this device", trailing = chevron()) {
                showManageProfilesDialog { renderShell() }
            }
        ), hasIcons = false))
        body.addView(groupLabel("Sync"))
        body.addView(group(listOf(
            row("Cloud sync", "Profiles, library and settings stay on this device. Nothing is uploaded.")
        ), hasIcons = false))
    }

    private fun buildAppearancePage(body: LinearLayout) {
        body.addView(groupLabel("Themes"))
        val sidePad = dp(18)
        val gap = dp(12)
        val cols = if (screenW() / resources.displayMetrics.density > 600) 4 else 2
        val cellW = (screenW() - sidePad * 2 - gap * (cols - 1)) / cols
        val grid = vbox().apply { setPadding(sidePad, 0, sidePad, dp(6)) }
        for (chunk in allThemes().chunked(cols)) {
            val r = hbox().apply { gravity = Gravity.TOP }
            for ((i, theme) in chunk.withIndex()) {
                r.addView(themeCard(theme), lp(cellW, WRAP) { if (i > 0) marginStart = gap })
            }
            grid.addView(r, lp(MATCH, WRAP) { bottomMargin = gap })
        }
        body.addView(grid)
        body.addView(groupLabel("Custom"))
        body.addView(group(listOf(
            row("Create custom theme", "Pick background, surface and accent colors", R.drawable.ic_add) { showCreateThemeDialog() }
        ) + if (customThemes.isNotEmpty()) listOf(
            row("Delete custom theme", "${customThemes.size} custom theme(s)", R.drawable.ic_close) {
                choose("Delete theme", customThemes.map { it.name }, "") { idx ->
                    val removed = customThemes.removeAt(idx)
                    saveCustomThemes()
                    if (activeTheme.id == removed.id) {
                        activeTheme = AppTheme.BUILT_IN.first()
                        prefs.edit().putString("theme_id", activeTheme.id).apply()
                    }
                    renderShell()
                }
            }
        ) else emptyList(), hasIcons = true))
    }

    private fun themeCard(theme: AppTheme): View {
        val selected = theme.id == activeTheme.id
        val bg = Color.parseColor(theme.backgroundHex)
        val surf = Color.parseColor(theme.surfaceHex)
        val acc = Color.parseColor(theme.accentHex)
        val txt = Color.parseColor(theme.textHex)
        val card = vbox().apply {
            background = interactiveBg(surfaceColor(), 22, if (selected) accentColor() else null)
            setPadding(dp(10), dp(10), dp(10), dp(12))
        }
        val preview = FrameLayout(this).apply { background = rounded(bg, 14) }
        val mock = vbox().apply { setPadding(dp(10), dp(10), dp(10), dp(10)) }
        mock.addView(View(this).apply { background = rounded(blend(bg, acc, 0.35f), 6) }, lp(MATCH, dp(30)))
        val mockRow = hbox().apply { setPadding(0, dp(8), 0, 0) }
        repeat(3) { i ->
            mockRow.addView(View(this).apply { background = rounded(surf, 4) }, lp(0, dp(22)) { weight = 1f; if (i > 0) marginStart = dp(5) })
        }
        mock.addView(mockRow)
        val navMock = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
        navMock.addView(View(this).apply { background = rounded(acc, 999) }, lp(dp(22), dp(8)))
        navMock.addView(View(this).apply { background = rounded(blend(surf, txt, 0.25f), 999) }, lp(dp(8), dp(8)) { marginStart = dp(5) })
        navMock.addView(View(this).apply { background = rounded(blend(surf, txt, 0.25f), 999) }, lp(dp(8), dp(8)) { marginStart = dp(5) })
        mock.addView(navMock, lp(MATCH, WRAP))
        preview.addView(mock)
        card.addView(preview, lp(MATCH, WRAP))
        val label = hbox().apply { setPadding(dp(4), dp(10), dp(2), 0) }
        label.addView(text(theme.name, 15f, textColor(), tfBold).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(0, WRAP) { weight = 1f })
        if (selected) label.addView(icon(R.drawable.ic_check, 20, accentColor()))
        card.addView(label)
        card.addView(text(if (theme.builtIn) "Preset" else "Custom", 12.5f, mutedColor(), tfMedium).apply { setPadding(dp(4), dp(2), 0, 0) })
        clickable(card) {
            activeTheme = theme
            prefs.edit().putString("theme_id", theme.id).apply()
            renderShell()
        }
        return card
    }

    private fun buildContentPage(body: LinearLayout) {
        body.addView(groupLabel("Add-ons"))
        val inputRow = hbox().apply { setPadding(dp(18), 0, dp(18), dp(14)) }
        val urlField = EditText(this).apply {
            hint = "Paste add-on manifest URL…"
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 15.5f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(Color.TRANSPARENT, 18, blend(surfaceColor(), textColor(), 0.14f), 1)
            setPadding(dp(18), 0, dp(14), 0)
        }
        inputRow.addView(urlField, lp(0, dp(54)) { weight = 1f })
        inputRow.addView(pill("Add", primary = true) {
            val url = urlField.text.toString().trim()
            if (!url.startsWith("https://") || !url.endsWith("manifest.json")) {
                Toast.makeText(this, "Enter an https:// URL ending in manifest.json", Toast.LENGTH_LONG).show()
            } else {
                customAddonUrls.add(url)
                prefs.edit().putStringSet("custom_addon_urls", customAddonUrls.toSet()).apply()
                renderShell()
            }
        }, lp(WRAP, dp(54)) { marginStart = dp(10) })
        body.addView(inputRow)
        val addonCol = vbox().apply { setPadding(dp(18), 0, dp(18), 0) }
        for (addon in builtInAddons) addonCol.addView(addonCard(addon))
        for (url in customAddonUrls.sorted()) {
            val host = runCatching { Uri.parse(url).host }.getOrNull() ?: url
            addonCol.addView(addonCard(AddonRow("custom:$url", host, url, "custom", listOf("Custom"), false), customUrl = url))
        }
        body.addView(addonCol)

        body.addView(groupLabel("Web sources"))
        val sourceRows = allWebSources().map { src ->
            row(src.name, "${src.category} · ${src.description}", R.drawable.ic_globe, trailing = icon(R.drawable.ic_open_in_new, 20, mutedColor())) {
                openUrl(src.url)
            }
        } + row("Add web source", "Any https:// site you trust", R.drawable.ic_add) { showAddWebSourceDialog() }
        body.addView(group(sourceRows, hasIcons = true))

        body.addView(groupLabel("Live TV"))
        body.addView(group(iptvChannels.map { (name, grp, now) ->
            row(name, "$grp · Now: $now", R.drawable.ic_tv, trailing = text("LIVE", 11.5f, Color.WHITE, tfBold).apply {
                background = rounded(Color.parseColor("#E53935"), 6)
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }) { openPlayerOverlay(catalog.first()) }
        }, hasIcons = true))
    }

    private fun addonCard(addon: AddonRow, customUrl: String? = null): View {
        val installed = customUrl != null || addon.id in installedAddons
        val card = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(surfaceColor(), 24)
            setPadding(dp(14), dp(16), dp(14), dp(16))
        }
        card.addView(FrameLayout(this).apply {
            background = rounded(blend(surfaceColor(), bgColor(), 0.5f), 16)
            addView(icon(R.drawable.ic_extension, 28, mutedColor()), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        }, lp(dp(56), dp(56)))
        val info = vbox().apply { setPadding(dp(14), 0, dp(10), 0) }
        info.addView(text(addon.name, 17f, textColor(), tfBold).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val tags = hbox().apply { setPadding(0, dp(6), 0, dp(6)) }
        addon.tags.forEachIndexed { i, t ->
            tags.addView(text(t, 12f, textColor(), tfBold).apply {
                background = rounded(blend(surfaceColor(), textColor(), 0.12f), 999)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }, lp(WRAP, WRAP) { if (i > 0) marginStart = dp(6) })
        }
        info.addView(tags)
        info.addView(text(addon.description, 13.5f, mutedColor(), tfRegular).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        info.addView(text(addon.types, 13f, accentColor(), tfBold).apply { setPadding(0, dp(5), 0, 0) })
        card.addView(info, lp(0, WRAP) { weight = 1f })
        val actionLabel = when {
            addon.protected -> "Installed"
            installed -> "Uninstall"
            else -> "Install"
        }
        val action = text(actionLabel, 14.5f, if (!installed) onAccentColor() else textColor(), tfBold).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = when {
                addon.protected -> rounded(blend(surfaceColor(), bgColor(), 0.4f), 999)
                installed -> interactiveBg(blend(surfaceColor(), textColor(), 0.12f), 999)
                else -> interactiveBg(accentColor(), 999)
            }
        }
        if (!addon.protected) clickable(action) {
            if (customUrl != null) {
                customAddonUrls.remove(customUrl)
                prefs.edit().putStringSet("custom_addon_urls", customAddonUrls.toSet()).apply()
            } else {
                if (installed) installedAddons.remove(addon.id) else installedAddons.add(addon.id)
                prefs.edit().putStringSet("installed_addons", installedAddons.toSet()).apply()
            }
            renderShell()
        }
        card.addView(action)
        return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(12) } }
    }

    private fun showAddWebSourceDialog() {
        val layout = vbox().apply { setPadding(dp(22), dp(8), dp(22), 0) }
        val nameIn = EditText(this).apply { hint = "Source name"; setSingleLine() }
        val urlIn = EditText(this).apply { hint = "https://..."; setText("https://"); setSingleLine() }
        val catIn = EditText(this).apply { hint = "Category"; setText("Web Media"); setSingleLine() }
        layout.addView(nameIn); layout.addView(urlIn); layout.addView(catIn)
        AlertDialog.Builder(this)
            .setTitle("Add web source")
            .setView(layout)
            .setPositiveButton("Add") { _, _ ->
                runCatching {
                    val ws = WebSource(
                        id = "custom-${System.currentTimeMillis()}",
                        name = nameIn.text.toString().trim(),
                        url = urlIn.text.toString().trim(),
                        category = catIn.text.toString().trim().ifEmpty { "Web Media" },
                        description = "User-added HTTPS web source",
                        builtIn = false
                    )
                    customWebSources.add(ws)
                    saveCustomWebSources()
                    renderShell()
                }.onFailure { err ->
                    Toast.makeText(this, err.message ?: "Invalid https:// URL", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun buildMetadataPage(body: LinearLayout) {
        body.addView(groupLabel("Providers"))
        val provs = MetadataProvider.entries
        val movieProv = prefs.getString("meta_movie_provider", MetadataProvider.TMDB.name) ?: MetadataProvider.TMDB.name
        val seriesProv = prefs.getString("meta_series_provider", MetadataProvider.TMDB.name) ?: MetadataProvider.TMDB.name
        fun label(name: String) = provs.firstOrNull { it.name == name }?.displayName ?: name
        body.addView(group(listOf(
            row("Movies", "Primary metadata provider for movies", trailing = valueText(label(movieProv))) {
                choose("Movies provider", provs.map { it.displayName }, label(movieProv)) {
                    prefs.edit().putString("meta_movie_provider", provs[it].name).apply(); renderShell()
                }
            },
            row("Series", "Provider for TV series and episodes", trailing = valueText(label(seriesProv))) {
                choose("Series provider", provs.map { it.displayName }, label(seriesProv)) {
                    prefs.edit().putString("meta_series_provider", provs[it].name).apply(); renderShell()
                }
            }
        ), hasIcons = false))
        body.addView(groupLabel("Presentation"))
        val langs = listOf("en-US", "tr-TR", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP", "pt-BR")
        val curLang = prefs.getString("meta_language", "en-US") ?: "en-US"
        val arts = ArtworkProvider.entries
        val artProv = prefs.getString("meta_artwork_provider", ArtworkProvider.PRIMARY_PROVIDER.name) ?: ArtworkProvider.PRIMARY_PROVIDER.name
        body.addView(group(listOf(
            row("Language", "Titles, synopses and artwork", trailing = valueText(curLang)) {
                choose("Metadata language", langs, curLang) { prefs.edit().putString("meta_language", langs[it]).apply(); renderShell() }
            },
            row("Artwork", "Poster and backdrop source", trailing = valueText(artProv)) {
                choose("Artwork provider", arts.map { it.name }, artProv) {
                    prefs.edit().putString("meta_artwork_provider", arts[it].name).apply(); renderShell()
                }
            },
            toggleRow("MDBList ratings", "Show IMDb, Rotten Tomatoes and Metacritic", "meta_mdblist", true)
        ), hasIcons = false))
    }

    private fun buildPlaybackPage(body: LinearLayout) {
        body.addView(groupLabel("Skip"))
        val introMode = prefs.getString("skip_intro", "PROMPT") ?: "PROMPT"
        val modes = listOf("PROMPT", "AUTO_SKIP", "OFF")
        val modeLabels = listOf("Show button", "Skip automatically", "Off")
        body.addView(group(listOf(
            row("Skip intro", "Intro, recap and credits segments", trailing = valueText(modeLabels[modes.indexOf(introMode).coerceAtLeast(0)])) {
                choose("Skip intro", modeLabels, modeLabels[modes.indexOf(introMode).coerceAtLeast(0)]) {
                    prefs.edit().putString("skip_intro", modes[it]).apply(); renderShell()
                }
            }
        ), hasIcons = false))
        body.addView(groupLabel("Auto-play"))
        body.addView(group(listOf(
            toggleRow("Auto-play next episode", "Show the Up Next countdown when credits start", "next_autoplay", true)
        ), hasIcons = false))
    }

    private fun buildTrackingPage(body: LinearLayout) {
        body.addView(groupLabel("Accounts"))
        body.addView(brandCard(
            colors = intArrayOf(Color.parseColor("#8E24AA"), Color.parseColor("#E91E63"), Color.parseColor("#ED1C24")),
            wordmark = "trakt", status = "Not connected"
        ) {
            AlertDialog.Builder(this)
                .setTitle("Trakt")
                .setMessage("Trakt sign-in isn't available in the Android app yet. Scrobbling and watchlist sync will appear here once it's wired up.")
                .setPositiveButton("OK", null)
                .show()
        })
        val mdb = prefs.getBoolean("meta_mdblist", true)
        body.addView(brandCard(
            colors = intArrayOf(Color.parseColor("#1D4F8F"), Color.parseColor("#2563EB")),
            wordmark = "MDBList", status = if (mdb) "Ratings enabled" else "Ratings disabled", tile = "M"
        ) {
            prefs.edit().putBoolean("meta_mdblist", !mdb).apply()
            renderShell()
        })
    }

    private fun brandCard(colors: IntArray, wordmark: String, status: String, tile: String? = null, onClick: () -> Unit): View {
        val card = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply { cornerRadius = dpf(30f) }
            foreground = focusRingForeground(30)
        }
        card.addView(text((tile ?: wordmark.take(1)).uppercase(), 96f, withAlpha(Color.WHITE, 26), tfBlack), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.END).apply {
            marginEnd = dp(64)
        })
        val col = vbox().apply { setPadding(dp(24), dp(22), dp(60), dp(22)) }
        val brandRow = hbox()
        if (tile != null) {
            brandRow.addView(text(tile, 26f, Color.WHITE, tfBlack).apply {
                gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#3B82F6"), 8)
            }, lp(dp(44), dp(44)) { marginEnd = dp(12) })
        }
        brandRow.addView(text(wordmark, if (tile != null) 26f else 44f, Color.WHITE, tfBlack).apply { letterSpacing = -0.03f })
        col.addView(brandRow)
        col.addView(text(status, 17f, withAlpha(Color.WHITE, 230), tfMedium).apply { setPadding(0, dp(10), 0, 0) })
        card.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        card.addView(icon(R.drawable.ic_chevron_right, 28, Color.WHITE), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER_VERTICAL or Gravity.END).apply {
            marginEnd = dp(20)
        })
        clickable(card, onClick)
        return card.apply { layoutParams = lp(MATCH, dp(124)) { setMargins(dp(18), 0, dp(18), dp(14)) } }
    }

    private fun buildUpdatesPage(body: LinearLayout) {
        body.addView(groupLabel("Version"))
        body.addView(group(listOf(
            row("Installed", "CosmiStream for Android", trailing = valueText("v$CURRENT_VERSION")),
            row("Latest", if (latestVersion != null) "A newer release is available" else "Checked against CodeFloe releases",
                trailing = valueText(latestVersion?.let { "v$it" } ?: "Up to date")),
            toggleRow("Check on startup", "Look for new releases when the app launches", "update_auto", true)
        ), hasIcons = false))
        body.addView(text(if (latestVersion != null) "Download v$latestVersion" else "Check for Updates", 17f, onAccentColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 999)
            clickable(this) {
                if (latestVersion != null) openUrl(latestApkUrl ?: latestReleaseUrl) else checkForUpdates(interactive = true)
            }
        }, lp(MATCH, dp(56)) { setMargins(dp(18), dp(10), dp(18), 0) })
        body.addView(text("Updates are downloaded from codefloe.com over HTTPS. Android asks for confirmation before installing.", 14f, mutedColor(), tfRegular).apply {
            setPadding(dp(22), dp(14), dp(22), 0)
            setLineSpacing(0f, 1.15f)
        })
    }

    private fun buildAdvancedPage(body: LinearLayout) {
        body.addView(groupLabel("Startup"))
        body.addView(group(listOf(
            toggleRow("Remember last profile", "Skip “Who's watching?” and open the last selected profile", "remember_profile", false)
        ), hasIcons = false))
        body.addView(groupLabel("Data"))
        body.addView(group(listOf(
            row("Clear library", "Remove all ${libraryIds.size} saved titles for this device") {
                AlertDialog.Builder(this)
                    .setTitle("Clear library?")
                    .setMessage("This removes every saved title. It can't be undone.")
                    .setPositiveButton("Clear") { _, _ -> libraryIds.clear(); saveLibrary(); renderShell() }
                    .setNegativeButton("Cancel", null)
                    .show()
            },
            row("Reset metadata overrides", "Use the default provider for every title") {
                val ed = prefs.edit()
                prefs.all.keys.filter { it.startsWith("meta_override_") }.forEach { ed.remove(it) }
                ed.apply()
                Toast.makeText(this, "Metadata overrides cleared", Toast.LENGTH_SHORT).show()
            }
        ), hasIcons = false))
    }

    private fun showCreateThemeDialog() {
        val layout = vbox().apply { setPadding(dp(22), dp(8), dp(22), 0) }
        val nameIn = EditText(this).apply { hint = "Theme name (e.g. Sunset Gold)"; setText("My Theme"); setSingleLine() }
        val bgIn = EditText(this).apply { hint = "Background (#RRGGBB)"; setText(activeTheme.backgroundHex); setSingleLine() }
        val surfIn = EditText(this).apply { hint = "Surface (#RRGGBB)"; setText(activeTheme.surfaceHex); setSingleLine() }
        val accIn = EditText(this).apply { hint = "Accent (#RRGGBB)"; setText(activeTheme.accentHex); setSingleLine() }
        layout.addView(nameIn); layout.addView(bgIn); layout.addView(surfIn); layout.addView(accIn)

        AlertDialog.Builder(this)
            .setTitle("Create custom theme")
            .setView(layout)
            .setPositiveButton("Save & Apply") { _, _ ->
                runCatching {
                    val name = nameIn.text.toString().trim()
                    val id = "custom-" + name.lowercase().replace(Regex("[^a-z0-9]+"), "-")
                    val custom = AppTheme(
                        id = id,
                        name = name,
                        backgroundHex = bgIn.text.toString().trim(),
                        sidebarHex = bgIn.text.toString().trim(),
                        surfaceHex = surfIn.text.toString().trim(),
                        accentHex = accIn.text.toString().trim(),
                        secondaryAccentHex = activeTheme.secondaryAccentHex,
                        textHex = activeTheme.textHex,
                        mutedTextHex = activeTheme.mutedTextHex,
                        builtIn = false
                    )
                    customThemes.removeAll { it.id == custom.id }
                    customThemes.add(custom)
                    saveCustomThemes()
                    activeTheme = custom
                    prefs.edit().putString("theme_id", custom.id).apply()
                    renderShell()
                }.onFailure { err ->
                    Toast.makeText(this, err.message ?: "Invalid hex color", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pill(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        text(label, 15f, if (primary) onAccentColor() else textColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = if (primary) interactiveBg(accentColor(), 999) else interactiveBg(surfaceColor(), 999)
            setPadding(dp(20), dp(11), dp(20), dp(11))
            clickable(this, onClick)
        }

    // endregion

    // region player

    /** Interactive Nuvio-style Player HUD powered by :core SkipController & NextEpisodeController. */
    private fun openPlayerOverlay(item: ShowItem) {
        resetTransientState()
        rerender = { }
        applySystemBarAppearance(lightContent = true)
        val introMode = runCatching {
            SkipBehavior.valueOf(prefs.getString("skip_intro", "PROMPT") ?: "PROMPT")
        }.getOrDefault(SkipBehavior.PROMPT)
        val skipCtrl = SkipController(SkipPreferences(intro = introMode))
        skipCtrl.load(
            listOf(
                SkipSegment(SkipSegmentType.INTRO, 10_000L, 38_000L, "introdb"),
                SkipSegment(SkipSegmentType.CREDITS, 132_000L, 150_000L, "introdb")
            )
        )
        val nextCtrl = NextEpisodeController(
            NextEpisodeConfig(autoPlayEnabled = prefs.getBoolean("next_autoplay", true), countdownSeconds = 10)
        )
        val nextRef = item.nextEpCode?.let {
            EpisodeRef(MediaId(imdb = item.id), item.title, 1, 3, item.nextEpTitle)
        }
        nextCtrl.setNextEpisode(nextRef)

        var posMs = 8_000L
        var paused = false
        val durationMs = 150_000L
        fun fmt(ms: Long): String { val s = (ms / 1000L).toInt(); return "%d:%02d".format(s / 60, s % 60) }

        val stage = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        stage.addView(ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed).apply {
            alpha = 0.35f
        }, FrameLayout.LayoutParams(MATCH, MATCH))

        val topBar = hbox().apply { setPadding(dp(16), topInset + dp(12), dp(16), dp(12)) }
        val back = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(120, 0, 0, 0), 999)
            addView(icon(R.drawable.ic_back, 24, Color.WHITE), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = "Back"
        }
        clickable(back) { renderShell() }
        topBar.addView(back, lp(dp(46), dp(46)))
        val titleCol = vbox().apply { setPadding(dp(14), 0, 0, 0) }
        titleCol.addView(text(item.title, 18f, Color.WHITE, tfBold))
        item.shortEp(item.epCode)?.let { titleCol.addView(text(it, 13.5f, withAlpha(Color.WHITE, 190), tfMedium).apply { setPadding(0, dp(3), 0, 0) }) }
        topBar.addView(titleCol)
        stage.addView(topBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        val center = hbox().apply { gravity = Gravity.CENTER }
        fun circleBtn(res: Int, size: Int, onClick: () -> Unit): FrameLayout = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(110, 0, 0, 0), 999)
            addView(icon(res, size / 2, Color.WHITE), FrameLayout.LayoutParams(dp(size / 2), dp(size / 2), Gravity.CENTER))
            clickable(this, onClick)
        }
        val playPause = circleBtn(R.drawable.ic_pause, 84) {}
        center.addView(circleBtn(R.drawable.ic_replay10, 60) { posMs = (posMs - 10_000L).coerceAtLeast(0L) }, lp(dp(60), dp(60)))
        center.addView(playPause, lp(dp(84), dp(84)) { marginStart = dp(36); marginEnd = dp(36) })
        center.addView(circleBtn(R.drawable.ic_skip_next, 60) { posMs = (posMs + 10_000L).coerceAtMost(durationMs) }, lp(dp(60), dp(60)))
        stage.addView(center, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))

        val dock = vbox().apply { setPadding(dp(20), dp(12), dp(20), bottomInset + dp(20)) }
        val overlayRow = hbox().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        val skipPill = hbox().apply {
            background = interactiveBg(Color.WHITE, 999)
            setPadding(dp(20), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        val skipLabel = text("Skip Intro", 16f, Color.BLACK, tfBold)
        skipPill.addView(skipLabel)
        skipPill.addView(icon(R.drawable.ic_skip_next, 22, Color.BLACK), lp(dp(22), dp(22)) { marginStart = dp(6) })
        skipPill.isFocusable = true
        skipPill.isClickable = true
        overlayRow.addView(skipPill)
        dock.addView(overlayRow, lp(MATCH, WRAP) { bottomMargin = dp(14) })

        val upNextCard = vbox().apply {
            background = rounded(withAlpha(surfaceColor(), 240), 22)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            visibility = View.GONE
        }
        val upNextTitle = text("", 16f, textColor(), tfBold)
        val upNextSub = text("", 13.5f, accentColor(), tfMedium).apply { setPadding(0, dp(4), 0, dp(12)) }
        val upNextBtns = hbox()
        upNextBtns.addView(pill("Cancel", primary = false) { nextCtrl.cancel() })
        upNextBtns.addView(pill("Play Next", primary = true) {
            Toast.makeText(this, "Starting ${item.nextEpCode} · ${item.nextEpTitle}", Toast.LENGTH_SHORT).show()
            renderShell()
        }, lp(WRAP, WRAP) { marginStart = dp(10) })
        upNextCard.addView(text("UP NEXT", 12f, mutedColor(), tfBold).apply { letterSpacing = 0.1f; setPadding(0, 0, 0, dp(4)) })
        upNextCard.addView(upNextTitle)
        upNextCard.addView(upNextSub)
        upNextCard.addView(upNextBtns)
        dock.addView(upNextCard, lp(MATCH, WRAP) { bottomMargin = dp(14) })

        val timeRow = hbox()
        val posTxt = text(fmt(posMs), 13.5f, Color.WHITE, tfMedium)
        val seek = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = durationMs.toInt()
            progress = posMs.toInt()
            progressTintList = ColorStateList.valueOf(accentColor())
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 80))
        }
        timeRow.addView(posTxt, lp(dp(48), WRAP))
        timeRow.addView(seek, lp(0, dp(6)) { weight = 1f; marginStart = dp(8); marginEnd = dp(8) })
        timeRow.addView(text(fmt(durationMs), 13.5f, Color.WHITE, tfMedium).apply { gravity = Gravity.END }, lp(dp(48), WRAP))
        dock.addView(timeRow)

        val testRow = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) }
        testRow.addView(pill("Test Intro (0:12)", primary = false) { posMs = 12_000L })
        testRow.addView(pill("Test Up Next (2:12)", primary = false) { posMs = 132_000L }, lp(WRAP, WRAP) { marginStart = dp(10) })
        dock.addView(testRow)
        stage.addView(dock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        val playPauseIcon = playPause.getChildAt(0) as ImageView
        clickable(playPause) {
            paused = !paused
            playPauseIcon.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        }

        val tick = object : Runnable {
            override fun run() {
                if (!paused) posMs = (posMs + 1000L).coerceAtMost(durationMs)
                posTxt.text = fmt(posMs)
                seek.progress = posMs.toInt()

                when (val s = skipCtrl.evaluate(posMs)) {
                    is SkipOverlayState.AutoSkip -> {
                        posMs = s.targetMs
                        skipPill.visibility = View.GONE
                        Toast.makeText(this@CosmiStreamActivity, "Auto-skipped Intro", Toast.LENGTH_SHORT).show()
                    }
                    is SkipOverlayState.Prompt -> {
                        skipLabel.text = s.label
                        skipPill.setOnClickListener {
                            skipCtrl.markSkipped(s.segment)
                            posMs = s.segment.endMs
                            skipPill.visibility = View.GONE
                        }
                        skipPill.visibility = View.VISIBLE
                    }
                    SkipOverlayState.Hidden -> skipPill.visibility = View.GONE
                }

                when (val n = nextCtrl.evaluate(posMs, durationMs, skipCtrl.creditsStartMs(), posMs)) {
                    is NextEpisodeOverlayState.UpNext -> {
                        upNextTitle.text = n.next.displayTitle()
                        upNextSub.text = n.secondsRemaining?.let { "Playing in ${it}s" } ?: "Ready"
                        upNextCard.visibility = View.VISIBLE
                        skipPill.visibility = View.GONE
                    }
                    is NextEpisodeOverlayState.TriggerPlay -> {
                        Toast.makeText(this@CosmiStreamActivity, "Auto-playing ${n.next.displayTitle()}", Toast.LENGTH_SHORT).show()
                        renderShell()
                        return
                    }
                    NextEpisodeOverlayState.Hidden -> upNextCard.visibility = View.GONE
                }
                mainHandler.postDelayed(this, 1000L)
            }
        }
        playerTickRunnable = tick
        mainHandler.post(tick)
        backAction = { renderShell() }

        rootContainer.removeAllViews()
        rootContainer.addView(stage)
    }

    private fun stopPlayerTick() {
        playerTickRunnable?.let { mainHandler.removeCallbacks(it) }
        playerTickRunnable = null
    }

    // endregion

    // region updates & links

    private fun checkForUpdates(interactive: Boolean) {
        executor.execute {
            runCatching {
                val conn = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "CosmiStream-Android/$CURRENT_VERSION")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    if (interactive) {
                        mainHandler.post { Toast.makeText(this, "No updates found (HTTP $code)", Toast.LENGTH_SHORT).show() }
                    }
                    return@runCatching
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").removePrefix("v").removePrefix("V")
                val htmlUrl = json.optString("html_url", RELEASES_PAGE_URL)
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name")
                        val dl = a.optString("browser_download_url")
                        if (name.endsWith(".apk", ignoreCase = true) && dl.startsWith("https://")) {
                            apkUrl = dl
                            break
                        }
                    }
                }
                mainHandler.post {
                    if (tag.isNotBlank() && ReleaseAssetMatcher.isNewer(CURRENT_VERSION, tag)) {
                        latestVersion = tag
                        latestApkUrl = apkUrl
                        latestReleaseUrl = htmlUrl
                        rerender()
                        if (interactive) {
                            Toast.makeText(this, "Update v$tag available!", Toast.LENGTH_LONG).show()
                        }
                    } else if (interactive) {
                        Toast.makeText(this, "CosmiStream v$CURRENT_VERSION is up to date.", Toast.LENGTH_SHORT).show()
                    }
                }
            }.onFailure { err ->
                if (interactive) {
                    mainHandler.post {
                        Toast.makeText(this, "Update check failed: ${err.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun openUrl(url: String) {
        if (!url.startsWith("https://")) return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    private fun parseMediaDeepLink(uri: Uri?): String? {
        if (uri == null) return null
        if (!uri.scheme.equals("cosmistream", ignoreCase = true)) return null
        if (!uri.host.equals("media", ignoreCase = true)) return null
        val segment = uri.pathSegments.singleOrNull()?.trim() ?: return null
        if (segment.isEmpty() || segment.length > 128) return null
        if (segment.any { it.isISOControl() }) return null
        return segment
    }

    // endregion

    companion object {
        private const val CURRENT_VERSION = "0.1.0-alpha"
        private const val HERO_ROTATE_MS = 8_000L
        private const val RELEASES_API_URL =
            "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases/latest"
        private const val RELEASES_PAGE_URL =
            "https://codefloe.com/BarisBayraktar/CosmiStream/releases"
    }
}
