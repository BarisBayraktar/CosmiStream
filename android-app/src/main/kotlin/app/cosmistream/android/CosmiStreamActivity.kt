package app.cosmistream.android

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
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
import android.view.ViewOutlineProvider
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
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * CosmiStream Android & Android TV host activity.
 *
 * Layout: full-bleed featured hero with story-style progress, docked bottom navigation
 * (Home / Explore / Library / Settings), segmented filters with poster grids, and grouped settings.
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
        val language: String,
        val duration: String,
        val synopsis: String,
        val epCode: String?,
        val nextEpCode: String?,
        val nextEpTitle: String?,
        val progress: Int,
        val artTopHex: String,
        val artBottomHex: String,
        /** Openly licensed sample stream used for the built-in demo catalog. */
        val streamUrl: String
    ) {
        val isSeries: Boolean get() = type.equals("Series", ignoreCase = true)
        val seed: Int get() = id.hashCode()

        /** Minutes remaining based on [progress] and a "1h 54m" / "42m" duration string. */
        fun minutesLeft(): Int {
            val h = Regex("""(\d+)h""").find(duration)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val m = Regex("""(\d+)m""").find(duration)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            return ((h * 60 + m) * (100 - progress) / 100).coerceAtLeast(1)
        }

        /** "S01E02" -> "S1 E2". */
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
        ShowItem("tt1727587", "Sintel", "Series", 2026, "8.9", "4K · DV", "Fantasy", "EN", "42m",
            "A lone wanderer crosses frozen realms searching for the dragon she once rescued.",
            "S01E02", "S01E03", "The Obsidian Gate", 64, "#7A2B45", "#12162A", SAMPLE_SINTEL),
        ShowItem("tt2285752", "Tears of Steel", "Movie", 2025, "8.4", "4K · HDR10", "Sci-Fi", "EN", "1h 54m",
            "Scientists race to rewrite a crucial memory inside a neon-drenched Amsterdam.",
            null, null, null, 38, "#1A4A70", "#0D1222", SAMPLE_TEARS),
        ShowItem("tt4821368", "Cosmos Laundromat", "Series", 2026, "8.7", "4K · HDR10+", "Sci-Fi", "EN", "38m",
            "A strange traveler offers a chance to live any life across infinite worlds.",
            "S01E04", "S01E05", "First Cycle", 82, "#3A3488", "#101428", SAMPLE_BUNNY),
        ShowItem("tt9054692", "Spring", "Movie", 2024, "8.6", "4K · HDR10", "Animation", "EN", "1h 28m",
            "A shepherdess and her hound confront ancient spirits above the mist.",
            null, null, null, 0, "#24635A", "#0F1822", SAMPLE_BIPBOP),
        ShowItem("tt2184991", "Charge", "Series", 2026, "8.5", "4K · DV", "Action", "EN", "48m",
            "An intruder outsmarts autonomous guardians inside an orbital power plant.",
            "S02E01", "S02E02", "High Voltage", 21, "#7A4A1C", "#131524", SAMPLE_BIPBOP),
        ShowItem("tt0807840", "Elephants Dream", "Movie", 2023, "8.1", "1080p", "Sci-Fi", "EN", "1h 42m",
            "Two explorers navigate the impossible gears and surreal corridors of an endless living machine.",
            null, null, null, 0, "#4A3F7A", "#0E1120", SAMPLE_TEARS),
        ShowItem("tt1254207", "Big Buck Bunny", "Movie", 2024, "8.0", "4K · SDR", "Animation", "EN", "1h 12m",
            "A peaceful woodland morning turns into an inventive chain of slapstick contraptions.",
            null, null, null, 0, "#2F6B3F", "#0E181C", SAMPLE_BUNNY),
        ShowItem("tt3091421", "Wing It!", "Series", 2025, "8.3", "4K · HDR10", "Comedy", "EN", "30m",
            "An ambitious inventor and a chaotic feline co-pilot attempt to launch a handmade rocket.",
            "S01E01", "S01E02", "Booster Ignition", 0, "#74407A", "#121324", SAMPLE_BIPBOP)
    )

    private val builtInAddons = listOf(
        AddonRow("core.introdb", "IntroDB Skip Segments", "Intro, recap & credits timestamps with chapter fallback.", "movie / series", listOf("Official", "Protected"), true),
        AddonRow("core.stremio", "Stremio HTTP Protocol", "Data-only catalog, metadata, stream & subtitle bridge.", "movie / series", listOf("Official", "Protected"), true),
        AddonRow("community.cinemeta", "Cinemeta", "The official add-on for movie and series catalogs.", "movie / series", listOf("Official"), false),
        AddonRow("community.opensubs", "OpenSubtitles v3", "Multi-language subtitles for movies and TV shows.", "series / movie / other", listOf("Official"), false),
        AddonRow("community.watchhub", "WatchHub", "Find where to stream your favourite movies and shows.", "movie / series", listOf("Community"), false)
    )

    private data class Channel(val name: String, val group: String, val url: String)

    private data class AddonStream(
        val addon: String, val name: String, val title: String,
        val url: String?, val infoHash: String?, val fileIdx: Int?, val trackers: List<String>
    )

    private val builtInChannels = listOf(
        Channel("Live HLS Test", "Test stream", SAMPLE_LIVE)
    )
    private var playlistChannels: List<Channel> = emptyList()
    private var playlistStatus: String? = null
    private var playlistLoadedFrom: String? = null

    private enum class Tab { HOME, EXPLORE, LIBRARY, SETTINGS }

    private val executor = Executors.newSingleThreadExecutor()
    /**
     * Serialises torrent engine start/shutdown (so an old stream's cleanup can't delete the next stream's
     * cache dir) and is only shutdown() — never shutdownNow() — on destroy, so queued teardown still runs.
     */
    private val torrentExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("cosmistream_prefs", MODE_PRIVATE) }

    private var activeTab = Tab.HOME
    private var settingsPage: String? = null
    private var activeProfile = "Default"
    private var profiles = mutableListOf("Default")
    private var heroIndex = 0
    private var searchQuery = ""
    private var discoverType = "All"
    private var discoverSort = "Popular"
    private var discoverGenre = "All"
    private var libraryFilter = "All"
    private var librarySort = "Recent"
    private var profileEditMode = false

    // Profile editor state
    private var editorOriginal: String? = null
    private var editorName = ""
    private var editorColor = 0
    private var editorPhoto: Bitmap? = null
    private var editorPhotoChanged = false
    private var editorReturn: () -> Unit = {}
    private val avatarCache = HashMap<String, Bitmap?>()

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            // Decode off the main thread; the image may be large or on a slow provider.
            Thread({
                val bmp = loadSquareBitmap(uri)
                mainHandler.post {
                    if (isDestroyed || isFinishing) return@post
                    if (bmp == null) {
                        Toast.makeText(this, "Couldn't read that image", Toast.LENGTH_SHORT).show()
                    } else {
                        editorPhoto = bmp
                        editorPhotoChanged = true
                    }
                    renderProfileEditor()
                }
            }, "cosmistream-avatar-decode").start()
        }
    }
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
    private var exo: ExoPlayer? = null
    private var torrentStreamer: TorrentStreamer? = null
    /** Exit action of the currently open player; used to leave the player when the app is backgrounded. */
    private var playerExit: (() -> Unit)? = null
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

    override fun onPause() {
        super.onPause()
        exo?.pause()
    }

    override fun onStop() {
        super.onStop()
        // Don't keep leeching/seeding (or holding the decoder) in the background. Leave the player for its
        // exit screen (details / shell / live TV) so coming back shows a usable UI, not a dead player view.
        if (!isChangingConfigurations && (exo != null || torrentStreamer != null)) {
            val exit = playerExit
            playerExit = null
            stopPlayerTick()
            releasePlayer()
            exit?.invoke()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        releasePlayer()
        stopPlayerTick()
        stopHeroRotation()
        executor.shutdownNow()
        // Lets the queued torrent shutdown (session, HTTP server, cache) finish on its own thread.
        torrentExecutor.shutdown()
    }

    /** Runs torrent engine work in order on [torrentExecutor]; falls back to a fresh thread after destroy. */
    private fun onTorrentThread(task: () -> Unit) {
        try {
            torrentExecutor.execute { task() }
        } catch (e: RejectedExecutionException) {
            Thread({ task() }, "cosmistream-torrent-shutdown").start()
        }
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
    /** Highlight colour for ratings, eyebrows and "new" markers (gold in Red Giant). */
    private fun highlightColor() = Color.parseColor(activeTheme.secondaryAccentHex)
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

    private val avatarPalette = listOf("#3E60B2", "#AC722E", "#308A6C", "#8E4286", "#B83E4A", "#2F7FA8", "#C0841A", "#5B6170")

    private fun defaultAvatarColor(name: String): Int =
        Color.parseColor(avatarPalette[(name.lowercase().hashCode() and 0x7FFFFFFF) % avatarPalette.size])

    private fun avatarColor(name: String): Int = prefs.getInt(colorKey(name), defaultAvatarColor(name))

    private fun colorKey(name: String) = "avatar_color_" + name.lowercase()

    private fun avatarFile(name: String): File =
        File(File(filesDir, "avatars"), "p_" + Integer.toHexString(name.lowercase().hashCode()) + ".png")

    private fun avatarBitmap(name: String): Bitmap? = avatarCache.getOrPut(name.lowercase()) {
        val f = avatarFile(name)
        if (f.isFile) runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull() else null
    }

    private fun roundOutline(radiusPx: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    /** Rounded-square ("squircle") profile tile: the profile photo if set, otherwise a coloured initial. */
    private fun avatar(name: String, sizeDp: Int, ring: Boolean): View =
        avatarView(name.firstOrNull()?.uppercaseChar()?.toString() ?: "?", avatarColor(name), avatarBitmap(name), sizeDp, ring)

    private fun avatarView(initial: String, color: Int, photo: Bitmap?, sizeDp: Int, ring: Boolean): View {
        val radius = sizeDp * 0.3f
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            if (ring) background = GradientDrawable().apply {
                cornerRadius = dpf(radius + 2f)
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), highlightColor())
            }
        }
        val inset = if (ring) dp(3) else 0
        val innerRadius = dpf(radius - if (ring) 2f else 0f)
        val inner: View = if (photo != null) {
            ImageView(this).apply {
                setImageBitmap(photo)
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = roundOutline(innerRadius)
                clipToOutline = true
            }
        } else {
            TextView(this).apply {
                text = initial
                textSize = sizeDp * 0.4f
                typeface = tfBlack
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(blend(color, Color.WHITE, 0.22f), blend(color, Color.BLACK, 0.25f))
                ).apply { cornerRadius = innerRadius }
            }
        }
        frame.addView(inner, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(inset, inset, inset, inset) })
        return frame
    }

    // endregion

    // region shell & navigation

    private fun resetTransientState() {
        screenTag = ""
        stopPlayerTick()
        stopHeroRotation()
        releasePlayer()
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
            Tab.EXPLORE -> buildSearch(body)
            Tab.LIBRARY -> buildLibrary(body)
            Tab.SETTINGS -> buildSettings(body)
        }
        body.addView(spacer(96 + (bottomInset / resources.displayMetrics.density).toInt()))
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(buildBottomNav())

        backAction = when {
            activeTab == Tab.SETTINGS && settingsPage != null -> { { settingsPage = null; renderShell() } }
            activeTab != Tab.HOME -> { { activeTab = Tab.HOME; renderShell() } }
            else -> null
        }

        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun switchTab(tab: Tab) {
        if (tab == activeTab && tab == Tab.SETTINGS && settingsPage != null) {
            settingsPage = null
        } else if (tab != activeTab) {
            settingsPage = null
        }
        activeTab = tab
        renderShell()
    }

    /**
     * Material 3 style navigation bar: docked surface-container bar, 64x32dp pill indicator
     * behind the active icon, labels underneath.
     */
    private fun buildBottomNav(): View {
        val container = blend(bgColor(), surfaceColor(), 0.85f)
        val bar = hbox().apply {
            gravity = Gravity.TOP
            setBackgroundColor(container)
            setPadding(dp(4), dp(12), dp(4), dp(16) + bottomInset)
            elevation = dpf(3f)
        }
        val items = listOf(
            Triple(Tab.HOME, "Home", R.drawable.ic_home),
            Triple(Tab.EXPLORE, "Explore", R.drawable.ic_explore),
            Triple(Tab.LIBRARY, "Library", R.drawable.ic_library),
            Triple(Tab.SETTINGS, "Settings", R.drawable.ic_settings)
        )
        for ((tab, label, iconRes) in items) {
            val active = tab == activeTab
            val cell = vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = label
                isFocusable = true
                isClickable = true
                setOnClickListener { switchTab(tab) }
            }
            val indicator = FrameLayout(this).apply {
                // Pill indicator for the active destination; ripple + focus ring on the pill for all.
                val pill = rounded(if (active) withAlpha(accentColor(), 64) else Color.TRANSPARENT, 16)
                background = RippleDrawable(ColorStateList.valueOf(withAlpha(textColor(), 40)), pill, rounded(Color.WHITE, 16))
                foreground = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), rounded(Color.TRANSPARENT, 16, accentColor(), 2))
                }
                isDuplicateParentStateEnabled = true
                addView(icon(iconRes, 24, if (active) accentColor() else blend(mutedColor(), textColor(), 0.3f)),
                    FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            }
            cell.addView(indicator, lp(dp(64), dp(32)))
            cell.addView(text(label, 12f, if (active) textColor() else mutedColor(), if (active) tfBold else tfMedium).apply {
                setPadding(0, dp(4), 0, 0)
            })
            bar.addView(cell, lp(0, WRAP) { weight = 1f })
        }
        return bar.apply { layoutParams = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM) }
    }

    private fun pageHeader(body: LinearLayout, title: String, showBack: Boolean, onBack: () -> Unit = {}) {
        val row = hbox().apply { setPadding(dp(if (showBack) 8 else 20), topInset + dp(14), dp(20), dp(if (showBack) 8 else 14)) }
        if (showBack) {
            val back = icon(R.drawable.ic_back, 24, textColor()).apply {
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = interactiveBg(Color.TRANSPARENT, 999)
                contentDescription = "Back"
            }
            clickable(back) { onBack() }
            row.addView(back, lp(dp(46), dp(46)) { marginEnd = dp(6) })
        }
        row.addView(text(title, if (showBack) 22f else 30f, textColor(), if (showBack) tfBold else tfBlack).apply {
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

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        // Starfield backdrop in the theme's colours.
        root.addView(ArtView(this).setArt(blend(bgColor(), accentColor(), 0.14f), bgColor(), "cosmistream".hashCode())
            .setFade(bgColor(), 0.35f), FrameLayout.LayoutParams(MATCH, MATCH))

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val col = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), topInset + dp(88), dp(24), bottomInset + dp(32))
        }
        col.addView(ImageView(this).apply {
            setImageResource(if (isLight(bgColor())) R.drawable.ic_logo_light else R.drawable.ic_logo_dark)
        }, lp(dp(56), dp(56)))
        col.addView(text(if (profileEditMode) "Edit profiles" else "Choose a profile", 28f, textColor(), tfBlack).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(6))
        })
        col.addView(text(if (profileEditMode) "Tap a profile to change its photo, name or colour" else "Pick who's watching on this device",
            14.5f, mutedColor(), tfRegular).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(36))
        })

        val cols = if (screenW() / resources.displayMetrics.density > 600) 4 else 3
        val tile = 92
        val grid = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val entries: List<String?> = profiles + listOf(null)
        for (rowItems in entries.chunked(cols)) {
            val row = hbox().apply { gravity = Gravity.CENTER }
            for (name in rowItems) {
                val cell = vbox().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(8), dp(6), dp(8), dp(16))
                }
                val box = FrameLayout(this).apply { foreground = focusRingForeground((tile * 0.3f).toInt() + 2) }
                if (name != null) {
                    box.addView(avatar(name, tile, ring = false), FrameLayout.LayoutParams(dp(tile), dp(tile), Gravity.CENTER))
                    if (profileEditMode) {
                        box.addView(FrameLayout(this).apply {
                            background = rounded(Color.argb(150, 0, 0, 0), (tile * 0.3f).toInt())
                            addView(icon(R.drawable.ic_edit, 28, Color.WHITE), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
                        }, FrameLayout.LayoutParams(MATCH, MATCH))
                    }
                } else {
                    box.background = rounded(Color.TRANSPARENT, (tile * 0.3f).toInt(), blend(bgColor(), textColor(), 0.25f), 2)
                    box.addView(icon(R.drawable.ic_add, 34, mutedColor()), FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
                }
                cell.addView(box, lp(dp(tile), dp(tile)))
                cell.addView(text(name ?: "New", 15f, if (name != null) textColor() else mutedColor(), tfMedium).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, 0)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, lp(dp(tile), WRAP))
                clickable(box) {
                    when {
                        name == null -> openProfileEditor(null) { renderProfileGate(fromShell) }
                        profileEditMode -> openProfileEditor(name) { renderProfileGate(fromShell) }
                        else -> {
                            activeProfile = name
                            saveProfiles()
                            activeTab = Tab.HOME
                            settingsPage = null
                            renderShell()
                        }
                    }
                }
                row.addView(cell)
            }
            grid.addView(row)
        }
        col.addView(grid)
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        fun cornerButton(res: Int, desc: String, gravity: Int, onClick: () -> Unit) {
            val b = FrameLayout(this).apply {
                background = interactiveBg(withAlpha(surfaceColor(), 220), 14)
                addView(icon(res, 22, if (res == R.drawable.ic_check) accentColor() else textColor()),
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
                contentDescription = desc
            }
            clickable(b, onClick)
            root.addView(b, FrameLayout.LayoutParams(dp(46), dp(46), gravity).apply {
                setMargins(dp(18), topInset + dp(16), dp(18), 0)
            })
        }
        cornerButton(if (profileEditMode) R.drawable.ic_check else R.drawable.ic_edit,
            if (profileEditMode) "Done editing" else "Edit profiles", Gravity.TOP or Gravity.END) {
            profileEditMode = !profileEditMode
            renderProfileGate(fromShell)
        }
        if (fromShell) cornerButton(R.drawable.ic_back, "Back", Gravity.TOP or Gravity.START) {
            profileEditMode = false
            renderShell()
        }
        backAction = when {
            profileEditMode -> { { profileEditMode = false; renderProfileGate(fromShell) } }
            fromShell -> { { renderShell() } }
            else -> null
        }

        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    // region profile editor

    private fun openProfileEditor(name: String?, onDone: () -> Unit) {
        editorOriginal = name
        editorName = name.orEmpty()
        editorColor = if (name != null) avatarColor(name) else Color.parseColor(avatarPalette[profiles.size % avatarPalette.size])
        editorPhoto = name?.let { avatarBitmap(it) }
        editorPhotoChanged = false
        editorReturn = onDone
        renderProfileEditor()
    }

    private fun renderProfileEditor() {
        resetTransientState()
        rerender = { renderProfileEditor() }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        val isNew = editorOriginal == null

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(32)) }
        pageHeader(body, if (isNew) "New profile" else "Edit profile", showBack = true) { editorReturn() }

        // Live preview
        val previewHolder = FrameLayout(this)
        fun refreshPreview() {
            previewHolder.removeAllViews()
            val initial = editorName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            previewHolder.addView(avatarView(initial, editorColor, editorPhoto, 128, ring = false),
                FrameLayout.LayoutParams(dp(128), dp(128), Gravity.CENTER))
            previewHolder.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accentColor())
                    setStroke(dp(3), bgColor())
                }
                addView(icon(R.drawable.ic_edit, 18, onAccentColor()), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM or Gravity.END))
        }
        refreshPreview()
        previewHolder.contentDescription = "Choose photo"
        clickable(previewHolder) { pickPhoto.launch("image/*") }
        val previewRow = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        previewRow.addView(previewHolder, lp(dp(140), dp(140)))

        val photoButtons = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) }
        photoButtons.addView(text(if (editorPhoto != null) "Change photo" else "Add photo", 14.5f, textColor(), tfBold).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), 0, dp(20), 0)
            background = interactiveBg(withAlpha(accentColor(), 56), 999)
            clickable(this) { pickPhoto.launch("image/*") }
        }, lp(WRAP, dp(40)))
        if (editorPhoto != null) {
            photoButtons.addView(text("Remove", 14.5f, accentColor(), tfBold).apply {
                gravity = Gravity.CENTER
                setPadding(dp(18), 0, dp(18), 0)
                background = interactiveBg(Color.TRANSPARENT, 999)
                clickable(this) {
                    editorPhoto = null
                    editorPhotoChanged = true
                    renderProfileEditor()
                }
            }, lp(WRAP, dp(40)) { marginStart = dp(8) })
        }
        previewRow.addView(photoButtons)
        body.addView(previewRow, lp(MATCH, WRAP))

        // Name field (Material outlined text field)
        body.addView(groupLabel("Name"))
        val nameField = EditText(this).apply {
            setText(editorName)
            setSelection(editorName.length)
            hint = "Profile name"
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 17f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            filters = arrayOf(android.text.InputFilter.LengthFilter(32))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), rounded(Color.TRANSPARENT, 8, accentColor(), 2))
                addState(intArrayOf(), rounded(Color.TRANSPARENT, 8, outlineColor(), 1))
            }
            setPadding(dp(16), 0, dp(16), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    editorName = s?.toString().orEmpty()
                    if (editorPhoto == null) refreshPreview()
                }
            })
        }
        body.addView(nameField, lp(MATCH, dp(56)) { setMargins(dp(20), 0, dp(20), 0) })

        // Colour swatches
        body.addView(groupLabel("Colour"))
        body.addView(text("Used for the initial when there's no photo", 13.5f, mutedColor(), tfRegular).apply {
            setPadding(dp(24), 0, dp(24), dp(12))
        })
        val swatches = hbox().apply { setPadding(dp(20), 0, dp(20), 0) }
        for (hex in avatarPalette) {
            val c = Color.parseColor(hex)
            val selected = c == editorColor
            val sw = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (selected) setStroke(dp(3), textColor())
                }
                foreground = focusRingForeground(999)
                contentDescription = "Colour $hex"
                if (selected) addView(icon(R.drawable.ic_check, 20, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            }
            clickable(sw) {
                editorColor = c
                renderProfileEditor()
            }
            swatches.addView(sw, lp(0, dp(40)) { weight = 1f; marginEnd = dp(8) })
        }
        body.addView(swatches)

        val save = text(if (isNew) "Create profile" else "Save", 16f, onAccentColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 999)
            clickable(this) { saveProfileEditor() }
        }
        body.addView(save, lp(MATCH, dp(52)) { setMargins(dp(20), dp(32), dp(20), 0) })
        if (!isNew && profiles.size > 1) {
            body.addView(text("Delete profile", 15f, Color.parseColor("#EF5350"), tfBold).apply {
                gravity = Gravity.CENTER
                background = interactiveBg(Color.TRANSPARENT, 999)
                clickable(this) { confirmDeleteProfile(editorOriginal!!) }
            }, lp(MATCH, dp(48)) { setMargins(dp(20), dp(8), dp(20), 0) })
        }

        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        backAction = { editorReturn() }
        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun saveProfileEditor() {
        val clean = editorName.trim()
        val original = editorOriginal
        when {
            clean.isEmpty() -> { Toast.makeText(this, "Name can't be empty", Toast.LENGTH_SHORT).show(); return }
            clean.any { it.isISOControl() || it == '/' || it == '\\' } -> {
                Toast.makeText(this, "Name contains characters that aren't allowed", Toast.LENGTH_SHORT).show(); return
            }
            profiles.any { it.equals(clean, ignoreCase = true) && !it.equals(original, ignoreCase = true) } -> {
                Toast.makeText(this, "A profile named $clean already exists", Toast.LENGTH_SHORT).show(); return
            }
        }
        val ed = prefs.edit()
        val dir = File(filesDir, "avatars").apply { mkdirs() }
        if (original == null) {
            profiles.add(clean)
        } else if (original != clean) {
            val idx = profiles.indexOf(original)
            if (idx >= 0) profiles[idx] = clean
            if (activeProfile == original) activeProfile = clean
            ed.remove(colorKey(original))
            if (!editorPhotoChanged && !original.equals(clean, ignoreCase = true)) {
                val from = avatarFile(original)
                if (from.isFile) from.renameTo(avatarFile(clean))
            }
        }
        ed.putInt(colorKey(clean), editorColor).apply()
        if (editorPhotoChanged) {
            if (original != null && !original.equals(clean, ignoreCase = true)) avatarFile(original).delete()
            val target = avatarFile(clean)
            val photo = editorPhoto
            if (photo == null) {
                target.delete()
            } else {
                runCatching { target.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                    .onFailure { Toast.makeText(this, "Couldn't save photo: ${it.message}", Toast.LENGTH_SHORT).show() }
            }
        }
        if (dir.listFiles().isNullOrEmpty()) dir.delete()
        avatarCache.clear()
        saveProfiles()
        editorReturn()
    }

    private fun confirmDeleteProfile(name: String) {
        AlertDialog.Builder(this)
            .setTitle("Delete $name?")
            .setMessage("This removes the profile and its photo from this device.")
            .setPositiveButton("Delete") { _, _ ->
                profiles.remove(name)
                if (activeProfile == name) activeProfile = profiles.first()
                prefs.edit().remove(colorKey(name)).apply()
                avatarFile(name).delete()
                avatarCache.clear()
                saveProfiles()
                editorReturn()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Decodes [uri] (downsampled), applies EXIF rotation, centre-crops to a square and scales to 256px. */
    private fun loadSquareBitmap(uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= AVATAR_PX * 2) sample *= 2
        val raw = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val degrees = contentResolver.openInputStream(uri)?.use {
            when (android.media.ExifInterface(it).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val side = minOf(raw.width, raw.height)
        val matrix = Matrix().apply {
            if (degrees != 0f) postRotate(degrees)
            postScale(AVATAR_PX.toFloat() / side, AVATAR_PX.toFloat() / side)
        }
        Bitmap.createBitmap(raw, (raw.width - side) / 2, (raw.height - side) / 2, side, side, matrix, true)
    }.getOrNull()

    // endregion

    // region home

    private class HeroViews(
        val art: ArtView,
        val content: LinearLayout,
        val segments: LinearLayout,
        val eyebrow: TextView,
        val title: TextView,
        val meta: TextView,
        val synopsis: TextView
    )

    private fun buildHome(body: LinearLayout) {
        val heroHeight = (screenH() * 0.66f).toInt().coerceIn(dp(440), dp(700))
        val hero = FrameLayout(this)
        val art = ArtView(this).setFade(bgColor(), 0.38f, topScrim = true)
        hero.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))

        // Top app bar: brand on the left, profile tile on the right.
        val appBar = hbox().apply { setPadding(dp(20), topInset + dp(12), dp(16), 0) }
        appBar.addView(ImageView(this).apply { setImageResource(R.drawable.ic_logo_dark) }, lp(dp(30), dp(30)))
        appBar.addView(text("CosmiStream", 18f, Color.WHITE, tfBold).apply { setPadding(dp(10), 0, 0, 0) }, lp(0, WRAP) { weight = 1f })
        val profileTile = avatar(activeProfile, 36, ring = false).apply { contentDescription = "Switch profile" }
        clickable(profileTile) { renderProfileGate(fromShell = true) }
        appBar.addView(profileTile)
        hero.addView(appBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        val content = vbox().apply { setPadding(dp(22), 0, dp(22), dp(10)) }
        val segments = hbox().apply { setPadding(0, 0, dp(40), dp(18)) }
        val eyebrow = text("", 12.5f, highlightColor(), tfBold).apply { letterSpacing = 0.14f }
        val title = text("", 40f, Color.WHITE, tfBlack).apply {
            letterSpacing = -0.02f
            setLineSpacing(0f, 0.9f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(10), 0, 0)
            setShadowLayer(dpf(14f), 0f, dpf(3f), Color.argb(140, 0, 0, 0))
        }
        val meta = text("", 14.5f, withAlpha(Color.WHITE, 230), tfMedium).apply { setPadding(0, dp(12), 0, 0) }
        val synopsis = text("", 14.5f, withAlpha(Color.WHITE, 190), tfRegular).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(8), dp(24), 0)
        }
        val buttons = hbox().apply { setPadding(0, dp(18), 0, 0) }
        val play = hbox().apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 14)
            setPadding(dp(22), 0, dp(24), 0)
        }
        play.addView(icon(R.drawable.ic_play, 24, onAccentColor()))
        play.addView(text("Play", 16f, onAccentColor(), tfBold).apply { setPadding(dp(6), 0, 0, 0) })
        clickable(play) { openPlayerOverlay(catalog[heroIndex.mod(catalog.size)]) }
        val info = hbox().apply {
            gravity = Gravity.CENTER
            background = interactiveBg(Color.argb(70, 255, 255, 255), 14)
            setPadding(dp(18), 0, dp(20), 0)
        }
        info.addView(icon(R.drawable.ic_info, 22, Color.WHITE))
        info.addView(text("More info", 16f, Color.WHITE, tfBold).apply { setPadding(dp(8), 0, 0, 0) })
        clickable(info) { openDetailsView(catalog[heroIndex.mod(catalog.size)]) }
        buttons.addView(play, lp(WRAP, dp(50)))
        buttons.addView(info, lp(WRAP, dp(50)) { marginStart = dp(10) })

        content.addView(segments, lp(MATCH, WRAP))
        content.addView(eyebrow)
        content.addView(title)
        content.addView(meta)
        content.addView(synopsis)
        content.addView(buttons)
        hero.addView(content, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        val views = HeroViews(art, content, segments, eyebrow, title, meta, synopsis)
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
            body.addView(sectionTitle("Keep watching"))
            body.addView(continueRow(continueItems))
        }
        body.addView(sectionTitle("Top rated", "More") { discoverSort = "Top rated"; switchTab(Tab.EXPLORE) })
        body.addView(posterRow(catalog.sortedByDescending { it.rating }))
        body.addView(sectionTitle("Series", "More") { discoverType = "Series"; switchTab(Tab.EXPLORE) })
        body.addView(posterRow(catalog.filter { it.isSeries }))
        body.addView(sectionTitle("Movies", "More") { discoverType = "Movies"; switchTab(Tab.EXPLORE) })
        body.addView(posterRow(catalog.filter { !it.isSeries }))
    }

    private fun metaLine(item: ShowItem, extra: List<String> = emptyList()): CharSequence {
        val plain = (listOf("★ ${item.rating}", item.genre, item.type, item.year.toString()) + extra).joinToString("  ·  ")
        return android.text.SpannableString(plain).apply {
            setSpan(android.text.style.ForegroundColorSpan(highlightColor()), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun bindHero(v: HeroViews, animate: Boolean) {
        val idx = heroIndex.mod(catalog.size)
        val item = catalog[idx]
        val apply = {
            v.art.setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            v.eyebrow.text = "FEATURED  ·  ${idx + 1} / ${catalog.size}"
            v.title.text = item.title
            v.meta.text = metaLine(item)
            v.synopsis.text = item.synopsis
            v.segments.removeAllViews()
            for (i in catalog.indices) {
                val color = when {
                    i == idx -> accentColor()
                    i < idx -> withAlpha(Color.WHITE, 200)
                    else -> withAlpha(Color.WHITE, 60)
                }
                v.segments.addView(View(this).apply { background = rounded(color, 999) },
                    lp(0, dp(3)) { weight = 1f; if (i > 0) marginStart = dp(4) })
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

    /** Keep-watching cards: 16:9 art with a progress edge, title and time remaining underneath. */
    private fun continueRow(items: List<ShowItem>): View {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(20), 0, dp(8), 0)
        }
        val row = hbox().apply { gravity = Gravity.TOP }
        val w = minOf((screenW() * 0.6f).toInt(), dp(320))
        val h = (w * 0.5625f).toInt()
        for (item in items) {
            val col = vbox().apply {
                background = interactiveBg(Color.TRANSPARENT, 14)
                contentDescription = item.title
            }
            val art = FrameLayout(this)
            art.addView(ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
                .setCornerRadius(dpf(14f)), FrameLayout.LayoutParams(MATCH, MATCH))
            art.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(130, 0, 0, 0)) }
                addView(icon(R.drawable.ic_play, 22, Color.WHITE), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            art.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = item.progress
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 60))
            }, FrameLayout.LayoutParams(MATCH, dp(3), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(8)) })
            col.addView(art, lp(w, h))
            col.addView(text(item.title, 15.5f, textColor(), tfBold).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(10), dp(2), 0)
            }, lp(w, WRAP))
            val meta = hbox().apply { setPadding(dp(2), dp(4), dp(2), dp(4)) }
            meta.addView(text(listOfNotNull(item.shortEp(item.epCode), "${item.minutesLeft()}m left").joinToString(" · "),
                13f, mutedColor(), tfMedium))
            if (item.nextEpCode != null) {
                meta.addView(View(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(highlightColor()) }
                }, lp(dp(6), dp(6)) { marginStart = dp(8); marginEnd = dp(5) })
                meta.addView(text("New episode", 13f, highlightColor(), tfMedium))
            }
            col.addView(meta)
            clickable(col) { openPlayerOverlay(item) }
            col.setOnLongClickListener { openDetailsView(item); true }
            row.addView(col, lp(w, WRAP) { marginEnd = dp(14) })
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

    private fun outlineColor() = blend(bgColor(), textColor(), 0.28f)

    /** Material segmented button row (single select) with a check mark on the selected segment. */
    private fun segmented(options: List<String>, selected: String, onPick: (String) -> Unit): View {
        val group = hbox().apply { background = rounded(Color.TRANSPARENT, 999, outlineColor(), 1) }
        options.forEachIndexed { i, opt ->
            val on = opt == selected
            val seg = hbox().apply {
                gravity = Gravity.CENTER
                val r = dpf(999f)
                val radii = when (i) {
                    0 -> floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                    options.lastIndex -> floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                    else -> FloatArray(8)
                }
                val fill = GradientDrawable().apply {
                    setColor(if (on) withAlpha(accentColor(), 60) else Color.TRANSPARENT)
                    cornerRadii = radii
                }
                val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadii = radii }
                background = RippleDrawable(ColorStateList.valueOf(withAlpha(textColor(), 36)), fill, mask)
                foreground = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                        setColor(Color.TRANSPARENT); cornerRadii = radii; setStroke(dp(2), accentColor())
                    })
                }
                setPadding(dp(12), 0, dp(12), 0)
            }
            if (on) seg.addView(icon(R.drawable.ic_check, 18, textColor()), lp(dp(18), dp(18)) { marginEnd = dp(6) })
            seg.addView(text(opt, 14f, textColor(), tfMedium))
            clickable(seg) { onPick(opt) }
            if (i > 0) group.addView(View(this).apply { setBackgroundColor(outlineColor()) }, lp(dp(1), MATCH))
            group.addView(seg, lp(0, MATCH) { weight = 1f })
        }
        return group
    }

    /** Material filter chip: 8dp corners, outlined when off, tonal with a check when on. */
    private fun filterChip(label: String, selected: Boolean, onClick: () -> Unit): View {
        val chip = hbox().apply {
            background = interactiveBg(if (selected) withAlpha(accentColor(), 60) else Color.TRANSPARENT, 8,
                if (selected) null else outlineColor())
            setPadding(dp(if (selected) 8 else 16), 0, dp(16), 0)
        }
        if (selected) chip.addView(icon(R.drawable.ic_check, 18, textColor()), lp(dp(18), dp(18)) { marginEnd = dp(8) })
        chip.addView(text(label, 14f, if (selected) textColor() else blend(mutedColor(), textColor(), 0.4f), tfMedium))
        clickable(chip, onClick)
        return chip
    }

    /** Assist chip with a sort icon that opens a popup of sort orders. */
    private fun sortChip(current: String, options: List<String>, onPick: (String) -> Unit): View {
        val chip = hbox().apply {
            background = interactiveBg(Color.TRANSPARENT, 8, outlineColor())
            setPadding(dp(10), 0, dp(10), 0)
            contentDescription = "Sort"
        }
        chip.addView(icon(R.drawable.ic_sort, 18, accentColor()), lp(dp(18), dp(18)) { marginEnd = dp(6) })
        chip.addView(text(current, 14f, textColor(), tfMedium))
        chip.addView(icon(R.drawable.ic_dropdown, 18, mutedColor()), lp(dp(18), dp(18)) { marginStart = dp(2) })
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
            setPadding(dp(20), 0, dp(20), dp(16))
        }
        val row = hbox()
        chips.forEachIndexed { i, c -> row.addView(c, lp(WRAP, dp(32)) { if (i > 0) marginStart = dp(8) }) }
        hsv.addView(row)
        return hsv
    }

    private fun filterBar(segments: View, sort: View): View {
        val row = hbox().apply { setPadding(dp(20), 0, dp(20), dp(12)) }
        row.addView(segments, lp(0, dp(40)) { weight = 1f })
        row.addView(sort, lp(WRAP, dp(40)) { marginStart = dp(10) })
        return row
    }

    private fun filteredDiscover(): List<ShowItem> {
        var items = catalog.filter {
            when (discoverType) {
                "Movies" -> !it.isSeries
                "Series" -> it.isSeries
                else -> true
            }
        }
        if (discoverGenre != "All") items = items.filter { it.genre == discoverGenre }
        val q = searchQuery.trim()
        if (q.isNotEmpty()) items = items.filter { it.title.contains(q, ignoreCase = true) || it.genre.contains(q, ignoreCase = true) }
        return when (discoverSort) {
            "Top rated" -> items.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            "Newest" -> items.sortedByDescending { it.year }
            "Title" -> items.sortedBy { it.title }
            else -> items
        }
    }

    private fun buildSearch(body: LinearLayout) {
        pageHeader(body, "Explore", showBack = false)

        // Material search bar: full-radius container, leading search icon, trailing clear.
        val field = hbox().apply {
            background = rounded(blend(bgColor(), surfaceColor(), 0.95f), 999)
            setPadding(dp(16), 0, dp(6), 0)
        }
        field.addView(icon(R.drawable.ic_search, 24, textColor()))
        val input = EditText(this).apply {
            hint = "Search titles and genres"
            setText(searchQuery)
            setSelection(searchQuery.length)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 16f
            typeface = tfRegular
            background = null
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(14), 0, dp(8), 0)
        }
        field.addView(input, lp(0, MATCH) { weight = 1f })
        val clear = icon(R.drawable.ic_close, 22, mutedColor()).apply {
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = interactiveBg(Color.TRANSPARENT, 999)
            visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
            contentDescription = "Clear search"
        }
        field.addView(clear, lp(dp(40), dp(40)))
        body.addView(field, lp(MATCH, dp(56)) { setMargins(dp(20), dp(4), dp(20), dp(16)) })

        val liveEntry = hbox().apply {
            background = interactiveBg(surfaceColor(), 16)
            setPadding(dp(16), dp(12), dp(12), dp(12))
        }
        liveEntry.addView(icon(R.drawable.ic_tv, 24, accentColor()))
        val liveCol = vbox().apply { setPadding(dp(14), 0, 0, 0) }
        liveCol.addView(text("Live TV", 16f, textColor(), tfBold))
        liveCol.addView(text(if (playlistChannels.isNotEmpty()) "${playlistChannels.size + builtInChannels.size} channels" else "Test channel and your M3U playlist",
            13f, mutedColor(), tfRegular).apply { setPadding(0, dp(2), 0, 0) })
        liveEntry.addView(liveCol, lp(0, WRAP) { weight = 1f })
        liveEntry.addView(chevron())
        clickable(liveEntry) { renderLiveTv { renderShell() } }
        body.addView(liveEntry, lp(MATCH, WRAP) { setMargins(dp(20), 0, dp(20), dp(16)) })

        body.addView(filterBar(
            segmented(listOf("All", "Movies", "Series"), discoverType) { discoverType = it; renderShell() },
            sortChip(discoverSort, listOf("Popular", "Top rated", "Newest", "Title")) { discoverSort = it; renderShell() }
        ))
        val genres = listOf("All") + catalog.map { it.genre }.distinct().sorted()
        body.addView(chipRow(*genres.map { g ->
            filterChip(g, g == discoverGenre) { discoverGenre = g; renderShell() }
        }.toTypedArray()))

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
        body.addView(filterBar(
            segmented(listOf("All", "Movies", "Series"), libraryFilter) { libraryFilter = it; renderShell() },
            sortChip(librarySort, listOf("Recent", "Title", "Rating", "Year")) { librarySort = it; renderShell() }
        ))
        var items = catalog.filter {
            it.id in libraryIds && when (libraryFilter) {
                "Movies" -> !it.isSeries
                "Series" -> it.isSeries
                else -> true
            }
        }
        items = when (librarySort) {
            "Title" -> items.sortedBy { it.title }
            "Rating" -> items.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            "Year" -> items.sortedByDescending { it.year }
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

    /** Full-screen details: backdrop with a left-aligned title block, actions, episodes and streams. */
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

        val backdropH = (screenH() * 0.52f).toInt().coerceIn(dp(360), dp(560))
        val backdrop = FrameLayout(this)
        backdrop.addView(ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            .setFade(bgColor(), 0.35f, topScrim = true), FrameLayout.LayoutParams(MATCH, MATCH))
        val titleBlock = vbox().apply { setPadding(dp(20), 0, dp(20), dp(4)) }
        titleBlock.addView(text(item.type.uppercase() + "  ·  " + item.quality, 12.5f, highlightColor(), tfBold).apply { letterSpacing = 0.12f })
        titleBlock.addView(text(item.title, 36f, Color.WHITE, tfBlack).apply {
            letterSpacing = -0.02f
            setLineSpacing(0f, 0.9f)
            setPadding(0, dp(8), 0, 0)
            setShadowLayer(dpf(14f), 0f, dpf(3f), Color.argb(140, 0, 0, 0))
        })
        titleBlock.addView(text("", 14f, withAlpha(Color.WHITE, 220), tfMedium).apply {
            text = metaLine(item, listOf(item.duration, item.language))
            setPadding(0, dp(10), 0, 0)
        })
        backdrop.addView(titleBlock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        col.addView(backdrop, lp(MATCH, backdropH))

        val content = vbox().apply { setPadding(dp(20), dp(18), dp(20), 0) }

        val playLabel = item.shortEp(item.epCode)?.let { "Play $it" } ?: if (item.progress > 0) "Resume" else "Play"
        val play = hbox().apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 999)
        }
        play.addView(icon(R.drawable.ic_play, 24, onAccentColor()))
        play.addView(text(playLabel, 16f, onAccentColor(), tfBold).apply { setPadding(dp(8), 0, 0, 0) })
        clickable(play) { openPlayerOverlay(item) { openDetailsView(item) } }
        content.addView(play, lp(MATCH, dp(52)))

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
        }
        content.addView(text(ratingsLine, 13.5f, mutedColor(), tfMedium).apply { setPadding(0, dp(10), 0, 0) })
        col.addView(content)

        if (item.isSeries) {
            col.addView(sectionTitle("Episodes"))
            col.addView(chipRow(filterChip("Season 1", true) {}))
            val eps = vbox().apply { setPadding(dp(20), 0, dp(20), 0) }
            for (ep in episodesFor(item)) eps.addView(episodeCard(item, ep))
            col.addView(eps)
        }

        col.addView(sectionTitle("Streams"))
        val streamCol = vbox().apply { setPadding(dp(20), 0, dp(20), 0) }
        val host = runCatching { Uri.parse(item.streamUrl).host }.getOrNull() ?: "web"
        streamCol.addView(streamCard("Direct", "Sample", "${item.title} · openly licensed sample", host) {
            openPlayerOverlay(item) { openDetailsView(item) }
        })
        col.addView(streamCol)
        if (customAddonUrls.isEmpty()) {
            col.addView(text("Install a Stremio-protocol add-on in Settings → Sources & add-ons to see more streams here.",
                13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), dp(4), dp(22), 0) })
        } else {
            val loading = text("Loading streams from ${customAddonUrls.size} add-on(s)…", 13.5f, mutedColor(), tfRegular).apply {
                setPadding(dp(2), dp(4), 0, dp(8))
            }
            streamCol.addView(loading)
            fetchAddonStreams(item) { results, errors ->
                if (!streamCol.isAttachedToWindow) return@fetchAddonStreams
                streamCol.removeView(loading)
                for (st in results) {
                    val isTorrent = st.url == null
                    streamCol.addView(streamCard(st.addon, st.name.lineSequence().firstOrNull()?.take(14) ?: "",
                        st.title.ifBlank { item.title },
                        if (isTorrent) "Torrent · streamed via the built-in engine" else (runCatching { Uri.parse(st.url).host }.getOrNull() ?: "")) {
                        if (isTorrent) {
                            confirmTorrentNotice { openPlayer(item.title, st.addon, null, item, torrent = st) { openDetailsView(item) } }
                        } else {
                            openPlayer(item.title, st.addon, st.url!!, item) { openDetailsView(item) }
                        }
                    })
                }
                val summary = when {
                    results.isEmpty() && errors.isEmpty() -> "Your add-ons returned no streams for this title."
                    errors.isNotEmpty() -> "Some add-ons failed: " + errors.joinToString("; ")
                    else -> null
                }
                summary?.let { streamCol.addView(text(it, 13f, mutedColor(), tfRegular).apply { setPadding(dp(2), dp(4), 0, 0) }) }
            }
        }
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
        clickable(card) { openPlayerOverlay(item) { openDetailsView(item) } }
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

    /** Material list section header: accent-coloured, sentence case. */
    private fun groupLabel(label: String): View = text(label, 14f, accentColor(), tfBold).apply {
        setPadding(dp(24), dp(22), dp(24), dp(6))
    }

    /** A Material list section. Rows sit directly on the background; sections are separated by a divider. */
    private fun group(rows: List<View>, @Suppress("UNUSED_PARAMETER") hasIcons: Boolean): View {
        val section = vbox()
        rows.forEach { section.addView(it) }
        section.addView(View(this).apply { setBackgroundColor(withAlpha(textColor(), 20)) },
            lp(MATCH, dp(1)) { setMargins(dp(24), dp(8), dp(24), 0) })
        return section.apply { layoutParams = lp(MATCH, WRAP) }
    }

    /** Material list item: 24dp leading icon, headline + supporting text, optional trailing control. */
    private fun row(
        title: String,
        subtitle: String? = null,
        iconRes: Int? = null,
        trailing: View? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val r = hbox().apply {
            setPadding(dp(24), dp(12), dp(20), dp(12))
            minimumHeight = dp(if (subtitle != null) 72 else 56)
            if (onClick != null) background = interactiveBg(Color.TRANSPARENT, 0)
        }
        if (iconRes != null) r.addView(icon(iconRes, 24, blend(mutedColor(), textColor(), 0.35f)), lp(dp(24), dp(24)) { marginEnd = dp(20) })
        val col = vbox()
        col.addView(text(title, 16.5f, textColor(), tfRegular))
        if (subtitle != null) col.addView(text(subtitle, 14f, mutedColor(), tfRegular).apply {
            setPadding(0, dp(4), 0, 0)
            setLineSpacing(0f, 1.1f)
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
                    PAGE_PROFILE -> buildAccountPage(body)
                    PAGE_THEME -> buildAppearancePage(body)
                    PAGE_SOURCES -> buildContentPage(body)
                    PAGE_METADATA -> buildMetadataPage(body)
                    PAGE_PLAYER -> buildPlaybackPage(body)
                    PAGE_SYNC -> buildTrackingPage(body)
                    PAGE_UPDATES -> buildUpdatesPage(body)
                    PAGE_DATA -> buildAdvancedPage(body)
                }
            }
        }
    }

    private fun buildSettingsRoot(body: LinearLayout) {
        pageHeader(body, "Settings", showBack = false)

        // Profile summary card (tonal surface).
        val card = hbox().apply {
            background = interactiveBg(surfaceColor(), 24)
            setPadding(dp(16), dp(16), dp(12), dp(16))
        }
        card.addView(avatar(activeProfile, 52, ring = false))
        val info = vbox().apply { setPadding(dp(16), 0, dp(8), 0) }
        info.addView(text(activeProfile, 18f, textColor(), tfBold))
        info.addView(text("Local profile · ${libraryIds.size} in library", 13.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(4), 0, 0) })
        card.addView(info, lp(0, WRAP) { weight = 1f })
        val switchBtn = text("Switch", 14f, accentColor(), tfBold).apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = interactiveBg(Color.TRANSPARENT, 999, outlineColor())
        }
        clickable(switchBtn) { renderProfileGate(fromShell = true) }
        card.addView(switchBtn)
        clickable(card) { openSettings(PAGE_PROFILE) }
        body.addView(card, lp(MATCH, WRAP) { setMargins(dp(16), dp(4), dp(16), dp(4)) })

        body.addView(groupLabel("Look & feel"))
        body.addView(group(listOf(
            row(PAGE_THEME, activeTheme.name, R.drawable.ic_palette) { openSettings(PAGE_THEME) }
        ), hasIcons = true))
        body.addView(groupLabel("Watching"))
        body.addView(group(listOf(
            row(PAGE_SOURCES, "Add-ons, web sources and live TV", R.drawable.ic_extension) { openSettings(PAGE_SOURCES) },
            row(PAGE_METADATA, "Providers, language and artwork", R.drawable.ic_movie) { openSettings(PAGE_METADATA) },
            row(PAGE_PLAYER, "Intro skip and auto-play", R.drawable.ic_play) { openSettings(PAGE_PLAYER) },
            row(PAGE_SYNC, "Trakt and MDBList ratings", R.drawable.ic_sync) { openSettings(PAGE_SYNC) }
        ), hasIcons = true))
        body.addView(groupLabel("App"))
        body.addView(group(listOf(
            row(PAGE_UPDATES, if (latestVersion != null) "v$latestVersion available" else "v$CURRENT_VERSION", R.drawable.ic_download) { openSettings(PAGE_UPDATES) },
            row(PAGE_DATA, "Startup behaviour and local data", R.drawable.ic_build) { openSettings(PAGE_DATA) }
        ), hasIcons = true))
        body.addView(text("CosmiStream v$CURRENT_VERSION · GPLv3+", 12.5f, mutedColor(), tfRegular).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        }, lp(MATCH, WRAP))
    }

    private fun buildAccountPage(body: LinearLayout) {
        val header = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(10))
        }
        header.addView(avatar(activeProfile, 96, ring = true).apply {
            contentDescription = "Edit profile"
            clickable(this) { openProfileEditor(activeProfile) { renderShell() } }
        })
        header.addView(text(activeProfile, 24f, textColor(), tfBold).apply { setPadding(0, dp(14), 0, dp(4)) })
        header.addView(text("${libraryIds.size} titles in library", 14f, mutedColor(), tfMedium))
        body.addView(header, lp(MATCH, WRAP))

        body.addView(groupLabel("Profile"))
        body.addView(group(listOf(
            row("Edit profile", "Photo, name and colour", R.drawable.ic_edit, trailing = chevron()) {
                openProfileEditor(activeProfile) { renderShell() }
            },
            row("Add profile", null, R.drawable.ic_add, trailing = chevron()) {
                openProfileEditor(null) { renderShell() }
            },
            row("Manage profiles", "${profiles.size} on this device", R.drawable.ic_group, trailing = chevron()) {
                profileEditMode = true
                renderProfileGate(fromShell = true)
            }
        ), hasIcons = true))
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
        body.addView(group(listOf(
            row("Live TV", "Channels and M3U playlist", R.drawable.ic_tv, trailing = chevron()) { renderLiveTv { renderShell() } }
        ), hasIcons = true))
    }

    private fun addonCard(addon: AddonRow, customUrl: String? = null): View {
        val installed = customUrl != null || addon.id in installedAddons
        val card = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.TRANSPARENT, 16, outlineColor(), 1)
            setPadding(dp(14), dp(16), dp(14), dp(16))
        }
        card.addView(FrameLayout(this).apply {
            background = rounded(withAlpha(accentColor(), 40), 12)
            addView(icon(R.drawable.ic_extension, 28, accentColor()), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        }, lp(dp(56), dp(56)))
        val info = vbox().apply { setPadding(dp(14), 0, dp(10), 0) }
        info.addView(text(addon.name, 17f, textColor(), tfBold).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val tags = hbox().apply { setPadding(0, dp(6), 0, dp(6)) }
        addon.tags.forEachIndexed { i, t ->
            tags.addView(text(t, 12f, textColor(), tfBold).apply {
                background = rounded(Color.TRANSPARENT, 6, outlineColor(), 1)
                setPadding(dp(8), dp(3), dp(8), dp(3))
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
            toggleRow("MDBList ratings", "Use MDBList for extra scores (not fetched on Android yet)", "meta_mdblist", true)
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
        body.addView(group(listOf(
            row("Trakt", "Scrobbling and watchlist sync", R.drawable.ic_sync, trailing = text("Not connected", 13f, mutedColor(), tfMedium)) {
                AlertDialog.Builder(this)
                    .setTitle("Trakt")
                    .setMessage("Trakt sign-in isn't available in the Android app yet. Scrobbling and watchlist sync will appear here once it's wired up.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        ), hasIcons = true))
        body.addView(groupLabel("Ratings"))
        body.addView(group(listOf(
            toggleRow("MDBList ratings", "Use MDBList for IMDb, Rotten Tomatoes and Metacritic scores (not fetched on Android yet)", "meta_mdblist", true)
        ), hasIcons = false))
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
            toggleRow("Remember last profile", "Open straight into the last selected profile", "remember_profile", false)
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

    // region live tv & add-on streams

    private var screenTag = ""

    private fun renderLiveTv(onExit: () -> Unit) {
        resetTransientState()
        screenTag = "live"
        rerender = { renderLiveTv(onExit) }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        val savedUrl = prefs.getString("iptv_playlist_url", "").orEmpty()
        if (savedUrl.isNotEmpty() && playlistLoadedFrom != savedUrl && playlistStatus == null) {
            loadPlaylist(savedUrl) { if (screenTag == "live") renderLiveTv(onExit) }
        }

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this)
        val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(24)) }
        pageHeader(body, "Live TV", showBack = true) { onExit() }

        body.addView(groupLabel("Playlist"))
        val inputRow = hbox().apply { setPadding(dp(20), 0, dp(20), 0) }
        val urlField = EditText(this).apply {
            hint = "M3U playlist URL"
            setText(savedUrl)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 15f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(Color.TRANSPARENT, 8, outlineColor(), 1)
            setPadding(dp(14), 0, dp(14), 0)
        }
        inputRow.addView(urlField, lp(0, dp(52)) { weight = 1f })
        fun useUrl(u: String) {
            if (!u.startsWith("https://") && !u.startsWith("http://")) {
                Toast.makeText(this, "Enter an http(s):// playlist URL", Toast.LENGTH_SHORT).show()
                return
            }
            prefs.edit().putString("iptv_playlist_url", u).apply()
            loadPlaylist(u) { if (screenTag == "live") renderLiveTv(onExit) }
            renderLiveTv(onExit)
        }
        inputRow.addView(pill("Load", primary = true) { useUrl(urlField.text.toString().trim()) }, lp(WRAP, dp(52)) { marginStart = dp(10) })
        body.addView(inputRow)
        body.addView(chipRow(filterChip("Preset: iptv-org Science", savedUrl == PRESET_PLAYLIST) { useUrl(PRESET_PLAYLIST) }).apply {
            setPadding(dp(20), dp(12), dp(20), dp(4))
        })
        playlistStatus?.let { body.addView(text(it, 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(4), dp(24), 0) }) }

        body.addView(groupLabel("Channels"))
        val channels = builtInChannels + playlistChannels
        body.addView(group(channels.take(300).map { ch ->
            row(ch.name, ch.group.ifBlank { Uri.parse(ch.url).host ?: "" }, R.drawable.ic_tv, trailing = text("LIVE", 11f, onAccentColor(), tfBold).apply {
                background = rounded(accentColor(), 6)
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }) { openPlayer(ch.name, ch.group, ch.url, null) { renderLiveTv(onExit) } }
        }, hasIcons = true))
        body.addView(text("Only add playlists of channels you're allowed to watch. Streams play directly from their source.",
            12.5f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(12), dp(24), 0) })

        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        backAction = { onExit() }
        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun httpGet(url: String, maxBytes: Int = 4 * 1024 * 1024): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CosmiStream-Android/$CURRENT_VERSION")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IllegalStateException("response too large")
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseM3u(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var pendingName: String? = null
        var pendingGroup = ""
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingName = line.substringAfterLast(',').trim().ifEmpty { "Channel" }
                    pendingGroup = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
                }
                line.isEmpty() || line.startsWith("#") -> Unit
                line.startsWith("http://") || line.startsWith("https://") -> {
                    out += Channel(pendingName ?: line.substringAfterLast('/'), pendingGroup, line)
                    pendingName = null
                    pendingGroup = ""
                    if (out.size >= 300) return out
                }
            }
        }
        return out
    }

    private fun loadPlaylist(url: String, onDone: () -> Unit) {
        playlistStatus = "Loading playlist…"
        executor.execute {
            val result = runCatching { parseM3u(httpGet(url)) }
            mainHandler.post {
                result.onSuccess {
                    playlistChannels = it
                    playlistLoadedFrom = url
                    playlistStatus = if (it.isEmpty()) "No channels found in that playlist." else "${it.size} channels loaded"
                }.onFailure {
                    playlistChannels = emptyList()
                    playlistLoadedFrom = url
                    playlistStatus = "Couldn't load playlist: ${it.message}"
                }
                onDone()
            }
        }
    }

    /** Queries every user-installed Stremio-protocol add-on: GET {base}/stream/{type}/{id}.json */
    private fun fetchAddonStreams(item: ShowItem, onDone: (List<AddonStream>, List<String>) -> Unit) {
        val type = if (item.isSeries) "series" else "movie"
        val epMatch = Regex("""S(\d+)E(\d+)""").find(item.epCode ?: "")
        val id = if (item.isSeries && epMatch != null) {
            "${item.id}:${epMatch.groupValues[1].toInt()}:${epMatch.groupValues[2].toInt()}"
        } else item.id
        val manifests = customAddonUrls.toList()
        executor.execute {
            val results = ArrayList<AddonStream>()
            val errors = ArrayList<String>()
            for (manifest in manifests) {
                val base = manifest.removeSuffix("/manifest.json")
                val label = runCatching { Uri.parse(manifest).host }.getOrNull() ?: "add-on"
                runCatching {
                    val json = JSONObject(httpGet("$base/stream/$type/${Uri.encode(id, ":")}.json"))
                    val arr = json.optJSONArray("streams") ?: return@runCatching
                    for (i in 0 until minOf(arr.length(), 30)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val url = o.optString("url").takeIf { it.startsWith("https://") || it.startsWith("http://") }
                        val hash = o.optString("infoHash").takeIf { it.isNotBlank() }
                        if (url == null && hash == null) continue
                        val fileIdx = o.optInt("fileIdx", -1).takeIf { it >= 0 }
                        val trackers = ArrayList<String>()
                        o.optJSONArray("sources")?.let { src ->
                            for (j in 0 until src.length()) {
                                val t = src.optString(j)
                                if (t.startsWith("tracker:")) trackers += t.removePrefix("tracker:")
                            }
                        }
                        results += AddonStream(label, o.optString("name"), o.optString("title", o.optString("description")),
                            url, hash?.lowercase(), fileIdx, trackers)
                    }
                }.onFailure { errors += "$label (${it.message})" }
            }
            mainHandler.post { onDone(results, errors) }
        }
    }

    // endregion

    private fun openPlayerOverlay(item: ShowItem, onExit: () -> Unit = { renderShell() }) {
        openPlayer(item.title, item.shortEp(item.epCode), item.streamUrl, item, onExit = onExit)
    }

    /**
     * Real playback through Media3 ExoPlayer (progressive, HLS) with the stock controller,
     * plus intro-skip / next-episode overlays driven by the actual playback position.
     */
    private fun openPlayer(title: String, subtitle: String?, url: String?, item: ShowItem?, torrent: AddonStream? = null, onExit: () -> Unit) {
        resetTransientState()
        rerender = { }

        // Long read timeout: torrent-backed reads block until the needed pieces arrive.
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(90_000)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("CosmiStream-Android/$CURRENT_VERSION")
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, httpFactory)))
            .build()
        exo = player
        var currentUrl = url.orEmpty()
        if (url != null) {
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
        }
        player.playWhenReady = true

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val stage = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val playerView = PlayerView(this).apply {
            this.player = player
            useController = true
            setShowNextButton(false)
            setShowPreviousButton(false)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            keepScreenOn = true
        }
        stage.addView(playerView, FrameLayout.LayoutParams(MATCH, MATCH))

        val topBar = hbox().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(170, 0, 0, 0), Color.TRANSPARENT))
        }
        val back = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(120, 0, 0, 0), 999)
            addView(icon(R.drawable.ic_back, 24, Color.WHITE), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = "Back"
        }
        clickable(back) { onExit() }
        topBar.addView(back, lp(dp(46), dp(46)))
        val titleCol = vbox().apply { setPadding(dp(14), 0, 0, 0) }
        titleCol.addView(text(title, 18f, Color.WHITE, tfBold).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        subtitle?.let { titleCol.addView(text(it, 13.5f, withAlpha(Color.WHITE, 190), tfMedium).apply { setPadding(0, dp(3), 0, 0) }) }
        topBar.addView(titleCol, lp(0, WRAP) { weight = 1f })
        stage.addView(topBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> topBar.visibility = v })

        // Error overlay
        val errorBox = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Color.argb(220, 20, 20, 24), 20)
            setPadding(dp(24), dp(20), dp(24), dp(20))
            visibility = View.GONE
        }
        val errorText = text("", 15f, Color.WHITE, tfMedium).apply { gravity = Gravity.CENTER }
        errorBox.addView(text("Can't play this stream", 18f, Color.WHITE, tfBold).apply { setPadding(0, 0, 0, dp(8)) })
        errorBox.addView(errorText)
        // Re-runs the whole torrent attempt (metadata, engine, local server); set below for torrent streams.
        var startTorrent: (() -> Unit)? = null
        errorBox.addView(pill("Retry", primary = true) {
            errorBox.visibility = View.GONE
            val restartTorrent = startTorrent
            if (restartTorrent != null) {
                restartTorrent()
            } else {
                if (url != null) player.setMediaItem(MediaItem.fromUri(url))
                player.prepare()
                player.play()
            }
        }, lp(WRAP, WRAP) { topMargin = dp(16) })
        stage.addView(errorBox, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER).apply { setMargins(dp(24), 0, dp(24), 0) })
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorText.text = "${error.errorCodeName.removePrefix("ERROR_CODE_").replace('_', ' ').lowercase()}\n$currentUrl"
                errorBox.visibility = View.VISIBLE
            }
        })

        if (torrent?.infoHash != null) {
            val status = vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = rounded(Color.argb(200, 12, 12, 16), 20)
                setPadding(dp(24), dp(18), dp(24), dp(18))
            }
            val statusTitle = text("Connecting…", 17f, Color.WHITE, tfBold)
            val statusLine = text("", 13.5f, withAlpha(Color.WHITE, 200), tfMedium).apply { setPadding(0, dp(6), 0, 0) }
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 60))
            }
            status.addView(statusTitle)
            status.addView(statusLine)
            status.addView(bar, lp(dp(220), dp(4)) { topMargin = dp(12) })
            stage.addView(status, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            val infoHash: String = torrent.infoHash
            startTorrent = {
                torrentStreamer?.let { old -> torrentStreamer = null; onTorrentThread { old.shutdown() } }
                player.stop()
                player.clearMediaItems()
                statusTitle.text = "Connecting…"
                statusLine.text = ""
                bar.progress = 0
                status.visibility = View.VISIBLE
                val streamer = TorrentStreamer(cacheDir).also { torrentStreamer = it }
                val callbacks = object : TorrentStreamer.Callbacks {
                    override fun onStatus(st: TorrentStreamer.Status) = mainHandler.post {
                        if (streamer !== torrentStreamer) return@post
                        if (st.stage == "Streaming") {
                            status.visibility = View.GONE
                        } else {
                            statusTitle.text = st.stage
                            statusLine.text = "${st.peers} peers · ${formatRate(st.downloadBytesPerSec)} · ${st.bufferedPercent}%"
                            bar.progress = st.bufferedPercent
                        }
                    }.let { }
                    override fun onReady(url: String, fileName: String) = mainHandler.post {
                        if (streamer !== torrentStreamer) return@post
                        currentUrl = fileName
                        player.setMediaItem(MediaItem.fromUri(url))
                        player.prepare()
                    }.let { }
                    override fun onError(message: String) = mainHandler.post {
                        if (streamer !== torrentStreamer) return@post
                        status.visibility = View.GONE
                        errorText.text = message
                        errorBox.visibility = View.VISIBLE
                    }.let { }
                }
                onTorrentThread { streamer.start(infoHash, torrent.fileIdx, title, torrent.trackers, callbacks) }
            }
            startTorrent?.invoke()
        }

        if (item != null) {
            val introMode = runCatching {
                SkipBehavior.valueOf(prefs.getString("skip_intro", "PROMPT") ?: "PROMPT")
            }.getOrDefault(SkipBehavior.PROMPT)
            val skipCtrl = SkipController(SkipPreferences(intro = introMode))
            val nextCtrl = NextEpisodeController(
                NextEpisodeConfig(autoPlayEnabled = prefs.getBoolean("next_autoplay", true), countdownSeconds = 10)
            )
            nextCtrl.setNextEpisode(item.nextEpCode?.let { EpisodeRef(MediaId(imdb = item.id), item.title, 1, 3, item.nextEpTitle) })
            var segmentsLoaded = false

            val dock = vbox().apply {
                gravity = Gravity.END
                setPadding(dp(20), 0, dp(24), dp(96))
            }
            val skipPill = hbox().apply {
                background = interactiveBg(accentColor(), 14)
                setPadding(dp(20), dp(12), dp(16), dp(12))
                visibility = View.GONE
                isFocusable = true
                isClickable = true
            }
            val skipLabel = text("Skip Intro", 16f, onAccentColor(), tfBold)
            skipPill.addView(skipLabel)
            skipPill.addView(icon(R.drawable.ic_skip_next, 22, onAccentColor()), lp(dp(22), dp(22)) { marginStart = dp(6) })
            dock.addView(skipPill, lp(WRAP, WRAP))

            val upNextCard = vbox().apply {
                background = rounded(withAlpha(surfaceColor(), 240), 22)
                setPadding(dp(18), dp(16), dp(18), dp(16))
                visibility = View.GONE
            }
            val upNextTitle = text("", 16f, textColor(), tfBold)
            val upNextSub = text("", 13.5f, accentColor(), tfMedium).apply { setPadding(0, dp(4), 0, dp(12)) }
            val upNextBtns = hbox()
            upNextBtns.addView(pill("Cancel", primary = false) { nextCtrl.cancel(); upNextCard.visibility = View.GONE })
            upNextBtns.addView(pill("Play next", primary = true) {
                Toast.makeText(this, "Starting ${item.nextEpCode} · ${item.nextEpTitle}", Toast.LENGTH_SHORT).show()
                player.seekTo(0)
                nextCtrl.cancel()
                upNextCard.visibility = View.GONE
            }, lp(WRAP, WRAP) { marginStart = dp(10) })
            upNextCard.addView(text("NEXT EPISODE", 12f, mutedColor(), tfBold).apply { letterSpacing = 0.1f; setPadding(0, 0, 0, dp(4)) })
            upNextCard.addView(upNextTitle)
            upNextCard.addView(upNextSub)
            upNextCard.addView(upNextBtns)
            dock.addView(upNextCard, lp(dp(300), WRAP) { topMargin = dp(12) })
            stage.addView(dock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

            val tick = object : Runnable {
                override fun run() {
                    val dur = player.duration
                    val pos = player.currentPosition
                    if (!segmentsLoaded && dur != C.TIME_UNSET && dur > 60_000L) {
                        // Demo catalog segment data; real titles get IntroDB / chapter segments from :core.
                        skipCtrl.load(listOf(
                            SkipSegment(SkipSegmentType.INTRO, 10_000L, 38_000L, "introdb"),
                            SkipSegment(SkipSegmentType.CREDITS, dur - 20_000L, dur, "introdb")
                        ))
                        segmentsLoaded = true
                    }
                    if (segmentsLoaded) {
                        when (val st = skipCtrl.evaluate(pos)) {
                            is SkipOverlayState.AutoSkip -> {
                                player.seekTo(st.targetMs)
                                skipPill.visibility = View.GONE
                            }
                            is SkipOverlayState.Prompt -> {
                                skipLabel.text = st.label
                                skipPill.setOnClickListener {
                                    skipCtrl.markSkipped(st.segment)
                                    player.seekTo(st.segment.endMs)
                                    skipPill.visibility = View.GONE
                                }
                                skipPill.visibility = View.VISIBLE
                            }
                            SkipOverlayState.Hidden -> skipPill.visibility = View.GONE
                        }
                        when (val n = nextCtrl.evaluate(pos, dur, skipCtrl.creditsStartMs(), pos)) {
                            is NextEpisodeOverlayState.UpNext -> {
                                upNextTitle.text = n.next.displayTitle()
                                upNextSub.text = n.secondsRemaining?.let { "Playing in ${it}s" } ?: "Ready"
                                upNextCard.visibility = View.VISIBLE
                                skipPill.visibility = View.GONE
                            }
                            is NextEpisodeOverlayState.TriggerPlay -> {
                                Toast.makeText(this@CosmiStreamActivity, "Playing ${n.next.displayTitle()}", Toast.LENGTH_SHORT).show()
                                nextCtrl.cancel()
                                upNextCard.visibility = View.GONE
                                player.seekTo(0)
                            }
                            NextEpisodeOverlayState.Hidden -> upNextCard.visibility = View.GONE
                        }
                    }
                    mainHandler.postDelayed(this, 500L)
                }
            }
            playerTickRunnable = tick
            mainHandler.post(tick)
        }

        playerExit = onExit
        backAction = { onExit() }
        rootContainer.removeAllViews()
        rootContainer.addView(stage)
        playerView.requestFocus()
    }

    private fun formatRate(bytesPerSec: Int): String = when {
        bytesPerSec >= 1_000_000 -> "%.1f MB/s".format(bytesPerSec / 1_000_000f)
        bytesPerSec >= 1_000 -> "${bytesPerSec / 1_000} KB/s"
        else -> "$bytesPerSec B/s"
    }

    private fun confirmTorrentNotice(onAccept: () -> Unit) {
        if (prefs.getBoolean("torrent_notice_ack", false)) { onAccept(); return }
        AlertDialog.Builder(this)
            .setTitle("Torrent streaming")
            .setMessage("This stream comes from a torrent. While it plays, your device downloads from and uploads to other peers, " +
                "and your IP address is visible to them. You're responsible for making sure you're allowed to watch it.")
            .setPositiveButton("Continue") { _, _ -> onAccept() }
            .setNeutralButton("Don't show again") { _, _ ->
                prefs.edit().putBoolean("torrent_notice_ack", true).apply()
                onAccept()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun releasePlayer() {
        torrentStreamer?.let { s -> torrentStreamer = null; onTorrentThread { s.shutdown() } }
        val p = exo ?: return
        p.release()
        exo = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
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
                    // Releases ship per-ABI split APKs plus a universal one; prefer the universal APK.
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name")
                        val dl = a.optString("browser_download_url")
                        if (name.endsWith(".apk", ignoreCase = true) && dl.startsWith("https://")) {
                            if (apkUrl == null) apkUrl = dl
                            if (name.contains("universal", ignoreCase = true)) {
                                apkUrl = dl
                                break
                            }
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
        private const val PAGE_PROFILE = "Profile"
        private const val PAGE_THEME = "Theme"
        private const val PAGE_SOURCES = "Sources & add-ons"
        private const val PAGE_METADATA = "Metadata"
        private const val PAGE_PLAYER = "Player"
        private const val PAGE_SYNC = "Sync & ratings"
        private const val PAGE_UPDATES = "Updates"
        private const val PAGE_DATA = "Startup & data"
        private const val AVATAR_PX = 256
        private const val SAMPLE_SINTEL = "https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4"
        private const val SAMPLE_TEARS = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8"
        private const val SAMPLE_BUNNY = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
        private const val SAMPLE_BIPBOP = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
        private const val SAMPLE_LIVE = "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8"
        private const val PRESET_PLAYLIST = "https://iptv-org.github.io/iptv/categories/science.m3u"
        private const val CURRENT_VERSION = "0.1.0-alpha"
        private const val HERO_ROTATE_MS = 8_000L
        private const val RELEASES_API_URL =
            "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases/latest"
        private const val RELEASES_PAGE_URL =
            "https://codefloe.com/BarisBayraktar/CosmiStream/releases"
    }
}
