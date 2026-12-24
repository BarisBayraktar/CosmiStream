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
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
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
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.cosmistream.android.ArtView.Companion.blend
import app.cosmistream.android.ArtView.Companion.withAlpha
import app.cosmistream.metadata.MetadataProvider
import app.cosmistream.model.MediaId
import app.cosmistream.playback.ChapterSkipExtractor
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
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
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
        /** "Movie" or "Series". */
        val type: String,
        val year: Int,
        /** IMDb rating ("8.4"), or "" when unknown. */
        val rating: String,
        val genre: String,
        val synopsis: String,
        /** "1h 54m" / "42m", or "" when unknown. */
        val duration: String = "",
        val quality: String = "",
        val language: String = "",
        val releaseInfo: String = if (year > 0) year.toString() else "",
        val genres: List<String> = if (genre.isBlank()) emptyList() else listOf(genre),
        val cast: List<String> = emptyList(),
        val poster: String? = null,
        val background: String? = null,
        /** Real episodes from Cinemeta meta (series only); empty until [metaLoaded]. */
        val videos: List<CinemetaVideo> = emptyList(),
        /** True once the full Cinemeta meta (description, cast, episodes) has been merged in. */
        val metaLoaded: Boolean = false,
        /** False for stubs built from a bare id (old library entry, deep link) whose movie/series type is unknown. */
        val typeKnown: Boolean = true,
        /** Episode to resume / play ("S01E02"); per-entry state, never stored in [knownItems]. */
        val epCode: String? = null,
        val epTitle: String? = null,
        val nextEpCode: String? = null,
        val nextEpTitle: String? = null,
        val progress: Int = 0,
        val artTopHex: String = artPalette(id).first,
        val artBottomHex: String = artPalette(id).second,
        /** Openly licensed sample stream; only set for the built-in offline samples. */
        val streamUrl: String? = null,
        /** Release instant (ISO) from the full Cinemeta meta; for movies it decides "Notify me" vs "Follow". */
        val released: String? = null,
        /** YouTube trailers/clips from Cinemeta meta. */
        val trailers: List<CinemetaTrailer> = emptyList()
    ) {
        val isSeries: Boolean get() = type.equals("Series", ignoreCase = true)
        val isSample: Boolean get() = streamUrl != null
        /** Stremio content type used by Cinemeta and stream add-ons. */
        val stremioType: String get() = if (isSeries) "series" else "movie"
        val hasImdbId: Boolean get() = id.length > 2 && id.startsWith("tt") && id.substring(2).all { it.isDigit() }
        val seed: Int get() = id.hashCode()
    }

    /** A continue-watching entry (persisted as JSON under "watch_progress"). */
    private data class WatchRecord(
        val id: String,
        /** Stremio type: "movie" / "series". */
        val type: String,
        val title: String,
        val poster: String?,
        val background: String?,
        val season: Int,
        val episode: Int,
        val epTitle: String?,
        val positionMs: Long,
        val durationMs: Long,
        val updated: Long
    ) {
        val percent: Int get() = if (durationMs > 0) (positionMs * 100 / durationMs).toInt().coerceIn(0, 100) else 0
        val epCode: String? get() = if (season > 0 && episode > 0) episodeCode(season, episode) else null
        val minutesLeft: Int get() = ((durationMs - positionMs) / 60_000L).toInt().coerceAtLeast(1)
    }

    private data class AddonRow(
        val id: String,
        val name: String,
        val description: String,
        val types: String,
        val tags: List<String>,
        val protected: Boolean
    )

    /**
     * Offline fallback: Blender open movies with openly licensed sample streams. Shown only when Cinemeta
     * can't be reached. Titles without a known IMDb id use local "blender:" ids (no add-on lookups for them).
     */
    private val sampleCatalog = listOf(
        ShowItem("tt1727587", "Sintel", "Movie", 2010, "", "Fantasy",
            "A lone wanderer crosses frozen realms searching for the dragon she once rescued.",
            duration = "14m", quality = "Sample", language = "EN", artTopHex = "#7A2B45", artBottomHex = "#12162A", streamUrl = SAMPLE_SINTEL),
        ShowItem("tt2285752", "Tears of Steel", "Movie", 2012, "", "Sci-Fi",
            "Scientists race to rewrite a crucial memory inside a neon-drenched Amsterdam.",
            duration = "12m", quality = "Sample", language = "EN", artTopHex = "#1A4A70", artBottomHex = "#0D1222", streamUrl = SAMPLE_TEARS),
        ShowItem("tt4957236", "Cosmos Laundromat", "Movie", 2015, "", "Sci-Fi",
            "A strange traveler offers a chance to live any life across infinite worlds.",
            duration = "12m", quality = "Sample", language = "EN", artTopHex = "#3A3488", artBottomHex = "#101428", streamUrl = SAMPLE_BUNNY),
        ShowItem("blender:spring", "Spring", "Movie", 2019, "", "Animation",
            "A shepherdess and her hound confront ancient spirits above the mist.",
            duration = "8m", quality = "Sample", language = "EN", artTopHex = "#24635A", artBottomHex = "#0F1822", streamUrl = SAMPLE_BIPBOP),
        ShowItem("blender:charge", "Charge", "Movie", 2022, "", "Action",
            "An intruder outsmarts autonomous guardians inside a heavily guarded power plant.",
            duration = "4m", quality = "Sample", language = "EN", artTopHex = "#7A4A1C", artBottomHex = "#131524", streamUrl = SAMPLE_BIPBOP),
        ShowItem("tt0807840", "Elephants Dream", "Movie", 2006, "", "Sci-Fi",
            "Two explorers navigate the impossible gears and surreal corridors of an endless living machine.",
            duration = "11m", quality = "Sample", language = "EN", artTopHex = "#4A3F7A", artBottomHex = "#0E1120", streamUrl = SAMPLE_TEARS),
        ShowItem("tt1254207", "Big Buck Bunny", "Movie", 2008, "", "Animation",
            "A peaceful woodland morning turns into an inventive chain of slapstick contraptions.",
            duration = "10m", quality = "Sample", language = "EN", artTopHex = "#2F6B3F", artBottomHex = "#0E181C", streamUrl = SAMPLE_BUNNY),
        ShowItem("blender:wing-it", "Wing It!", "Movie", 2023, "", "Comedy",
            "An ambitious inventor and a chaotic feline co-pilot attempt to launch a handmade rocket.",
            duration = "4m", quality = "Sample", language = "EN", artTopHex = "#74407A", artBottomHex = "#121324", streamUrl = SAMPLE_BIPBOP)
    )

    private val builtInAddons = listOf(
        AddonRow("core.introdb", "IntroDB Skip Segments", "Intro, recap & credits timestamps with chapter fallback.", "movie / series", listOf("Official", "Protected"), true),
        AddonRow("core.stremio", "Stremio HTTP Protocol", "Data-only catalog, metadata, stream & subtitle bridge.", "movie / series", listOf("Official", "Protected"), true),
        AddonRow("community.cinemeta", "Cinemeta", "The official add-on for movie and series catalogs.", "movie / series", listOf("Official"), false),
        AddonRow("community.opensubs", "OpenSubtitles v3", "Multi-language subtitles for movies and TV shows.", "series / movie / other", listOf("Official"), false),
        AddonRow("community.watchhub", "WatchHub", "Find where to stream your favourite movies and shows.", "movie / series", listOf("Community"), false)
    )

    private data class Channel(
        val name: String,
        val group: String,
        val url: String,
        val tvgId: String? = null,
        val tvgName: String? = null,
        val logo: String? = null,
        val userAgent: String? = null,
        val referrer: String? = null
    )

    private data class AddonStream(
        val addon: String, val name: String, val title: String,
        val url: String?, val infoHash: String?, val fileIdx: Int?, val trackers: List<String>
    )

    private val builtInChannels = listOf(
        Channel("Live HLS Test", "Test stream", SAMPLE_LIVE)
    )
    private var playlistChannels: List<Channel> = emptyList()
    private var playlistStatus: String? = null
    /** Stream URL of the channel a Live TV launcher tile asked to tune, until the playlist that has it is loaded. */
    private var pendingLiveTune: String? = null
    private var playlistLoadedFrom: String? = null
    private var liveEpgGuide: XmltvEpg.Guide = XmltvEpg.Guide.EMPTY
    private var liveEpgStatus: String? = null
    private var liveEpgLoadedFrom: String? = null
    private var liveViewGuide: Boolean = false
    private var liveSearchQuery: String = ""
    private var liveGroupFilter: String = "All"

    private enum class Tab { HOME, EXPLORE, LIVE_TV, LIBRARY, SETTINGS }

    private val executor = Executors.newSingleThreadExecutor()
    /**
     * Serialises torrent engine start/shutdown (so an old stream's cleanup can't delete the next stream's
     * cache dir) and is only shutdown() — never shutdownNow() — on destroy, so queued teardown still runs.
     */
    private val torrentExecutor = Executors.newSingleThreadExecutor()
    /** Cinemeta catalog / search / meta requests (kept apart from slow add-on stream lookups on [executor]). */
    private val netExecutor = Executors.newFixedThreadPool(3)
    /** Bounded pool for Kodi stream resolution dialogs (never starves [netExecutor]). */
    private val kodiResolveExecutor = Executors.newFixedThreadPool(2)
    /** Bounded pool for Details CloudStream & Kodi background searches (cancellable on episode switch/exit). */
    private val pluginSearchExecutor = Executors.newFixedThreadPool(3)
    private val activeSearchFutures = java.util.Collections.synchronizedList(ArrayList<Future<*>>())
    /** Poster / backdrop downloads and decoding. */
    private val imageExecutor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val images by lazy { ImageLoader(imageExecutor, mainHandler, USER_AGENT) }
    private val prefs: android.content.SharedPreferences by lazy { SplitPrefs.open(this) }

    private var activeTab = Tab.HOME
    private var settingsPage: String? = null
    private var activeProfile = "Default"
    private var profiles = mutableListOf("Default")
    private var heroIndex = 0
    private var searchQuery = ""
    private var discoverType = "All"
    private var discoverSort = "Popular"
    private var discoverGenre = "All"
    private var libraryScope = "All"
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
        handlePickedAvatar(uri)
    }

    private fun handlePickedAvatar(uri: Uri?) {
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

    private fun filePickerColors(): AndroidFilePicker.Colors = AndroidFilePicker.Colors(
        bg = bgColor(),
        surface = surfaceColor(),
        accent = accentColor(),
        onAccent = onAccentColor(),
        text = textColor(),
        muted = mutedColor(),
        outline = outlineColor()
    )

    private fun launchPhotoPicker() {
        val openBuiltIn = {
            AndroidFilePicker.showOpenFile(this, AppI18n.t("Choose photo"), arrayOf("image/*"), filePickerColors()) { uri ->
                handlePickedAvatar(uri)
            }
        }
        if (!AndroidFilePicker.hasSystemGetContent(this, "image/*")) {
            openBuiltIn()
            return
        }
        try {
            pickPhoto.launch("image/*")
        } catch (_: Exception) {
            openBuiltIn()
        }
    }
    /** Runs after the Android 13+ notification permission prompt (granted or not). */
    private var onNotifyPermission: ((Boolean) -> Unit)? = null
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val cb = onNotifyPermission
        onNotifyPermission = null
        if (!granted) {
            Toast.makeText(this, "Notifications are blocked. Allow them in Android settings to get release alerts.", Toast.LENGTH_LONG).show()
        }
        cb?.invoke(granted)
        refreshNotifyPage()
    }
    /** Storage Access Framework picker (videos, subtitles); [onDocumentPicked] is set right before launching. */
    private var onDocumentPicked: ((Uri?) -> Unit)? = null
    /** A system picker covers the activity: onStop must not tear the player down meanwhile. */
    private var pickingDocument = false
    // region Just Player (github.com/moneytoo/Player): external player with MX-style result (position / duration)
    /** The title being played in Just Player (for its resume position), its header relay, and what to do after. */
    private var justPlayerItem: ShowItem? = null
    /** Name / title of the stream row being started (read once by openPlayer): Dolby Vision / HDR10+ routing. */
    private var pendingStreamText: String? = null
    private var justPlayerRelay: CastRelay? = null
    private var justPlayerDone: (() -> Unit)? = null
    private val justPlayerResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val item = justPlayerItem
        justPlayerItem = null
        justPlayerRelay?.let { r -> Thread({ runCatching { r.stop() } }, "cosmistream-jp-relay").apply { isDaemon = true; start() } }
        justPlayerRelay = null
        val data = res.data
        if (item != null && data != null) {
            val dur = data.getIntExtra("duration", -1).toLong()
            val pos = data.getIntExtra("position", -1).toLong()
            if (data.getStringExtra("end_by") == "playback_completion") {
                val ep = parseEp(item.epCode)
                setWatchedState(item, ep?.first ?: 0, ep?.second ?: 0, true)
                watchRecords.removeAll { it.id == item.id }
                saveWatchRecords()
            } else if (pos >= 0L && dur > 0L) {
                recordProgress(item, pos, dur)
            }
        }
        val done = justPlayerDone
        justPlayerDone = null
        done?.invoke()
    }
    // endregion

    private val pickDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickingDocument = false
        val cb = onDocumentPicked
        onDocumentPicked = null
        cb?.invoke(uri)
    }
    private var onBackupCreatePicked: ((Uri?) -> Unit)? = null
    private val createBackupDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        pickingDocument = false
        val cb = onBackupCreatePicked
        onBackupCreatePicked = null
        cb?.invoke(uri)
    }
    /** Opened local files / links with their resume position (persisted as "recent_files"). */
    private var recentFiles: List<RecentFile> = emptyList()
    private val downloadsListener: () -> Unit = { downloadsRefresh?.invoke() }
    /** Updates the Downloads screen in place while it is shown. */
    private var downloadsRefresh: (() -> Unit)? = null
    // Settings -> Notifications (main thread only)
    private val notifierPrefs by lazy { ReleaseNotifications.notifierPrefs(this) }
    private val notifierPrefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ReleaseNotifications.KEY_STATUS_REV) mainHandler.post {
            // Fresh status from the push service / worker replaces the last Connect / test message.
            if (!notifyFormBusy) notifyFormStatus = null
            refreshNotifyPage()
        }
    }
    private var notifySection: LinearLayout? = null
    private var notifyFormServer = ""
    private var notifyFormToken = ""
    private var notifyFormBusy = false
    private var notifyFormRequest = 0
    /** Connect / test feedback shown on the Notifications page (else the notifier status). */
    private var notifyFormStatus: Pair<String, Boolean>? = null
    private var activeTheme: AppTheme = AppTheme.BUILT_IN.first()
    private var customThemes = mutableListOf<AppTheme>()
    private var customWebSources = mutableListOf<WebSource>()
    private var libraryIds = mutableSetOf<String>()
    private var watchedIds = mutableSetOf<String>()
    private var installedAddons = mutableSetOf("core.introdb", "core.stremio", "community.cinemeta")
    private val addonNameCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Remembers an add-on's manifest name (keyed by normalized manifest URL) so its streams group under one source. */
    private fun rememberAddonName(manifestUrl: String, name: String?) {
        val n = name?.trim()?.takeIf { it.isNotEmpty() && it != "null" }?.take(24) ?: return
        val key = AddonMarketplace.normalizeManifestUrl(manifestUrl) ?: manifestUrl
        if (addonNameCache[key] == n) return
        addonNameCache[key] = n
        val snapshot = addonNameCache.entries.map { it.key + "\t" + it.value }.toSet()
        prefs.edit().putStringSet("addon_name_cache", snapshot).apply()
    }
    private val addonProvidesStreamsCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Canonical display name for a Stremio add-on source (ensures Torrentio always groups as "Torrentio"). */
    private fun canonicalAddonSourceName(manifestUrlOrHost: String, streamFirstLine: String? = null): String {
        val raw = manifestUrlOrHost.trim()
        val first = streamFirstLine?.trim().orEmpty()
        if (raw.contains("torrentio", ignoreCase = true) || first.contains("torrentio", ignoreCase = true)) {
            return "Torrentio"
        }
        if (raw.isNotEmpty() && !raw.contains("://") && !raw.contains('.') && !raw.contains('/')) {
            return raw.take(24)
        }
        val host = runCatching { Uri.parse(raw).host }.getOrNull()
            ?: raw.substringBefore('/').substringBefore('?')
        (addonNameCache[raw] ?: AddonMarketplace.normalizeManifestUrl(raw)?.let { addonNameCache[it] })
            ?.takeIf { it.isNotBlank() }?.let { cached ->
            return if (cached.contains("torrentio", ignoreCase = true)) "Torrentio" else cached
        }
        val strippedFirst = first
            .replace(Regex("""^\[[^\]]+]\s*"""), "")
            .replace(Regex("""^[⚡🔥⭐★●•]+\s*"""), "")
            .trim()
        if (strippedFirst.isNotEmpty() && !STREAM_RES_REGEX.containsMatchIn(strippedFirst)) {
            return strippedFirst.take(20)
        }
        val hostParts = host.split('.').filter { it.isNotBlank() && it.lowercase(Locale.ROOT) !in setOf("www", "api", "addon", "addons", "stremio") }
        val baseHost = hostParts.firstOrNull() ?: host.substringBefore('.')
        return baseHost.replaceFirstChar { it.uppercase() }.ifBlank { "Add-on" }.take(20)
    }

    private var customAddonUrls = mutableSetOf<String>()
    private var addonHomeRows: List<Pair<String, List<ShowItem>>> = emptyList()
    private var addonHomeSection: LinearLayout? = null
    private var addonHomeGen = 0
    private var settingsSearchQuery: String = ""
    private var marketEntries: List<AddonMarketplace.Entry>? = null
    private var marketError: String? = null
    private var marketLoading: Boolean = false
    private var marketQuery: String = ""
    private var marketTypeFilter: String = "All"
    private var marketLimit: Int = 40
    private var latestVersion: String? = null
    private var latestApkUrl: String? = null
    /** SHA256SUMS / SHA256SUMS.sig of the latest release (the APK's checksum and its Ed25519 signature). */
    private var latestSumsUrl: String? = null
    private var latestSumsSigUrl: String? = null
    private var latestReleaseUrl: String = RELEASES_PAGE_URL
    private var deepLinkNotice: String? = null
    private var playerTickRunnable: Runnable? = null
    private var mpvPlayer: MpvPlayer? = null
    private var watchTogether: WatchTogetherClient? = null
    /** Key routing for the open player (D-pad seek / play-pause while its controls are hidden). */
    private var playerKeyHandler: ((KeyEvent) -> Boolean)? = null
    private var playerHideRunnable: Runnable? = null
    /** Hides / restores the open player's chrome when the activity enters / leaves Picture-in-Picture. */
    private var playerPipChanged: ((Boolean) -> Unit)? = null
    /** Play / pause from the PiP window's action button. */
    private var pipReceiver: android.content.BroadcastReceiver? = null
    /** Set right before starting another activity (external player, cast settings) so leaving doesn't enter PiP. */
    private var suppressAutoPip = false
    /** Set before handing the stream to another app / system screen: onStop then keeps the (paused) player. */
    private var keepPlayerOnStop = false
    /** Active cast (Chromecast / FCast) of the open player's stream, and the LAN relay feeding it. */
    private var castSession: CastSession? = null
    private var castRelay: CastRelay? = null
    private var torrentStreamer: TorrentStreamer? = null
    /** Exit action of the currently open player; used to leave the player when the app is backgrounded. */
    private var playerExit: (() -> Unit)? = null
    private var heroRotateRunnable: Runnable? = null
    private var heroItems: List<ShowItem> = emptyList()
    private var tvHeroViews: HeroViews? = null
    private var tvHeroPreviewItem: ShowItem? = null
    private var tvHeroPreviewRunnable: Runnable? = null

    // Cinemeta catalog state (main thread only)
    private enum class CatalogState { LOADING, READY, FAILED }
    private var catalogState = CatalogState.LOADING
    private var catalogError: String? = null
    private var catalogRequest = 0
    private var topMovies: List<ShowItem> = emptyList()
    private var topSeries: List<ShowItem> = emptyList()
    /** Every title seen so far by id (samples, catalogs, search, meta, persisted cache) so bare ids still resolve. */
    private val knownItems = HashMap<String, ShowItem>()
    private val metaInFlight = HashMap<String, MutableList<(ShowItem?, String?) -> Unit>>()
    private val searchCache = LinkedHashMap<String, List<ShowItem>>()
    private val searchErrors = HashMap<String, String>()
    private var searchRunnable: Runnable? = null
    private val libraryRefresh = Runnable { if (screenTag == TAG_SHELL && activeTab == Tab.LIBRARY) renderShell() }
    /** Add-on stream results by "type|videoId|manifests" with the time they were fetched. */
    private val streamCache = HashMap<String, Triple<Long, List<AddonStream>, List<String>>>()
    private var watchRecords = mutableListOf<WatchRecord>()
    /** Saves the open player's position into [watchRecords]; invoked once when the player is released. */
    private var progressRecorder: (() -> Unit)? = null
    private var detailsSerial = 0

    // Jellyfin (main thread only, except the executors)
    private val jfPrefs by lazy { getSharedPreferences("cosmistream_jellyfin", MODE_PRIVATE) }
    /** Signed-in client, or null when no server is connected. */
    private var jellyfin: JellyfinClient? = null
    /** Jellyfin browse requests (kept apart from Cinemeta so a slow LAN server doesn't block catalogs). */
    private val jfExecutor = Executors.newFixedThreadPool(3)
    /** Playback reports, in order; only shutdown() on destroy so the final "stopped" report still goes out. */
    private val jfReportExecutor = Executors.newSingleThreadExecutor()
    /** Last "stopped" report; browse requests wait for it so they see the updated watch state. */
    @Volatile private var jfPendingReport: Future<*>? = null
    private enum class JfState { IDLE, LOADING, READY, FAILED }
    private var jfHomeState = JfState.IDLE
    private var jfHomeError: String? = null
    private var jfAuthExpired = false
    private var jfHomeRequest = 0
    /** Set after playback so Home re-fetches resume / next up the next time it is shown. */
    private var jfHomeStale = false
    private var jfResume: List<JfItem> = emptyList()
    private var jfNextUp: List<JfItem> = emptyList()
    private var jfViews: List<JfItem> = emptyList()
    private var jfLatest: Map<String, List<JfItem>> = emptyMap()
    private var jfHomeSection: LinearLayout? = null
    private var jfLibSection: LinearLayout? = null
    private class JfLibCache(val viewId: String, val client: JellyfinClient) {
        val items = ArrayList<JfItem>()
        var total = -1
        var focusId: String? = null
    }
    private var jfLibCache: JfLibCache? = null
    /** Pages of the music / photo / book grids, per screen (kept while drilling into folders and back). */
    private val jfGridCaches = HashMap<String, JfLibCache>()
    private var jfMusicArtists = false
    // Explore: Jellyfin search results per query (debounced like the Cinemeta search).
    private val jfSearchCache = LinkedHashMap<String, List<JfItem>>()
    private val jfSearchErrors = HashMap<String, String>()
    private var jfSearchRunnable: Runnable? = null
    private var jfSearchClient: JellyfinClient? = null
    private val jfSearchInFlight = HashSet<String>()
    // Settings form (kept across re-renders; the password only in memory until sign-in)
    private var jfFormUrl = ""
    private var jfFormUser = ""
    private var jfFormPassword = ""
    private var jfFormBusy = false
    private var jfFormRequest = 0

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
        AppI18n.init(this, prefs)
        applyTorrentProfileFromPrefs()
        syncTvWatchNext()
        // CloudStream plugins: Cloudflare checks open in a WebView on this activity; optional SNI split.
        app.cosmistream.android.cs.CfWebSolver.attach(this)
        app.cosmistream.android.cs.CsSniBypass.setEnabled(prefs.getBoolean(PREF_CS_SNI_SPLIT, true))
        recentFiles = RecentFiles.decode(prefs.getString("recent_files", null))
        Downloads.init(applicationContext)
        Downloads.addListener(downloadsListener)
        // Opened from "Open with", a link or a download notification (not when re-created after process death).
        val external = intent?.takeIf { savedInstanceState == null && isExternalIntent(it) }
        loadCatalogs()
        if (jellyfin != null) loadJellyfinHome()
        deepLinkNotice = parseMediaDeepLink(intent?.data)
        val detailsLink = DetailsLink.parse(intent?.data?.toString())
        val traktCallback = intent?.data?.toString()?.takeIf { savedInstanceState == null && TraktPkce.isCallback(it) }
        ReleaseNotifications.onAppStart(this)
        traktOnAppStart()
        notifierPrefs.registerOnSharedPreferenceChangeListener(notifierPrefsListener)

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

        val tvTabLink = parseTvTabDeepLink(intent?.data)
        val skipGate = deepLinkNotice != null || detailsLink != null || tvTabLink != null || external != null || traktCallback != null ||
            (prefs.getBoolean("remember_profile", false) && prefs.contains("active_profile"))
        if (tvTabLink != null) activeTab = tvTabLink
        pendingLiveTune = parseLiveChannelDeepLink(intent?.data)
        if (skipGate) renderShell() else renderProfileGate(fromShell = false)
        if (pendingLiveTune != null && !tryTunePendingLiveChannel() && playlistStatus != "Loading playlist…") pendingLiveTune = null
        // Opened from a release notification or Android TV launcher card: straight to that title.
        detailsLink?.let { openDetailsLink(it) }
        external?.let { handleExternalIntent(it) }
        traktCallback?.let { traktHandleCallback(it); intent.data = null }

        if (prefs.getBoolean("update_auto", true)) {
            checkForUpdates(interactive = false)
        }
        executor.execute {
            BackupManager.runAutoBackupIfDue(this, prefs, CURRENT_VERSION)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // A release notification or Android TV launcher channel tapped while the app is open.
        parseTvTabDeepLink(intent.data)?.let { tab ->
            activeTab = tab
            settingsPage = null
            pendingLiveTune = parseLiveChannelDeepLink(intent.data)
            renderShell()
            if (pendingLiveTune != null && !tryTunePendingLiveChannel() && playlistStatus != "Loading playlist…") pendingLiveTune = null
        }
        DetailsLink.parse(intent.data?.toString())?.let { openDetailsLink(it) }
        if (traktHandleCallback(intent.data?.toString())) intent.data = null
        if (isExternalIntent(intent)) handleExternalIntent(intent)
    }

    private fun parseTvTabDeepLink(uri: Uri?): Tab? {
        if (uri == null || !uri.scheme.equals("cosmistream", ignoreCase = true)) return null
        return when (uri.host?.lowercase()) {
            "home" -> Tab.HOME
            "library" -> Tab.LIBRARY
            "livetv" -> Tab.LIVE_TV
            "discover" -> Tab.EXPLORE
            else -> null
        }
    }

    /** Channel stream URL from a launcher tile link (cosmistream://livetv?url=…), else null. */
    private fun parseLiveChannelDeepLink(uri: Uri?): String? {
        if (uri == null || !uri.scheme.equals("cosmistream", ignoreCase = true)) return null
        if (!uri.host.equals("livetv", ignoreCase = true)) return null
        return runCatching { uri.getQueryParameter("url") }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Tunes the channel a Live TV launcher tile asked for, once it is in the loaded playlist (only channels of the
     * user's own playlist are played, never an arbitrary URL from the link). True when the player was opened.
     */
    private fun tryTunePendingLiveChannel(): Boolean {
        val want = pendingLiveTune ?: return false
        val list = playlistChannels.ifEmpty { builtInChannels }
        val idx = list.indexOfFirst { it.url == want }
        if (idx < 0) return false
        pendingLiveTune = null
        val entries = list.map { c ->
            LiveChannelEntry(c.name, c.group.ifBlank { "Live TV" }, c.url,
                StreamExtras(userAgent = c.userAgent ?: USER_AGENT, referrer = c.referrer))
        }
        val ch = list[idx]
        openPlayer(ch.name, entries[idx].group, ch.url, null, extras = entries[idx].extras,
            liveChannels = entries, liveIndex = idx) { renderShell() }
        return true
    }

    /**
     * [playItem] (an episode about to play) with its next episode from the Cinemeta list filled in, so the player's
     * Up Next card can offer it. [sel] is the playing (season, episode); movies / unknown episodes are unchanged.
     */
    private fun withNextEpisode(playItem: ShowItem, sel: Pair<Int, Int>?): ShowItem {
        if (!playItem.isSeries || sel == null) return playItem
        val (season, episode) = sel
        val next = playItem.videos
            .filter { (it.season > 0 || season == 0) && (it.season > season || (it.season == season && it.episode > episode)) }
            .minWithOrNull(compareBy<CinemetaVideo>({ it.season }, { it.episode })) ?: return playItem
        return playItem.copy(nextEpCode = episodeCode(next.season, next.episode), nextEpTitle = next.title.takeIf { it.isNotBlank() })
    }

    private fun openDetailsLink(link: DetailsLink) {
        val ep = if (link.season != null && link.episode != null) link.season to link.episode else null
        openDetailsView(itemForId(link.id, link.type), ep)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val prev = AppI18n.currentCode
        AppI18n.init(this, prefs)
        if (AppI18n.currentCode != prev && mpvPlayer == null) {
            rerender()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == AndroidFilePicker.REQ_STORAGE_PERMISSION) {
            AndroidFilePicker.notifyPermissionsResult()
        }
    }

    override fun onResume() {
        super.onResume()
        app.cosmistream.android.cs.CfWebSolver.attach(this)
        keepPlayerOnStop = false
        if (suppressAutoPip) {
            suppressAutoPip = false
            refreshPipParams()
        }
    }

    override fun onPause() {
        super.onPause()
        // In Picture-in-Picture the activity is paused but still on screen: keep playing.
        if (prefs.getBoolean("player_pause_minimize", true) && !inPipMode()) {
            mpvPlayer?.pause()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // API 31+ enters PiP on its own (setAutoEnterEnabled); older versions need the explicit call.
        if (Build.VERSION.SDK_INT in 26..30 && wantsAutoPip()) enterPlayerPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        playerPipChanged?.invoke(isInPictureInPictureMode)
    }

    override fun onStop() {
        super.onStop()
        // Don't keep leeching/seeding (or holding the decoder / Kodi proxy) in the background. Leave the player for its
        // exit screen (details / shell / live TV) so coming back shows a usable UI, not a dead player view.
        // Casting or an external player still reads this stream (relay / loopback torrent): keep it alive.
        if (!isChangingConfigurations && !pickingDocument && !keepPlayerOnStop && castSession == null) {
            KodiRuntime.stopActiveProxy()
            if (mpvPlayer != null || torrentStreamer != null) {
                val exit = playerExit
                playerExit = null
                stopPlayerTick()
                releasePlayer()
                exit?.invoke()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        app.cosmistream.android.cs.CfWebSolver.detach(this)
        pipReceiver?.let { r -> pipReceiver = null; runCatching { unregisterReceiver(r) } }
        stopCasting(sendStop = true)
        cancelActivePluginSearches()
        releasePlayer()
        stopPlayerTick()
        stopHeroRotation()
        searchRunnable?.let { mainHandler.removeCallbacks(it) }
        mainHandler.removeCallbacks(libraryRefresh)
        notifierPrefs.unregisterOnSharedPreferenceChangeListener(notifierPrefsListener)
        Downloads.removeListener(downloadsListener)
        executor.shutdownNow()
        netExecutor.shutdownNow()
        kodiResolveExecutor.shutdownNow()
        pluginSearchExecutor.shutdownNow()
        imageExecutor.shutdownNow()
        jfExecutor.shutdownNow()
        // Lets the final Jellyfin "stopped" report finish.
        jfReportExecutor.shutdown()
        // Lets the queued torrent shutdown (session, HTTP server, cache) finish on its own thread.
        onTorrentThread { TorrentStreamer.stopSessionNow() }
        torrentExecutor.shutdown()
    }

    private fun cancelActivePluginSearches() {
        synchronized(activeSearchFutures) {
            for (f in activeSearchFutures) f.cancel(true)
            activeSearchFutures.clear()
        }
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
        if (!prefs.getBoolean("library_migrated_v2", false)) {
            // Older builds gave some built-in samples made-up IMDb ids; point saved entries at the fixed sample ids.
            // Runs once (on the old shared key, before the per-profile split copies it), so a real title that
            // happens to share one of those ids can be added later.
            val old = prefs.getStringSet("library_ids", null)?.toSet()
            val ed = prefs.edit().putBoolean("library_migrated_v2", true)
            if (old != null) {
                val migrated = old.map { LEGACY_SAMPLE_IDS[it] ?: it }.toSet()
                if (migrated != old) ed.putStringSet("library_ids", migrated)
            }
            ed.apply()
        }
        knownItems.clear()
        for (sample in sampleCatalog) knownItems[sample.id] = sample
        jfLoadSession()
        prefs.getStringSet("installed_addons", null)?.let { installedAddons = it.toMutableSet() }
        prefs.getStringSet("custom_addon_urls", null)?.let { customAddonUrls = it.toMutableSet() }
        prefs.getStringSet("addon_name_cache", null)?.forEach { row ->
            val k = row.substringBefore('\t')
            val v = row.substringAfter('\t', "")
            if (k.isNotBlank() && v.isNotBlank()) addonNameCache[k] = v
        }
        val savedProfiles = prefs.getStringSet("profiles", null)?.filter { it.isNotBlank() }?.sorted()
        if (!savedProfiles.isNullOrEmpty()) {
            profiles = savedProfiles.toMutableList()
        }
        activeProfile = prefs.getString("active_profile", profiles.first())?.takeIf { it in profiles } ?: profiles.first()
        // (Re)load this profile's Library / watch history; after a restore this also splits a pre-split backup.
        dataProfile = null
        ensureProfileData()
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
        ensureProfileData() // switching profile: load that profile's Library / watch history
    }

    /** The profile whose Library / watch history is in [libraryIds], [watchedIds] and [watchRecords]. */
    private var dataProfile: String? = null

    /** Pref key of [base] ("library_ids", ...) for the profile whose data is loaded. */
    private fun profileDataKey(base: String): String = ProfileData.key(base, dataProfile ?: activeProfile)

    /**
     * Each profile has its own Library and watch history. The first run of this version copies the old shared
     * keys to every existing profile (kept as a backup); profiles made later start empty.
     */
    private fun ensureProfileData() {
        if (activeProfile == dataProfile) return
        ProfileData.migrateIfNeeded(prefs, profiles)
        val old = dataProfile
        if (old != null && old in profiles) {
            // Every change is saved as it happens; write the old profile's sets once more before swapping them out.
            prefs.edit()
                .putStringSet(ProfileData.key("library_ids", old), libraryIds.toSet())
                .putStringSet(ProfileData.key("watched_ids", old), watchedIds.toSet())
                .apply()
        }
        dataProfile = activeProfile
        // Trakt / tracker sign-ins are per profile too, so a new profile doesn't sync another account into its Library.
        ProfileData.useAccountsOf(this, prefs, activeProfile)
        libraryIds = prefs.getStringSet(profileDataKey("library_ids"), null)?.toMutableSet() ?: mutableSetOf()
        watchedIds = prefs.getStringSet(profileDataKey("watched_ids"), null)?.toMutableSet() ?: mutableSetOf()
        loadItemCache()
        loadWatchRecords()
        if (old != null) {
            syncTvHomeChannels()
            syncTvWatchNext()
            ReleaseNotifications.followsChanged(this)
        }
    }

    private fun saveLibrary() {
        prefs.edit().putStringSet(profileDataKey("library_ids"), libraryIds.toSet()).apply()
        syncTvHomeChannels()
    }

    private fun saveWatchedIds() {
        prefs.edit().putStringSet(profileDataKey("watched_ids"), watchedIds.toSet()).apply()
    }

    private fun watchedKey(itemId: String, season: Int = 0, episode: Int = 0): String =
        if (season > 0 && episode > 0) "$itemId:$season:$episode" else itemId

    private fun isWatchedLocallyOrTrakt(item: ShowItem, season: Int = 0, episode: Int = 0): Boolean {
        if (watchedKey(item.id, season, episode) in watchedIds) return true
        val ref = if (season > 0 && episode > 0) traktRefOf(item, season, episode) else traktRefOf(item)
        if (ref != null) {
            if (traktSignedIn() && Trakt.watched(this).isWatched(ref)) return true
            if (Trackers.anyConnected(this) && Trackers.isWatched(this, ref)) return true
        }
        return false
    }

    private fun setWatchedState(item: ShowItem, season: Int = 0, episode: Int = 0, watched: Boolean) {
        val key = watchedKey(item.id, season, episode)
        if (watched) watchedIds.add(key) else watchedIds.remove(key)
        saveWatchedIds()
        val ref = if (season > 0 && episode > 0) traktRefOf(item, season, episode) else traktRefOf(item)
        if (ref != null) {
            if (traktSignedIn()) Trakt.setWatched(this, listOf(ref), watched)
            if (Trackers.anyConnected(this)) Trackers.setWatchedAll(this, listOf(ref), watched)
        }
    }

    private fun setSeasonWatchedState(item: ShowItem, season: Int, watched: Boolean) {
        val eps = item.videos.filter { it.season == season }
        if (eps.isEmpty()) return
        val refs = mutableListOf<MediaRef>()
        for (ep in eps) {
            val key = watchedKey(item.id, ep.season, ep.episode)
            if (watched) watchedIds.add(key) else watchedIds.remove(key)
            traktRefOf(item, ep.season, ep.episode)?.let { refs += it }
        }
        saveWatchedIds()
        if (refs.isNotEmpty()) {
            if (traktSignedIn()) Trakt.setWatched(this, refs, watched)
            if (Trackers.anyConnected(this)) Trackers.setWatchedAll(this, refs, watched)
        }
    }

    private fun episodeProgressFor(item: ShowItem, season: Int, episode: Int): Int {
        val rec = watchRecords.firstOrNull { it.id == item.id && it.season == season && it.episode == episode }
        return rec?.percent ?: 0
    }

    private fun toggleLibrary(item: ShowItem) {
        if (item.id in libraryIds) {
            libraryIds.remove(item.id)
        } else {
            libraryIds.add(item.id)
            if (item.id !in knownItems) knownItems[item.id] = stripEntryState(item)
        }
        saveLibrary()
        saveItemCache()
        traktLibraryChanged(item, item.id in libraryIds)
        // Library series are followed automatically.
        ReleaseNotifications.followsChanged(this)
    }

    /**
     * Small per-title cache (type, name, artwork) for library entries, so they render with a title and poster
     * offline and without a meta request. New key; "library_ids" keeps its old StringSet format.
     */
    private fun saveItemCache() {
        val obj = JSONObject()
        for (id in libraryIds) {
            val entry = knownItems[id] ?: continue
            if (entry.isSample || !entry.typeKnown) continue
            obj.put(id, JSONObject().apply {
                put("type", entry.stremioType)
                put("name", entry.title)
                put("year", entry.year)
                put("releaseInfo", entry.releaseInfo)
                put("rating", entry.rating)
                put("genre", entry.genre)
                entry.poster?.let { u -> put("poster", u) }
                entry.background?.let { u -> put("background", u) }
            })
        }
        prefs.edit().putString(profileDataKey("item_cache"), obj.toString()).apply()
    }

    private fun loadItemCache() {
        val raw = prefs.getString(profileDataKey("item_cache"), null) ?: return
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val keys = obj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            if (id in knownItems) continue
            val o = obj.optJSONObject(id) ?: continue
            val name = o.optString("name").takeIf { it.isNotBlank() } ?: continue
            val genre = o.optString("genre")
            knownItems[id] = ShowItem(
                id = id,
                title = name,
                type = if (o.optString("type") == "series") "Series" else "Movie",
                year = o.optInt("year", 0),
                rating = o.optString("rating"),
                genre = genre,
                synopsis = "",
                releaseInfo = o.optString("releaseInfo"),
                poster = o.optString("poster").takeIf { it.startsWith("http") },
                background = o.optString("background").takeIf { it.startsWith("http") }
            )
        }
    }

    private fun loadWatchRecords() {
        watchRecords.clear()
        val raw = prefs.getString(profileDataKey("watch_progress"), null) ?: return
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            watchRecords += WatchRecord(
                id = id,
                type = if (o.optString("type") == "series") "series" else "movie",
                title = o.optString("title").ifBlank { id },
                poster = o.optString("poster").takeIf { it.startsWith("http") },
                background = o.optString("background").takeIf { it.startsWith("http") },
                season = o.optInt("season", 0),
                episode = o.optInt("episode", 0),
                epTitle = o.optString("epTitle").takeIf { it.isNotBlank() },
                positionMs = o.optLong("positionMs", 0L),
                durationMs = o.optLong("durationMs", 0L),
                updated = o.optLong("updated", 0L)
            )
        }
        watchRecords.sortByDescending { it.updated }
    }

    private fun saveWatchRecords() {
        val arr = org.json.JSONArray()
        for (r in watchRecords) {
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("type", r.type)
                put("title", r.title)
                r.poster?.let { put("poster", it) }
                r.background?.let { put("background", it) }
                put("season", r.season)
                put("episode", r.episode)
                r.epTitle?.let { put("epTitle", it) }
                put("positionMs", r.positionMs)
                put("durationMs", r.durationMs)
                put("updated", r.updated)
            })
        }
        prefs.edit().putString(profileDataKey("watch_progress"), arr.toString()).apply()
        syncTvWatchNext()
    }

    /** Pushes Continue Watching titles into the Android TV launcher's "Play Next" ("Sıradakine geç") row. */
    private fun syncTvWatchNext() {
        val snapshot = continueWatching().take(15).map { r ->
            val isSeries = r.type.equals("series", ignoreCase = true) || r.season > 0 || r.episode > 0
            val season = r.season.takeIf { it > 0 }
            val episode = r.episode.takeIf { it > 0 }
            val epLabel = if (season != null && episode != null) "S$season E$episode" else null
            val desc = listOfNotNull(epLabel, r.epTitle?.takeIf { it.isNotBlank() }, "${r.minutesLeft}m left").joinToString(" · ")
            app.cosmistream.android.tv.TvHomeItem(
                id = r.id,
                title = r.title,
                description = desc.ifBlank { null },
                poster = r.poster,
                backdrop = r.background,
                type = if (isSeries) androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE
                    else androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms.TYPE_MOVIE,
                watchNextType = androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
                season = r.season,
                episode = r.episode,
                episodeTitle = r.epTitle,
                positionMs = r.positionMs,
                durationMs = r.durationMs,
                updatedMs = r.updated,
                intentUri = DetailsLink(if (isSeries) "series" else "movie", r.id, season, episode).toUri()
            )
        }
        val appCtx = applicationContext
        runCatching {
            executor.execute {
                runCatching { app.cosmistream.android.tv.HomeScreenPublisher(appCtx).syncWatchNext(snapshot) }
            }
        }
    }

    /** In-memory cache of Cinemeta meta used to populate Android TV Upcoming Movies & Upcoming Series channels. */
    private val tvUpcomingMetaCache = java.util.concurrent.ConcurrentHashMap<String, CinemetaMeta>()

    /** Publishes/updates CosmiStream's Android TV launcher channels:
     *  Popular Movies, Popular Series, Upcoming Movies, Upcoming Series, Library - Movies, Library - Series, and Live TV. */
    private fun syncTvHomeChannels() {
        fun ShowItem.toTvItem(descOverride: String? = null, linkOverride: String? = null): app.cosmistream.android.tv.TvHomeItem {
            val meta = descOverride ?: cardMetaLine(this)
            return app.cosmistream.android.tv.TvHomeItem(
                id = id,
                title = title,
                description = meta.ifBlank { synopsis.takeIf { it.isNotBlank() } },
                poster = poster,
                backdrop = background,
                type = if (isSeries) androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms.TYPE_TV_SERIES
                    else androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms.TYPE_MOVIE,
                intentUri = linkOverride ?: DetailsLink(stremioType, id).toUri()
            )
        }

        val popularMovieItems = topMovies.take(20).map { it.toTvItem() }
        val popularSeriesItems = topSeries.take(20).map { it.toTvItem() }

        val libItems = libraryIds.mapNotNull { id -> knownItems[id] }
        val libMovies = libItems.filter { !it.isSeries }.take(20).map { it.toTvItem() }
        val libSeries = libItems.filter { it.isSeries }.take(20).map { it.toTvItem() }

        val liveSource = playlistChannels.ifEmpty { builtInChannels }.take(20)
        val liveTvItems = liveSource.mapIndexed { idx, ch ->
            app.cosmistream.android.tv.TvHomeItem(
                id = "livetv:${ch.url.hashCode()}:$idx",
                title = ch.name,
                description = ch.group.ifBlank { "Live TV" },
                poster = ch.logo,
                backdrop = ch.logo,
                type = androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms.TYPE_CHANNEL,
                // The channel's stream URL identifies it, so tapping the tile tunes that channel (see tryTunePendingLiveChannel).
                intentUri = "cosmistream://livetv?url=" + Uri.encode(ch.url)
            )
        }

        // Snapshot candidates for Upcoming Series & Upcoming Movies (followed / Calendar + Library + popular catalogs).
        val follows = ReleaseNotifications.effectiveFollows(this)
        val candidateSeries = LinkedHashMap<String, ShowItem>()
        val candidateMovies = LinkedHashMap<String, ShowItem>()
        for (f in follows) {
            val known = knownItems[f.id] ?: ShowItem(f.id, f.title, if (f.type == "series") "Series" else "Movie", 0, "", "", "")
            if (f.type == "series") candidateSeries.putIfAbsent(f.id, known)
            else candidateMovies.putIfAbsent(f.id, known)
        }
        for (item in libItems) {
            if (item.hasImdbId) {
                if (item.isSeries) candidateSeries.putIfAbsent(item.id, item)
                else candidateMovies.putIfAbsent(item.id, item)
            }
        }
        for (r in watchRecords.take(15)) {
            if (r.type.equals("series", true) && r.id.startsWith("tt")) {
                candidateSeries.putIfAbsent(r.id, knownItems[r.id] ?: itemForId(r.id, "series", r.title, r.poster, r.background))
            }
        }
        for (m in topMovies.take(20)) if (m.hasImdbId) candidateMovies.putIfAbsent(m.id, m)
        for (s in topSeries.take(12)) if (s.hasImdbId) candidateSeries.putIfAbsent(s.id, s)

        val appCtx = applicationContext
        runCatching {
            executor.execute {
                runCatching {
                    val now = java.time.Instant.now()
                    val cutoff = now.minusSeconds(24L * 3600L) // include today's releases + upcoming
                    val zone = java.time.ZoneId.systemDefault()
                    val dateFmt = java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.getDefault())
                    val currentYear = java.time.LocalDate.now(zone).year

                    data class UpcomingEntry(val whenMs: Long, val tvItem: app.cosmistream.android.tv.TvHomeItem)

                    // 1) Upcoming Series episodes (soonest first)
                    val upcomingSeriesList = ArrayList<UpcomingEntry>()
                    var seriesFetched = 0
                    for (item in candidateSeries.values.take(24)) {
                        var videos = item.videos
                        var poster = item.poster
                        var backdrop = item.background
                        var title = item.title
                        if (videos.isEmpty() && item.hasImdbId) {
                            val cached = tvUpcomingMetaCache[item.id] ?: if (seriesFetched < 12) {
                                seriesFetched++
                                runCatching { Cinemeta.meta("series", item.id, USER_AGENT) }.getOrNull()?.also {
                                    tvUpcomingMetaCache[item.id] = it
                                }
                            } else null
                            if (cached != null) {
                                videos = cached.videos
                                if (poster.isNullOrBlank()) poster = cached.poster
                                if (backdrop.isNullOrBlank()) backdrop = cached.background
                                if (title.isBlank() || title == item.id) title = cached.name
                            }
                        }
                        val nextEp = videos
                            .filter { it.season > 0 && it.episode > 0 }
                            .mapNotNull { ep ->
                                val inst = ReleaseTexts.parseInstant(ep.released) ?: return@mapNotNull null
                                if (inst.isAfter(cutoff)) ep to inst else null
                            }
                            .minByOrNull { it.second }
                        if (nextEp != null) {
                            val (ep, inst) = nextEp
                            val dateStr = dateFmt.format(inst.atZone(zone))
                            val epCode = "S${ep.season} E${ep.episode}"
                            val desc = listOfNotNull(epCode, dateStr, ep.title.takeIf { it.isNotBlank() }).joinToString(" · ")
                            upcomingSeriesList += UpcomingEntry(
                                whenMs = inst.toEpochMilli(),
                                tvItem = app.cosmistream.android.tv.TvHomeItem(
                                    id = "${item.id}:${ep.season}:${ep.episode}",
                                    title = title,
                                    description = desc,
                                    poster = poster,
                                    backdrop = backdrop,
                                    type = androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE,
                                    season = ep.season,
                                    episode = ep.episode,
                                    episodeTitle = ep.title,
                                    intentUri = DetailsLink("series", item.id, ep.season, ep.episode).toUri()
                                )
                            )
                        }
                    }

                    // 2) Upcoming Movies (soonest first)
                    val upcomingMoviesList = ArrayList<UpcomingEntry>()
                    var moviesFetched = 0
                    for (item in candidateMovies.values.take(24)) {
                        var released = item.released
                        var poster = item.poster
                        var backdrop = item.background
                        var title = item.title
                        if (released.isNullOrBlank() && item.hasImdbId && (item.year == 0 || item.year >= currentYear)) {
                            val cached = tvUpcomingMetaCache[item.id] ?: if (moviesFetched < 12) {
                                moviesFetched++
                                runCatching { Cinemeta.meta("movie", item.id, USER_AGENT) }.getOrNull()?.also {
                                    tvUpcomingMetaCache[item.id] = it
                                }
                            } else null
                            if (cached != null) {
                                released = cached.released
                                if (poster.isNullOrBlank()) poster = cached.poster
                                if (backdrop.isNullOrBlank()) backdrop = cached.background
                                if (title.isBlank() || title == item.id) title = cached.name
                            }
                        }
                        val inst = ReleaseTexts.parseInstant(released)
                        if (inst != null && inst.isAfter(cutoff)) {
                            val dateStr = dateFmt.format(inst.atZone(zone))
                            upcomingMoviesList += UpcomingEntry(
                                whenMs = inst.toEpochMilli(),
                                tvItem = app.cosmistream.android.tv.TvHomeItem(
                                    id = item.id,
                                    title = title,
                                    description = "Upcoming · $dateStr",
                                    poster = poster,
                                    backdrop = backdrop,
                                    type = androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms.TYPE_MOVIE,
                                    intentUri = DetailsLink("movie", item.id).toUri()
                                )
                            )
                        } else if (item.year > currentYear) {
                            upcomingMoviesList += UpcomingEntry(
                                whenMs = Long.MAX_VALUE - (3000 - item.year).coerceAtLeast(0),
                                tvItem = item.toTvItem(descOverride = "Upcoming · ${item.year}")
                            )
                        }
                    }

                    val upcomingMovieItems = upcomingMoviesList.sortedBy { it.whenMs }.take(20).map { it.tvItem }
                    val upcomingSeriesItems = upcomingSeriesList.sortedBy { it.whenMs }.take(20).map { it.tvItem }

                    val specs = listOf(
                        app.cosmistream.android.tv.TvChannelSpec(
                            providerId = "cosmistream_popular_movies",
                            displayName = "Popular Movies",
                            description = "Popular movies on CosmiStream",
                            appLinkUri = "cosmistream://home",
                            isDefault = true,
                            items = popularMovieItems
                        ),
                        app.cosmistream.android.tv.TvChannelSpec(
                            providerId = "cosmistream_popular_series",
                            displayName = "Popular Series",
                            description = "Popular series on CosmiStream",
                            appLinkUri = "cosmistream://home",
                            items = popularSeriesItems
                        ),
                        app.cosmistream.android.tv.TvChannelSpec(
                            providerId = "cosmistream_upcoming_movies",
                            displayName = "Upcoming Movies",
                            description = "Upcoming movie releases on CosmiStream",
                            appLinkUri = "cosmistream://home",
                            items = upcomingMovieItems
                        ),
                        app.cosmistream.android.tv.TvChannelSpec(
                            providerId = "cosmistream_upcoming_series",
                            displayName = "Upcoming Series",
                            description = "Upcoming episodes of followed & popular series",
                            appLinkUri = "cosmistream://home",
                            items = upcomingSeriesItems
                        ),
                        app.cosmistream.android.tv.TvChannelSpec(
                            providerId = "cosmistream_library_movies",
                            displayName = "Library - Movies",
                            description = "Your saved movies in CosmiStream Library",
                            appLinkUri = "cosmistream://library",
                            items = libMovies
                        ),
                        app.cosmistream.android.tv.TvChannelSpec(
                            providerId = "cosmistream_library_series",
                            displayName = "Library - Series",
                            description = "Your saved series in CosmiStream Library",
                            appLinkUri = "cosmistream://library",
                            items = libSeries
                        ),
                        app.cosmistream.android.tv.TvChannelSpec(
                            providerId = "cosmistream_live_tv",
                            displayName = "Live TV",
                            description = "Live TV channels on CosmiStream",
                            appLinkUri = "cosmistream://livetv",
                            preferWideArt = true,
                            items = liveTvItems
                        )
                    )
                    app.cosmistream.android.tv.HomeScreenPublisher(appCtx).syncChannels(specs)
                }
            }
        }
    }

    /** Called when a player showing [item] is released: remember where playback stopped. */
    private fun recordProgress(item: ShowItem, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L || positionMs < 0L) return
        val percent = positionMs * 100 / durationMs
        val ep = parseEp(item.epCode)
        when {
            percent >= 85 -> {
                setWatchedState(item, ep?.first ?: 0, ep?.second ?: 0, true)
                watchRecords.removeAll { it.id == item.id }
            }
            positionMs >= 10_000L -> {
                watchRecords.removeAll { it.id == item.id }
                watchRecords.add(0, WatchRecord(
                    id = item.id,
                    type = item.stremioType,
                    title = item.title,
                    poster = item.poster,
                    background = item.background,
                    season = ep?.first ?: 0,
                    episode = ep?.second ?: 0,
                    epTitle = item.epTitle,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    updated = System.currentTimeMillis()
                ))
                while (watchRecords.size > 30) watchRecords.removeAt(watchRecords.lastIndex)
            }
            else -> return
        }
        saveWatchRecords()
    }

    private fun progressFor(item: ShowItem): Int =
        watchRecords.firstOrNull { it.id == item.id }?.percent ?: item.progress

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

    // region Cinemeta catalog, meta & artwork

    /** Runs Cinemeta work on [netExecutor]; silently dropped once the activity is destroyed. */
    private fun runNet(task: () -> Unit) {
        try {
            netExecutor.execute { task() }
        } catch (e: RejectedExecutionException) {
            // Activity destroyed; nothing to deliver results to.
        }
    }

    private fun friendlyError(t: Throwable): String = when (t) {
        is java.net.UnknownHostException -> "No internet connection"
        is java.net.SocketTimeoutException -> "The request timed out"
        is java.net.ConnectException -> "Couldn't connect"
        is org.json.JSONException -> "Unexpected response"
        else -> t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
    }

    /** Fetches the top movie and series catalogs; re-renders the shell when they arrive. */
    private fun loadCatalogs() {
        val request = ++catalogRequest
        catalogState = CatalogState.LOADING
        catalogError = null
        runNet {
            val movies = runCatching { Cinemeta.topCatalog("movie", USER_AGENT) }
            val series = runCatching { Cinemeta.topCatalog("series", USER_AGENT) }
            mainHandler.post {
                if (isDestroyed || request != catalogRequest) return@post
                val m = movies.getOrNull().orEmpty()
                val sr = series.getOrNull().orEmpty()
                val failure = movies.exceptionOrNull() ?: series.exceptionOrNull()
                if (m.isEmpty() && sr.isEmpty()) {
                    catalogState = CatalogState.FAILED
                    catalogError = failure?.let { friendlyError(it) } ?: "Cinemeta returned an empty catalog"
                } else {
                    topMovies = m.map { remember(showItemFrom(it, knownItems[it.id], full = false)) }
                    topSeries = sr.map { remember(showItemFrom(it, knownItems[it.id], full = false)) }
                    catalogState = CatalogState.READY
                    catalogError = failure?.let { "Some rows couldn't be loaded (${friendlyError(it)})" }
                    syncTvHomeChannels()
                }
                onCatalogChanged()
            }
        }
    }

    private fun retryCatalogs() {
        images.clearFailures()
        searchErrors.clear()
        loadCatalogs()
        renderShell()
    }

    private fun onCatalogChanged() {
        if (screenTag != TAG_SHELL) return
        // Don't rebuild Explore while the user is typing a search (it would reset the text field).
        if (activeTab == Tab.HOME || activeTab == Tab.LIBRARY || (activeTab == Tab.EXPLORE && searchQuery.isBlank())) {
            renderShell()
        }
    }

    /** Stores [item] (without per-entry resume state) as the best-known copy of its id, and returns it. */
    private fun remember(item: ShowItem): ShowItem {
        val clean = stripEntryState(item)
        val prev = knownItems[clean.id]
        if (prev == null || !prev.metaLoaded || clean.metaLoaded) knownItems[clean.id] = clean
        return clean
    }

    private fun stripEntryState(item: ShowItem): ShowItem =
        item.copy(epCode = null, epTitle = null, nextEpCode = null, nextEpTitle = null, progress = 0)

    /** Converts Cinemeta data to a [ShowItem], keeping anything [base] knows that the meta lacks. */
    private fun showItemFrom(m: CinemetaMeta, base: ShowItem?, full: Boolean): ShowItem {
        val year = Regex("""\d{4}""").find(m.releaseInfo)?.value?.toIntOrNull() ?: base?.year ?: 0
        val rating = m.imdbRating.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0.0 } ?: base?.rating.orEmpty()
        val (top, bottom) = artPalette(m.id)
        return ShowItem(
            id = m.id,
            title = m.name,
            type = if (m.type == "series") "Series" else "Movie",
            year = year,
            rating = rating,
            genre = m.genres.firstOrNull() ?: base?.genre.orEmpty(),
            synopsis = m.description.ifBlank { base?.synopsis.orEmpty() },
            duration = formatRuntime(m.runtime).ifBlank { base?.duration.orEmpty() },
            quality = base?.quality.orEmpty(),
            language = base?.language.orEmpty(),
            releaseInfo = m.releaseInfo.ifBlank { base?.releaseInfo.orEmpty() },
            genres = m.genres.ifEmpty { base?.genres.orEmpty() },
            cast = m.cast.ifEmpty { base?.cast.orEmpty() },
            poster = m.poster ?: base?.poster,
            background = m.background ?: base?.background,
            videos = if (full) m.videos else base?.videos.orEmpty(),
            metaLoaded = full || base?.metaLoaded == true,
            typeKnown = true,
            epCode = base?.epCode,
            epTitle = base?.epTitle,
            progress = base?.progress ?: 0,
            artTopHex = base?.artTopHex ?: top,
            artBottomHex = base?.artBottomHex ?: bottom,
            streamUrl = base?.streamUrl,
            released = m.released ?: base?.released,
            trailers = m.trailers.ifEmpty { base?.trailers.orEmpty() }
        )
    }

    /** "49 min" / "2h 10min" -> "49m" / "2h 10m". */
    private fun formatRuntime(raw: String): String {
        if (raw.isBlank()) return ""
        val h = Regex("""(\d+)\s*h""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = Regex("""(\d+)\s*m""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
            ?: if (h == 0) raw.trim().toIntOrNull() ?: 0 else 0
        val total = h * 60 + m
        return when {
            total <= 0 -> ""
            total < 60 -> "${total}m"
            total % 60 == 0 -> "${total / 60}h"
            else -> "${total / 60}h ${total % 60}m"
        }
    }

    /** Best-known item for [id], or a stub that the details screen completes from Cinemeta. */
    private fun itemForId(id: String, type: String? = null, title: String? = null, poster: String? = null, background: String? = null): ShowItem =
        knownItems[id] ?: ShowItem(
            id = id,
            title = title ?: id,
            type = if (type == "series") "Series" else "Movie",
            year = 0,
            rating = "",
            genre = "",
            synopsis = "",
            poster = poster,
            background = background,
            typeKnown = type != null
        )

    /**
     * Fetches the full Cinemeta meta for [item] (cached in [knownItems]). Tries the item's type first, then the
     * other one, so stubs of unknown type resolve too. [onDone] runs on the main thread with the merged item, or
     * null and an error message.
     */
    private fun fetchMeta(item: ShowItem, onDone: (ShowItem?, String?) -> Unit) {
        knownItems[item.id]?.takeIf { it.metaLoaded }?.let { onDone(it, null); return }
        if (!item.hasImdbId) { onDone(null, "Cinemeta only knows titles by IMDb id"); return }
        val id = item.id
        metaInFlight[id]?.let { it += onDone; return }
        metaInFlight[id] = mutableListOf(onDone)
        val types = if (item.typeKnown && item.isSeries) listOf("series", "movie") else listOf("movie", "series")
        val base = knownItems[id] ?: item
        runNet {
            var found: CinemetaMeta? = null
            var error: Throwable? = null
            for (t in types) {
                try {
                    found = Cinemeta.meta(t, id, USER_AGENT)
                } catch (e: Exception) {
                    error = e
                    break
                }
                if (found != null) break
            }
            val meta = found
            val err = error
            mainHandler.post {
                if (isDestroyed) return@post
                val callbacks = metaInFlight.remove(id).orEmpty()
                val result = meta?.let { remember(showItemFrom(it, base, full = true)) }
                val message = when {
                    result != null -> null
                    err != null -> friendlyError(err)
                    else -> "Cinemeta has no details for this title"
                }
                if (result != null && id in libraryIds) {
                    saveItemCache()
                    // A library entry of unknown type turned out to be a series: it's followed now.
                    if (result.isSeries && !(base.typeKnown && base.isSeries)) ReleaseNotifications.followsChanged(this)
                }
                for (cb in callbacks) cb(result, message)
            }
        }
    }

    /**
     * Shows [url] in [art] once downloaded (generated art stays visible while loading and on failure).
     * Results are applied only if [art] still wants that URL and is still on screen.
     */
    private fun bindArt(art: ArtView, url: String?, reqW: Int, reqH: Int, onShown: (() -> Unit)? = null) {
        art.tag = url
        if (url.isNullOrBlank()) {
            art.setImage(null)
            return
        }
        val cached = images.get(url, reqW)
        if (cached != null) {
            art.setImage(cached)
            onShown?.invoke()
            return
        }
        art.setImage(null)
        images.load(url, reqW, reqH) { bmp ->
            if (bmp == null || isDestroyed || art.tag != url || !art.isAttachedToWindow) return@load
            art.setImage(bmp, fadeIn = true)
            onShown?.invoke()
        }
    }

    /** Catalog status card (offline / partial failure) with a Retry action; nothing while loading or healthy. */
    private fun catalogNotice(): View? {
        val message = catalogError ?: return null
        val failed = catalogState == CatalogState.FAILED
        val bar = hbox().apply {
            background = rounded(surfaceColor(), 20)
            setPadding(dp(16), dp(14), dp(12), dp(14))
            layoutParams = lp(MATCH, WRAP) { setMargins(dp(18), dp(18), dp(18), 0) }
        }
        bar.addView(iconTile(R.drawable.ic_info, 40))
        val col = vbox().apply { setPadding(dp(14), 0, dp(10), 0) }
        col.addView(text(if (failed) "Can't reach Cinemeta" else "Catalog partly loaded", 16f, textColor(), tfBold))
        col.addView(text(if (failed) "$message. Showing the built-in sample films instead." else message,
            13.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(3), 0, 0) })
        bar.addView(col, lp(0, WRAP) { weight = 1f })
        bar.addView(pill("Retry", primary = true) { retryCatalogs() })
        return bar
    }

    private fun loadingBlock(message: String): View {
        val col = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(40), dp(40), dp(40), dp(24))
        }
        col.addView(ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(accentColor())
        }, lp(dp(36), dp(36)))
        col.addView(text(message, 14.5f, mutedColor(), tfMedium).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        })
        return col
    }

    // endregion

    // region colors & primitives

    private fun bgColor() = Color.parseColor(activeTheme.backgroundHex)
    private fun surfaceColor() = Color.parseColor(activeTheme.surfaceHex)
    private fun accentColor() = Color.parseColor(activeTheme.accentHex)
    /** Highlight colour for ratings, eyebrows and "new" markers (gold in Cosmic Epoch / red-giant). */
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

    /** True on Android TV / Leanback devices, or when manually overridden in Settings -> Appearance. */
    private fun isAndroidTv(): Boolean {
        return when (prefs.getString("ui_mode", "auto")) {
            "tv" -> true
            "mobile" -> false
            else -> {
                val mode = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK
                mode == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
                    packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
            }
        }
    }

    private fun tvRailWidthPx(): Int = if (isAndroidTv()) dp(76) else 0

    private fun contentWidthPx(): Int = (screenW() - tvRailWidthPx()).coerceAtLeast(dp(320))

    /** Cinema-grade Stremio-style 10-foot scale + elevation lift + smooth scroll-into-view on D-pad focus. */
    private fun applyTvFocusScale(v: View, scale: Float = 1.09f, onFocus: ((Boolean) -> Unit)? = null) {
        if (!isAndroidTv()) return
        v.setOnFocusChangeListener { view, hasFocus ->
            view.animate().cancel()
            if (hasFocus) {
                view.bringToFront()
                // Keep focused card comfortably inside the viewport with breathing room for the focus ring & scale.
                val pad = dp(36)
                val rect = android.graphics.Rect(-pad, -pad, view.width + pad, view.height + pad)
                view.requestRectangleOnScreen(rect, false)
            }
            view.animate()
                .scaleX(if (hasFocus) scale else 1f)
                .scaleY(if (hasFocus) scale else 1f)
                .setDuration(140L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
            view.elevation = if (hasFocus) dpf(20f) else 0f
            onFocus?.invoke(hasFocus)
        }
    }

    private fun rounded(fill: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dpf(radiusDp.toFloat())
            if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
        }

    /**
     * Fill + Stremio-style high-visibility D-pad focus ring + touch ripple.
     * On Android TV: thick bright white border + high-contrast tinted fill on dark elements,
     * and vibrant accent border + dark inner separator on light/white buttons (so focus never vanishes white-on-white).
     */
    private fun interactiveBg(fill: Int, radiusDp: Int, strokeColor: Int? = null): Drawable {
        val tv = isAndroidTv()
        val focusedDrawable: Drawable = if (tv) {
            val lightFill = Color.alpha(fill) >= 180 && isLight(fill)
            if (lightFill) {
                val outer = rounded(fill, radiusDp, accentColor(), 4)
                val inner = rounded(Color.TRANSPARENT, (radiusDp - 2).coerceAtLeast(2), Color.argb(210, 0, 0, 0), 2)
                android.graphics.drawable.LayerDrawable(arrayOf(outer, inner)).apply {
                    val inset = dp(4)
                    setLayerInset(1, inset, inset, inset, inset)
                }
            } else {
                val baseFill = if (Color.alpha(fill) < 40) surfaceColor() else fill
                val focusedFill = blend(baseFill, accentColor(), 0.34f)
                val outer = rounded(focusedFill, radiusDp, Color.WHITE, 3)
                val inner = rounded(Color.TRANSPARENT, (radiusDp - 2).coerceAtLeast(2), Color.argb(170, 0, 0, 0), 1)
                android.graphics.drawable.LayerDrawable(arrayOf(outer, inner)).apply {
                    val inset = dp(3)
                    setLayerInset(1, inset, inset, inset, inset)
                }
            }
        } else {
            rounded(blend(fill, textColor(), 0.08f), radiusDp, accentColor(), 2)
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedDrawable)
            addState(intArrayOf(), rounded(fill, radiusDp, strokeColor))
        }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(textColor(), 42)), states, rounded(Color.WHITE, radiusDp))
    }

    /**
     * Stremio TV-style double-contrast focus frame for posters and artwork cards:
     * crisp 4dp bright white outer ring + 2dp dark inner contrast outline + subtle surface sheen,
     * guaranteeing 100% visibility across both dark and snow-white artwork from 10 feet away.
     */
    private fun focusRingForeground(radiusDp: Int): Drawable {
        val focusedDrawable: Drawable = if (isAndroidTv()) {
            val outer = rounded(Color.argb(26, 255, 255, 255), radiusDp, Color.WHITE, 4)
            val inner = rounded(Color.TRANSPARENT, (radiusDp - 2).coerceAtLeast(2), Color.argb(220, 0, 0, 0), 2)
            android.graphics.drawable.LayerDrawable(arrayOf(outer, inner)).apply {
                val inset = dp(4)
                setLayerInset(1, inset, inset, inset, inset)
            }
        } else {
            rounded(Color.TRANSPARENT, radiusDp, accentColor(), 3)
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedDrawable)
            addState(intArrayOf(), rounded(Color.TRANSPARENT, radiusDp))
        }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(Color.WHITE, 44)), states, rounded(Color.WHITE, radiusDp))
    }

    private fun clickable(v: View, onClick: () -> Unit): View {
        v.isFocusable = true
        v.isClickable = true
        v.setOnClickListener { onClick() }
        return v
    }

    private fun text(value: String, sizeSp: Float, color: Int, face: Typeface = tfRegular): TextView =
        TextView(this).apply {
            text = AppI18n.t(value)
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
        downloadsRefresh = null
        jfHomeSection = null
        jfLibSection = null
        searchRunnable?.let { mainHandler.removeCallbacks(it) }
        searchRunnable = null
        jfSearchRunnable?.let { mainHandler.removeCallbacks(it) }
        jfSearchRunnable = null
        stopPlayerTick()
        stopHeroRotation()
        releasePlayer()
    }

    private var lastShellKey: String? = null
    private var activeShellScroll: ScrollView? = null

    private fun renderShell() {
        val shellKey = "$activeTab|${if (activeTab == Tab.SETTINGS) settingsPage.orEmpty() else ""}"
        val savedScrollY = if (screenTag == TAG_SHELL && shellKey == lastShellKey) activeShellScroll?.scrollY ?: 0 else 0
        lastShellKey = shellKey
        activeShellScroll = null
        resetTransientState()
        screenTag = TAG_SHELL
        rerender = { renderShell() }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))

        val tv = isAndroidTv()
        val wideSettings = activeTab == Tab.SETTINGS && isWideSettingsLayout()
        val contentView: View = if (wideSettings) {
            buildWideSettingsSplit()
        } else {
            val scroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                isFillViewport = true
                overScrollMode = View.OVER_SCROLL_NEVER
                if (tv) {
                    clipChildren = false
                    clipToPadding = false
                }
            }
            activeShellScroll = scroll
            val body = vbox().apply {
                if (tv) {
                    clipChildren = false
                    clipToPadding = false
                    setPadding(0, 0, dp(28), dp(28))
                }
            }
            when (activeTab) {
                Tab.HOME -> buildHome(body)
                Tab.EXPLORE -> buildSearch(body)
                Tab.LIVE_TV -> buildLiveTvSection(body, showBack = false) { activeTab = Tab.HOME; renderShell() }
                Tab.LIBRARY -> buildLibrary(body)
                Tab.SETTINGS -> buildSettings(body)
            }
            if (!tv) {
                body.addView(spacer(96 + (bottomInset / resources.displayMetrics.density).toInt()))
            }
            scroll.addView(body)
            scroll
        }

        val root: View = if (tv) {
            // Netflix / Prime Video / Max TV shell: full-bleed canvas with an expandable translucent left icon rail.
            FrameLayout(this).apply {
                setBackgroundColor(bgColor())
                clipChildren = false
                clipToPadding = false
                val contentLp = FrameLayout.LayoutParams(MATCH, MATCH).apply {
                    if (activeTab != Tab.HOME) marginStart = tvRailWidthPx()
                }
                addView(contentView, contentLp)
                val (rail, activeNav) = buildTvRail()
                addView(rail, FrameLayout.LayoutParams(tvRailWidthPx(), MATCH, Gravity.START))
                post {
                    if (currentFocus == null) {
                        if (activeTab == Tab.HOME) contentView.requestFocus() else activeNav.requestFocus()
                    }
                }
            }
        } else {
            FrameLayout(this).apply {
                setBackgroundColor(bgColor())
                addView(contentView, FrameLayout.LayoutParams(MATCH, MATCH))
                addView(buildBottomNav())
            }
        }

        backAction = when {
            activeTab == Tab.SETTINGS && !wideSettings && settingsPage != null -> { { settingsPage = null; renderShell() } }
            activeTab != Tab.HOME -> { { activeTab = Tab.HOME; renderShell() } }
            else -> null
        }

        rootContainer.removeAllViews()
        rootContainer.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        if (savedScrollY > 0) {
            val sv = activeShellScroll
            sv?.post { sv.scrollTo(0, savedScrollY) }
        }
    }

    /**
     * Netflix / Prime Video / Max style Android TV left rail:
     * whisper-thin 76dp icon rail while browsing content, smoothly expanding to 216dp with
     * a cinematic dark gradient scrim and crisp labels whenever D-pad focus enters the rail.
     */
    private fun buildTvRail(): Pair<View, View> {
        // Navigation rail uses the theme's sidebar colour (pure black stays black, e.g. Cosmic Epoch).
        val baseColor = sidebarColor()
        val collapsedBg = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(withAlpha(baseColor, 225), withAlpha(baseColor, 150), Color.TRANSPARENT)
        )
        val expandedBg = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(withAlpha(baseColor, 248), withAlpha(baseColor, 232), withAlpha(baseColor, 120), Color.TRANSPARENT)
        )
        val collapsedW = dp(76)
        val expandedW = dp(224)

        val rail = vbox().apply {
            background = collapsedBg
            minimumWidth = collapsedW
            setPadding(dp(12), topInset + dp(24), dp(14), dp(22) + bottomInset)
            elevation = dpf(14f)
            layoutParams = FrameLayout.LayoutParams(collapsedW, MATCH, Gravity.START)
        }

        val labelViews = mutableListOf<View>()
        var isExpanded = false
        val focusChildren = mutableListOf<View>()

        fun setRailExpanded(expand: Boolean) {
            if (isExpanded == expand) return
            isExpanded = expand
            rail.background = if (expand) expandedBg else collapsedBg
            val lp = rail.layoutParams
            if (lp != null) {
                lp.width = if (expand) expandedW else collapsedW
                rail.layoutParams = lp
            }
            for (lv in labelViews) {
                lv.animate().cancel()
                if (expand) {
                    lv.visibility = View.VISIBLE
                    lv.alpha = 0f
                    lv.animate().alpha(1f).setDuration(140L).start()
                } else {
                    lv.visibility = View.GONE
                }
            }
        }

        fun updateRailExpansion() {
            val anyFocused = focusChildren.any { it.isFocused }
            setRailExpanded(anyFocused)
        }

        val brand = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(6), dp(26))
            isClickable = true
            setOnClickListener { setRailExpanded(!isExpanded) }
        }
        brand.addView(ImageView(this).apply { setImageResource(R.drawable.ic_logo_dark) }, lp(dp(28), dp(28)))
        val brandTitle = text("CosmiStream", 16f, Color.WHITE, tfBlack).apply {
            setPadding(dp(12), 0, 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        labelViews += brandTitle
        brand.addView(brandTitle, lp(0, WRAP) { weight = 1f })
        rail.addView(brand)

        val items = listOf(
            Triple(Tab.HOME, "Home", R.drawable.ic_home),
            Triple(Tab.EXPLORE, "Discover", R.drawable.ic_explore),
            Triple(Tab.LIVE_TV, "Live TV", R.drawable.ic_tv),
            Triple(Tab.LIBRARY, "Library", R.drawable.ic_library),
            Triple(Tab.SETTINGS, "Settings", R.drawable.ic_settings)
        )
        var activeView: View? = null
        for ((tab, label, iconRes) in items) {
            val active = tab == activeTab
            val displayLabel = AppI18n.t(label)
            val indicatorBar = View(this).apply {
                background = rounded(if (active) accentColor() else Color.TRANSPARENT, 999)
            }
            val iconView = icon(iconRes, 22, if (active) Color.WHITE else withAlpha(Color.WHITE, 175))
            val tvLabel = text(displayLabel, 15.5f, if (active) Color.WHITE else withAlpha(Color.WHITE, 210), if (active) tfBold else tfMedium).apply {
                setPadding(dp(14), 0, 0, 0)
                maxLines = 1
                visibility = View.GONE
            }
            val row = hbox().apply {
                gravity = Gravity.CENTER_VERTICAL
                background = interactiveBg(if (active) withAlpha(Color.WHITE, 34) else Color.TRANSPARENT, 12)
                setPadding(dp(4), dp(12), dp(12), dp(12))
                contentDescription = displayLabel
                isFocusable = true
                isClickable = true
                setOnClickListener { switchTab(tab) }
                setOnFocusChangeListener { v, hasFocus ->
                    indicatorBar.background = rounded(if (hasFocus || active) accentColor() else Color.TRANSPARENT, 999)
                    iconView.imageTintList = ColorStateList.valueOf(if (hasFocus || active) Color.WHITE else withAlpha(Color.WHITE, 175))
                    tvLabel.setTextColor(if (hasFocus || active) Color.WHITE else withAlpha(Color.WHITE, 210))
                    tvLabel.typeface = if (hasFocus || active) tfBold else tfMedium
                    v.animate().cancel()
                    v.animate().scaleX(if (hasFocus) 1.04f else 1f).scaleY(if (hasFocus) 1.04f else 1f).setDuration(120L).start()
                    rail.post { updateRailExpansion() }
                }
            }
            focusChildren += row
            row.addView(indicatorBar, lp(dp(4), dp(24)) { marginEnd = dp(9) })
            row.addView(iconView)
            labelViews += tvLabel
            row.addView(tvLabel, lp(0, WRAP) { weight = 1f })
            rail.addView(row, lp(MATCH, WRAP) { bottomMargin = dp(8) })
            if (active) activeView = row
        }

        rail.addView(View(this), lp(1, 0) { weight = 1f })

        val profileRow = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = interactiveBg(withAlpha(Color.WHITE, 18), 14)
            setPadding(dp(10), dp(10), dp(12), dp(10))
            contentDescription = "Switch profile"
            setOnFocusChangeListener { _, _ -> rail.post { updateRailExpansion() } }
        }
        focusChildren += profileRow
        profileRow.addView(avatar(activeProfile, 30, ring = false))
        val profName = text(activeProfile, 14.5f, Color.WHITE, tfBold).apply {
            setPadding(dp(12), 0, 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        labelViews += profName
        profileRow.addView(profName, lp(0, WRAP) { weight = 1f })
        clickable(profileRow) { renderProfileGate(fromShell = true) }
        rail.addView(profileRow, lp(MATCH, WRAP))

        return rail to (activeView ?: rail)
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
        // Themes that pick a pure-black navigation colour (Cosmic Epoch / red-giant) get a black bar; others keep the tinted one.
        val container = if (Color.parseColor(activeTheme.sidebarHex) == Color.BLACK) Color.BLACK
            else blend(bgColor(), surfaceColor(), 0.85f)
        val bar = hbox().apply {
            gravity = Gravity.TOP
            setBackgroundColor(container)
            setPadding(dp(4), dp(12), dp(4), dp(16) + bottomInset)
            elevation = dpf(3f)
        }
        val items = listOf(
            Triple(Tab.HOME, "Home", R.drawable.ic_home),
            Triple(Tab.EXPLORE, "Discover", R.drawable.ic_explore),
            Triple(Tab.LIVE_TV, "Live TV", R.drawable.ic_tv),
            Triple(Tab.LIBRARY, "Library", R.drawable.ic_library),
            Triple(Tab.SETTINGS, "Settings", R.drawable.ic_settings)
        )
        for ((tab, label, iconRes) in items) {
            val active = tab == activeTab
            val displayLabel = AppI18n.t(label)
            val cell = vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = displayLabel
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
            cell.addView(text(displayLabel, 12f, if (active) textColor() else mutedColor(), if (active) tfBold else tfMedium).apply {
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
        row.addView(text(AppI18n.t(title), if (showBack) 22f else 30f, textColor(), if (showBack) tfBold else tfBlack).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, lp(0, WRAP) { weight = 1f })
        body.addView(row)
    }

    private fun sectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null): View {
        val tv = isAndroidTv()
        val startPad = dp(if (tv && activeTab == Tab.HOME) 88 else 20)
        val row = hbox().apply { setPadding(startPad, dp(if (tv) 28 else 26), dp(20), dp(12)) }
        row.addView(text(AppI18n.t(title), if (tv) 20f else 21f, textColor(), tfBold), lp(0, WRAP) { weight = 1f })
        if (action != null && onAction != null) {
            val btn = hbox().apply {
                setPadding(dp(12), dp(6), dp(6), dp(6))
                background = interactiveBg(if (tv) withAlpha(Color.WHITE, 14) else Color.TRANSPARENT, 999)
            }
            btn.addView(text(AppI18n.t(action).uppercase(), 12f, if (tv) withAlpha(Color.WHITE, 210) else mutedColor(), tfBold).apply { letterSpacing = 0.08f })
            btn.addView(icon(R.drawable.ic_chevron_right, 18, if (tv) withAlpha(Color.WHITE, 210) else mutedColor()))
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
        editorColor = if (name != null) avatarColor(name) else Color.parseColor(profileSwatches[profiles.size % profileSwatches.size])
        editorAvatarTab = "All"
        editorPhoto = name?.let { avatarBitmap(it) }
        editorPhotoChanged = false
        editorReturn = onDone
        renderProfileEditor()
    }

    /** Desktop Profile Studio accent swatches. */
    private val profileSwatches = listOf("#F0B44C", "#E2725B", "#D9487A", "#9B6BF2", "#7C9CFF", "#3FB6D9", "#3FBF8F", "#8C94A8")
    /** Built-in avatar category tab in the profile editor: All / Cinema / Cosmic. */
    private var editorAvatarTab = "All"
    /** Tag of the control to refocus after the profile editor re-renders (keeps D-pad position). */
    private var editorFocusTag: String? = null

    private fun renderProfileEditor() {
        resetTransientState()
        rerender = { renderProfileEditor() }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        val isNew = editorOriginal == null
        fun rerenderFocusing(tag: String) {
            editorFocusTag = tag
            renderProfileEditor()
        }

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(32)) }
        pageHeader(body, if (isNew) "Create Profile" else "Edit profile", showBack = true) { editorReturn() }
        body.addView(text(
            if (isNew) "Personalize a local profile with its own library, watch history and avatar"
            else "Customize your profile identity, avatar picture and accent colour",
            13.5f, mutedColor()
        ).apply {
            setPadding(dp(24), 0, dp(24), dp(4))
            setLineSpacing(0f, 1.1f)
        })

        // Live preview: big avatar with an accent ring, the name in the accent colour and a mini header chip.
        val previewCard = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(surfaceColor(), 24)
            setPadding(dp(16), dp(20), dp(16), dp(18))
        }
        val previewHolder = FrameLayout(this)
        val liveName = TextView(this).apply {
            textSize = 22f
            typeface = tfBold
            includeFontPadding = false
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(14), 0, 0)
        }
        val chipAvatar = FrameLayout(this)
        val chipName = TextView(this).apply {
            textSize = 13f
            typeface = tfBold
            includeFontPadding = false
            setTextColor(textColor())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        fun refreshPreview() {
            val shown = editorName.trim().ifEmpty { if (isNew) AppI18n.t("New Profile") else editorOriginal.orEmpty() }
            val initial = shown.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            previewHolder.removeAllViews()
            previewHolder.addView(View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(128 * 0.3f + 8f)
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(3), editorColor)
                }
            }, FrameLayout.LayoutParams(dp(144), dp(144), Gravity.CENTER))
            previewHolder.addView(avatarView(initial, editorColor, editorPhoto, 128, ring = false),
                FrameLayout.LayoutParams(dp(128), dp(128), Gravity.CENTER))
            previewHolder.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accentColor())
                    setStroke(dp(3), surfaceColor())
                }
                addView(icon(R.drawable.ic_edit, 18, onAccentColor()), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM or Gravity.END))
            liveName.text = shown
            liveName.setTextColor(editorColor)
            chipAvatar.removeAllViews()
            chipAvatar.addView(avatarView(initial, editorColor, editorPhoto, 26, ring = false),
                FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            chipName.text = shown
        }
        refreshPreview()
        previewHolder.contentDescription = AppI18n.t("Upload Photo…")
        previewHolder.tag = "pe_preview"
        previewHolder.foreground = focusRingForeground(40)
        clickable(previewHolder) { launchPhotoPicker() }
        previewCard.addView(previewHolder, lp(dp(150), dp(150)))
        previewCard.addView(liveName, lp(MATCH, WRAP))
        val chip = hbox().apply {
            background = rounded(raisedColor(), 999, withAlpha(textColor(), 30))
            setPadding(dp(5), dp(5), dp(16), dp(5))
        }
        chip.addView(chipAvatar, lp(dp(26), dp(26)))
        chip.addView(chipName, lp(WRAP, WRAP) { marginStart = dp(8) })
        previewCard.addView(chip, lp(WRAP, WRAP) { topMargin = dp(10) })

        val photoButtons = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) }
        photoButtons.addView(pill("Upload Photo…", primary = true) { launchPhotoPicker() }.apply {
            textSize = 14f
            tag = "pe_upload"
        })
        photoButtons.addView(pill("Randomize", primary = false) {
            val rnd = java.util.Random()
            editorPhoto = BuiltInAvatars.render(rnd.nextInt(BuiltInAvatars.NAMES.size))
            editorPhotoChanged = true
            editorColor = Color.parseColor(profileSwatches[rnd.nextInt(profileSwatches.size)])
            rerenderFocusing("pe_random")
        }.apply {
            textSize = 14f
            tag = "pe_random"
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        if (editorPhoto != null) {
            photoButtons.addView(pill("Remove Photo", primary = false) {
                editorPhoto = null
                editorPhotoChanged = true
                rerenderFocusing("pe_upload")
            }.apply { textSize = 14f }, lp(WRAP, WRAP) { marginStart = dp(8) })
        }
        previewCard.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(photoButtons)
        }, lp(WRAP, WRAP))
        body.addView(previewCard, lp(MATCH, WRAP) { setMargins(dp(16), dp(8), dp(16), dp(4)) })

        // Profile name (Material outlined text field)
        body.addView(groupLabel("Profile Name"))
        val nameField = EditText(this).apply {
            setText(editorName)
            setSelection(editorName.length)
            hint = AppI18n.t("Profile name")
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 17f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE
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
                    refreshPreview()
                }
            })
        }
        body.addView(nameField, lp(MATCH, dp(56)) { setMargins(dp(20), 0, dp(20), 0) })

        // Built-in avatars with All / Cinema / Cosmic tabs (D-pad focusable)
        body.addView(groupLabel("Built-in Avatars"))
        val tabs = hbox().apply { setPadding(dp(20), 0, dp(20), dp(6)) }
        for (tab in listOf("All", "Cinema", "Cosmic")) {
            val sel = tab == editorAvatarTab
            tabs.addView(text(tab, 13.5f, if (sel) onAccentColor() else textColor(), tfBold).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = interactiveBg(if (sel) accentColor() else raisedColor(), 999)
                tag = "pe_tab_$tab"
                clickable(this) {
                    editorAvatarTab = tab
                    rerenderFocusing("pe_tab_$tab")
                }
            }, lp(WRAP, WRAP) { marginEnd = dp(8) })
        }
        body.addView(tabs, lp(MATCH, WRAP))
        fun addBuiltInRow(indices: IntRange) {
            val scroller = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
            }
            val row = hbox().apply { setPadding(dp(20), dp(4), dp(20), dp(8)) }
            for (idx in indices) {
                val bmp = BuiltInAvatars.render(idx)
                val selected = editorPhoto === bmp
                val itemCol = vbox().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                    foreground = focusRingForeground(18)
                    contentDescription = BuiltInAvatars.NAMES[idx]
                    tag = "pe_avatar_$idx"
                }
                val thumbWrap = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.TRANSPARENT)
                        if (selected) setStroke(dp(3), editorColor)
                    }
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                }
                val iv = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(bmp)
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height)
                    }
                }
                thumbWrap.addView(iv, FrameLayout.LayoutParams(dp(58), dp(58)))
                itemCol.addView(thumbWrap, lp(dp(64), dp(64)))
                itemCol.addView(text(BuiltInAvatars.NAMES[idx], 11f, if (selected) editorColor else mutedColor(),
                    if (selected) tfBold else tfRegular).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, 0)
                }, lp(dp(72), WRAP))
                clickable(itemCol) {
                    editorPhoto = bmp
                    editorPhotoChanged = true
                    rerenderFocusing("pe_avatar_$idx")
                }
                row.addView(itemCol, lp(WRAP, WRAP) { marginEnd = dp(6) })
            }
            scroller.addView(row)
            body.addView(scroller, lp(MATCH, WRAP))
        }
        val cinema = BuiltInAvatars.CINEMA_START until BuiltInAvatars.NAMES.size
        val cosmic = 0 until BuiltInAvatars.CINEMA_START
        when (editorAvatarTab) {
            "Cinema" -> {
                addBuiltInRow(cinema.first until cinema.first + 9)
                addBuiltInRow(cinema.first + 9..cinema.last)
            }
            "Cosmic" -> {
                addBuiltInRow(0 until 6)
                addBuiltInRow(6 until BuiltInAvatars.CINEMA_START)
            }
            else -> {
                addBuiltInRow(cinema)
                addBuiltInRow(cosmic)
            }
        }

        // Accent colour: preset swatches + custom picker
        val colorHead = hbox().apply { setPadding(dp(20), dp(18), dp(20), dp(8)) }
        colorHead.addView(text("Accent Colour", 16f, textColor(), tfBold), lp(0, WRAP) { weight = 1f })
        colorHead.addView(text(hexOf(editorColor), 13f, mutedColor(), Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)))
        body.addView(colorHead, lp(MATCH, WRAP))
        body.addView(text("Used for the avatar ring, your name and the initial when there's no photo", 13.5f, mutedColor(), tfRegular).apply {
            setPadding(dp(24), 0, dp(24), dp(12))
        })
        val swatches = hbox().apply { setPadding(dp(20), 0, dp(20), 0) }
        val customSelected = profileSwatches.none { Color.parseColor(it) == editorColor }
        for (hex in profileSwatches) {
            val c = Color.parseColor(hex)
            val selected = c == editorColor
            val sw = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (selected) setStroke(dp(3), textColor())
                }
                foreground = focusRingForeground(999)
                contentDescription = AppI18n.t("Colour") + " $hex"
                tag = "pe_color_$hex"
                if (selected) addView(icon(R.drawable.ic_check, 20, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            }
            clickable(sw) {
                editorColor = c
                rerenderFocusing("pe_color_$hex")
            }
            swatches.addView(sw, lp(0, dp(40)) { weight = 1f; marginEnd = dp(8) })
        }
        val customSw = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (customSelected) editorColor else raisedColor())
                setStroke(dp(if (customSelected) 3 else 1), if (customSelected) textColor() else outlineColor())
            }
            foreground = focusRingForeground(999)
            contentDescription = AppI18n.t("Pick any custom colour")
            tag = "pe_color_custom"
            addView(icon(R.drawable.ic_add, 20, if (customSelected) Color.WHITE else textColor()),
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        clickable(customSw) {
            showColorPicker("Pick Profile Colour", editorColor, profileSwatches) { c ->
                editorColor = c
                rerenderFocusing("pe_color_custom")
            }
        }
        swatches.addView(customSw, lp(0, dp(40)) { weight = 1f })
        body.addView(swatches)
        body.addView(text("Pick any custom colour", 12.5f, mutedColor(), tfRegular).apply {
            gravity = Gravity.END
            setPadding(dp(20), dp(6), dp(20), 0)
        }, lp(MATCH, WRAP))

        val save = text(if (isNew) "Create Profile" else "Save Changes", 16f, onAccentColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 999)
            clickable(this) { saveProfileEditor() }
        }
        body.addView(save, lp(MATCH, dp(52)) { setMargins(dp(20), dp(28), dp(20), 0) })
        body.addView(text("Cancel", 15f, textColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(Color.TRANSPARENT, 999)
            clickable(this) { editorReturn() }
        }, lp(MATCH, dp(48)) { setMargins(dp(20), dp(8), dp(20), 0) })
        if (!isNew) {
            val lastProfile = profiles.size <= 1
            body.addView(text("Delete profile", 15f, if (lastProfile) mutedColor() else Color.parseColor("#EF5350"), tfBold).apply {
                gravity = Gravity.CENTER
                background = interactiveBg(Color.TRANSPARENT, 999)
                clickable(this) {
                    if (profiles.size <= 1) {
                        Toast.makeText(this@CosmiStreamActivity, AppI18n.t("At least one profile must remain"), Toast.LENGTH_SHORT).show()
                    } else {
                        confirmDeleteProfile(editorOriginal!!)
                    }
                }
            }, lp(MATCH, dp(48)) { setMargins(dp(20), dp(4), dp(20), 0) })
            if (lastProfile) body.addView(text("At least one profile must remain", 12.5f, mutedColor(), tfRegular).apply {
                gravity = Gravity.CENTER
            }, lp(MATCH, WRAP))
        }

        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        backAction = { editorReturn() }
        rootContainer.removeAllViews()
        rootContainer.addView(root)
        val focusTag = editorFocusTag
        editorFocusTag = null
        if (focusTag != null) root.post { root.findViewWithTag<View>(focusTag)?.requestFocus() }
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
            // Library / watch history follow the profile to its new name.
            ProfileData.move(prefs, original, clean)
            ProfileData.moveAccounts(this, prefs, original, clean)
            if (dataProfile == original) dataProfile = clean
            if (activeProfile == clean) ProfileData.useAccountsOf(this, prefs, clean) // follow the renamed sign-ins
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
                if (profiles.size <= 1) {
                    Toast.makeText(this, AppI18n.t("At least one profile must remain"), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                profiles.remove(name)
                if (activeProfile == name) activeProfile = profiles.first()
                // Its Library / watch history go with it, so a later profile with this name starts empty.
                ProfileData.move(prefs, name, null)
                ProfileData.moveAccounts(this, prefs, name, null)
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
        val synopsis: TextView,
        val heightPx: Int
    )

    /** Hero items: popular titles with a backdrop, alternating movies and series (samples when offline). */
    private fun featuredItems(): List<ShowItem> = when (catalogState) {
        CatalogState.LOADING -> emptyList()
        CatalogState.FAILED -> sampleCatalog
        CatalogState.READY -> {
            val withArt = interleave(topMovies.filter { it.background != null }, topSeries.filter { it.background != null })
            (withArt.ifEmpty { interleave(topMovies, topSeries) }).take(8)
        }
    }

    private fun interleave(a: List<ShowItem>, b: List<ShowItem>): List<ShowItem> {
        val out = ArrayList<ShowItem>(a.size + b.size)
        val seen = HashSet<String>()
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let { if (seen.add(it.id)) out += it }
            b.getOrNull(i)?.let { if (seen.add(it.id)) out += it }
        }
        return out
    }

    /** Samples play directly; everything else opens details, where add-on streams are listed. */
    private fun playOrDetails(item: ShowItem) {
        if (item.streamUrl != null) openPlayerOverlay(item) else openDetailsView(item)
    }

    private fun buildHome(body: LinearLayout) {
        val tv = isAndroidTv()
        val heroHeight = if (tv) (screenH() * 0.66f).toInt().coerceIn(dp(360), dp(540))
            else (screenH() * 0.66f).toInt().coerceIn(dp(440), dp(700))
        heroItems = featuredItems()
        if (heroIndex !in heroItems.indices) heroIndex = 0
        tvHeroPreviewItem = null
        val hero = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val art = ArtView(this).setFade(bgColor(), if (tv) 0.36f else 0.38f, topScrim = true, leftScrim = tv)
        hero.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))

        if (!tv) {
            // Mobile top app bar: brand on the left, profile tile on the right (TV has these on the left rail).
            val appBar = hbox().apply { setPadding(dp(20), topInset + dp(12), dp(16), 0) }
            appBar.addView(ImageView(this).apply { setImageResource(R.drawable.ic_logo_dark) }, lp(dp(30), dp(30)))
            appBar.addView(text("CosmiStream", 18f, Color.WHITE, tfBold).apply { setPadding(dp(10), 0, 0, 0) }, lp(0, WRAP) { weight = 1f })
            val profileTile = avatar(activeProfile, 36, ring = false).apply { contentDescription = "Switch profile" }
            clickable(profileTile) { renderProfileGate(fromShell = true) }
            appBar.addView(profileTile)
            hero.addView(appBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        }

        val heroTextMaxW = if (tv) minOf((screenW() * 0.54f).toInt(), dp(580)) else MATCH
        val content = vbox().apply {
            setPadding(dp(if (tv) 88 else 22), 0, dp(22), dp(if (tv) 28 else 14))
            clipChildren = false
            clipToPadding = false
        }
        val segments = hbox().apply { setPadding(0, 0, dp(if (tv) 120 else 40), dp(if (tv) 14 else 18)) }
        val eyebrow = text("", if (tv) 12f else 12.5f, highlightColor(), tfBold).apply { letterSpacing = 0.16f }
        val title = text("", if (tv) 44f else 40f, Color.WHITE, tfBlack).apply {
            letterSpacing = -0.02f
            setLineSpacing(0f, 0.92f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, 0)
            setShadowLayer(dpf(16f), 0f, dpf(3f), Color.argb(170, 0, 0, 0))
        }
        val meta = text("", if (tv) 15f else 14.5f, withAlpha(Color.WHITE, 235), tfMedium).apply { setPadding(0, dp(12), 0, 0) }
        val synopsis = text("", if (tv) 15f else 14.5f, withAlpha(Color.WHITE, 205), tfRegular).apply {
            maxLines = if (tv) 3 else 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(10), dp(24), 0)
        }
        fun currentHeroItem(): ShowItem? = tvHeroPreviewItem ?: heroItems.getOrNull(heroIndex)

        val buttons = hbox().apply {
            setPadding(0, dp(if (tv) 22 else 18), 0, 0)
            clipChildren = false
            clipToPadding = false
        }
        val playBg = if (tv) Color.WHITE else accentColor()
        val playFg = if (tv) Color.BLACK else onAccentColor()
        val play = hbox().apply {
            gravity = Gravity.CENTER
            background = interactiveBg(playBg, if (tv) 10 else 14)
            setPadding(dp(if (tv) 28 else 22), 0, dp(if (tv) 30 else 24), 0)
        }
        play.addView(icon(R.drawable.ic_play, 24, playFg))
        play.addView(text("Play", 16f, playFg, tfBold).apply { setPadding(dp(8), 0, 0, 0) })
        clickable(play) { currentHeroItem()?.let { playOrDetails(it) } }
        applyTvFocusScale(play, 1.06f)

        val info = hbox().apply {
            gravity = Gravity.CENTER
            background = interactiveBg(Color.argb(if (tv) 56 else 70, 255, 255, 255), if (tv) 10 else 14,
                if (tv) withAlpha(Color.WHITE, 70) else null)
            setPadding(dp(if (tv) 22 else 18), 0, dp(if (tv) 24 else 20), 0)
        }
        info.addView(icon(R.drawable.ic_info, 22, Color.WHITE))
        info.addView(text("More info", 16f, Color.WHITE, tfBold).apply { setPadding(dp(8), 0, 0, 0) })
        clickable(info) { currentHeroItem()?.let { openDetailsView(it) } }
        applyTvFocusScale(info, 1.06f)

        buttons.addView(play, lp(WRAP, dp(50)))
        buttons.addView(info, lp(WRAP, dp(50)) { marginStart = dp(12) })

        if (tv) {
            val myListBtn = hbox().apply {
                gravity = Gravity.CENTER
                background = interactiveBg(Color.argb(56, 255, 255, 255), 10, withAlpha(Color.WHITE, 70))
                setPadding(dp(18), 0, dp(20), 0)
            }
            myListBtn.addView(icon(R.drawable.ic_add, 22, Color.WHITE))
            myListBtn.addView(text("Library", 15.5f, Color.WHITE, tfBold).apply { setPadding(dp(6), 0, 0, 0) })
            clickable(myListBtn) {
                currentHeroItem()?.let { it ->
                    toggleLibrary(it)
                    Toast.makeText(
                        this,
                        if (it.id in libraryIds) "Added ${it.title} to Library" else "Removed ${it.title} from Library",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            applyTvFocusScale(myListBtn, 1.06f)
            buttons.addView(myListBtn, lp(WRAP, dp(50)) { marginStart = dp(12) })
        }

        if (heroItems.isEmpty()) buttons.visibility = View.INVISIBLE

        content.addView(segments, lp(if (tv) dp(240) else MATCH, WRAP))
        content.addView(eyebrow)
        content.addView(title)
        content.addView(meta)
        content.addView(synopsis)
        content.addView(buttons)
        hero.addView(content, FrameLayout.LayoutParams(heroTextMaxW, WRAP, Gravity.BOTTOM or Gravity.START))

        val views = HeroViews(art, content, segments, eyebrow, title, meta, synopsis, heroHeight)
        tvHeroViews = if (tv) views else null
        bindHero(views, animate = false)

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (kotlin.math.abs(velocityX) < kotlin.math.abs(velocityY) || kotlin.math.abs(velocityX) < 600f) return false
                if (heroItems.isEmpty()) return false
                heroIndex = (heroIndex + if (velocityX < 0) 1 else -1).mod(heroItems.size)
                bindHero(views, animate = true)
                scheduleHeroRotation(views)
                return true
            }
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                currentHeroItem()?.let { openDetailsView(it) }
                return true
            }
        })
        hero.setOnTouchListener { _, ev -> detector.onTouchEvent(ev) }
        body.addView(hero, lp(MATCH, heroHeight))
        scheduleHeroRotation(views)

        if (latestVersion != null) body.addView(buildUpdateBanner())
        deepLinkNotice?.let { mediaId ->
            body.addView(text("Opened from link: $mediaId", 13f, accentColor(), tfMedium).apply {
                setPadding(dp(if (tv) 88 else 20), dp(12), dp(20), dp(4))
                background = interactiveBg(Color.TRANSPARENT, 8)
                clickable(this) { openDetailsView(itemForId(mediaId)) }
            })
        }
        catalogNotice()?.let { body.addView(it) }

        val continueItems = continueWatching()
        if (continueItems.isNotEmpty()) {
            body.addView(sectionTitle("Continue watching"))
            body.addView(continueRow(continueItems))
        }
        buildTraktHome(body)
        if (jellyfin != null) {
            val section = vbox()
            jfHomeSection = section
            if (jfHomeState == JfState.IDLE || (jfHomeStale && jfHomeState != JfState.LOADING)) loadJellyfinHome()
            buildJellyfinHome(section)
            body.addView(section)
        }
        val addonSec = vbox()
        addonHomeSection = addonSec
        buildAddonHomeSection(addonSec)
        body.addView(addonSec)
        if (customAddonUrls.isNotEmpty() && addonHomeRows.isEmpty() && addonHomeGen == 0) loadAddonHomeCatalogs()
        when (catalogState) {
            CatalogState.LOADING -> body.addView(loadingBlock("Loading popular titles from Cinemeta…"))
            CatalogState.FAILED -> {
                body.addView(sectionTitle("Sample films", "More") { switchTab(Tab.EXPLORE) })
                body.addView(posterRow(sampleCatalog))
            }
            CatalogState.READY -> {
                val topRated = (topMovies + topSeries)
                    .filter { (it.rating.toDoubleOrNull() ?: 0.0) > 0.0 }
                    .sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
                    .take(HOME_ROW_SIZE)
                if (topRated.isNotEmpty()) {
                    body.addView(sectionTitle(if (tv) "Top 10 Today" else "Top rated", "More") {
                        discoverType = "All"; discoverSort = "Top rated"; switchTab(Tab.EXPLORE)
                    })
                    body.addView(if (tv) top10Row(topRated.take(10)) else posterRow(topRated))
                }
                if (topSeries.isNotEmpty()) {
                    body.addView(sectionTitle("Popular series", "More") { discoverType = "Series"; discoverSort = "Popular"; switchTab(Tab.EXPLORE) })
                    body.addView(posterRow(topSeries.take(HOME_ROW_SIZE)))
                }
                if (topMovies.isNotEmpty()) {
                    body.addView(sectionTitle("Popular movies", "More") { discoverType = "Movies"; discoverSort = "Popular"; switchTab(Tab.EXPLORE) })
                    body.addView(posterRow(topMovies.take(HOME_ROW_SIZE)))
                }
            }
        }
    }

    /** Smoothly updates the TV billboard hero when D-pad focus moves across poster/continue cards (Prime/Max style). */
    private fun scheduleTvHeroPreview(item: ShowItem) {
        if (!isAndroidTv()) return
        val views = tvHeroViews ?: return
        tvHeroPreviewRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (isDestroyed || tvHeroViews !== views) return@Runnable
            if (tvHeroPreviewItem?.id == item.id) return@Runnable
            stopHeroRotation()
            tvHeroPreviewItem = item
            bindHeroItem(views, item, eyebrowText = if (item.typeKnown) item.type.uppercase() else "FEATURED", showSegments = false, animate = true)
        }
        tvHeroPreviewRunnable = r
        mainHandler.postDelayed(r, 200L)
    }

    private fun bindHeroItem(v: HeroViews, item: ShowItem, eyebrowText: String, showSegments: Boolean, animate: Boolean) {
        val apply = {
            v.art.setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            bindArt(v.art, item.background ?: item.poster, screenW(), v.heightPx)
            v.eyebrow.text = AppI18n.t(eyebrowText)
            v.title.text = item.title
            v.meta.text = metaLine(item)
            v.synopsis.text = item.synopsis
            if (!showSegments) {
                v.segments.visibility = View.INVISIBLE
            } else {
                v.segments.visibility = View.VISIBLE
            }
        }
        if (!animate) {
            apply()
            return
        }
        v.content.animate().alpha(0.15f).setDuration(110).withEndAction {
            apply()
            v.content.animate().alpha(1f).setDuration(190).start()
        }.start()
        v.art.animate().alpha(0.45f).setDuration(120).withEndAction {
            v.art.animate().alpha(1f).setDuration(240).start()
        }.start()
    }

    /** Persisted continue-watching entries (most recent first). */
    private fun continueWatching(): List<WatchRecord> = watchRecords.filter { it.percent in 1..94 }

    /** "Stop watching" on a Continue watching card: forget the saved resume point and drop it from Home. */
    private fun stopWatching(rec: WatchRecord) {
        watchRecords.removeAll { it.id == rec.id }
        saveWatchRecords()
        toast("Stopped watching ${rec.title}")
        if (screenTag == TAG_SHELL && activeTab == Tab.HOME) renderShell()
    }

    /** imdb id -> timestamp of newest activity dismissed via "Stop watching" on Up next on Trakt. */
    private fun upNextHiddenMap(): LinkedHashMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        val raw = prefs.getString("trakt_upnext_hidden", "").orEmpty()
        for (part in raw.split(';')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val k = part.substring(0, eq).trim()
            val v = part.substring(eq + 1).trim().toLongOrNull() ?: continue
            if (k.isNotEmpty()) out[k] = v
        }
        return out
    }

    private fun isUpNextHidden(u: TraktUpNext): Boolean {
        val at = upNextHiddenMap()[u.ref.imdb] ?: return false
        return u.updated <= at
    }

    /** "Stop watching" on an Up next on Trakt card: hide it locally and (for shows) in Trakt's progress too. */
    private fun stopWatchingUpNext(u: TraktUpNext) {
        val hidden = upNextHiddenMap()
        hidden[u.ref.imdb] = maxOf(u.updated, System.currentTimeMillis())
        val entries = hidden.entries.toList().takeLast(200)
        val encoded = entries.joinToString(";") { "${it.key}=${it.value}" }
        prefs.edit().putString("trakt_upnext_hidden", encoded).apply()
        if (u.ref.type == "series" && traktSignedIn() && Trakt.option(this, Trakt.KEY_UP_NEXT_HOME)) {
            Trakt.hideFromProgress(this, u.ref.imdb)
        }
        toast("Stopped watching ${u.title}")
        traktHomeSection?.takeIf { it.isAttachedToWindow }?.let { s -> rebuildKeepingFocus(s) { buildTraktHomeContent(s) } }
    }

    private fun stopWatchingCircle(title: String, tv: Boolean, onStop: () -> Unit): View = FrameLayout(this).apply {
        contentDescription = "Stop watching $title"
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(165, 0, 0, 0)) }
        addView(icon(R.drawable.ic_close, 16, Color.WHITE), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        setOnClickListener { onStop() }
        isClickable = true
        isFocusable = !tv
    }

    private fun metaLine(item: ShowItem, extra: List<String> = emptyList()): CharSequence {
        val parts = ArrayList<String>()
        if (item.rating.isNotBlank()) parts += "★ ${item.rating}"
        if (item.genre.isNotBlank()) parts += item.genre
        if (item.typeKnown) parts += AppI18n.t(item.type)
        val year = item.releaseInfo.ifBlank { if (item.year > 0) item.year.toString() else "" }
        if (year.isNotBlank()) parts += year
        parts += extra.filter { it.isNotBlank() }
        val plain = parts.joinToString("  ·  ")
        return android.text.SpannableString(plain).apply {
            if (plain.startsWith("★")) {
                setSpan(android.text.style.ForegroundColorSpan(highlightColor()), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun buildAddonHomeSection(container: LinearLayout) {
        container.removeAllViews()
        for ((title, items) in addonHomeRows) {
            if (items.isEmpty()) continue
            container.addView(sectionTitle(title))
            container.addView(posterRow(items))
        }
    }

    private fun loadAddonHomeCatalogs() {
        val gen = ++addonHomeGen
        val urls = customAddonUrls.toList()
        if (urls.isEmpty()) {
            addonHomeRows = emptyList()
            addonHomeSection?.takeIf { it.isAttachedToWindow }?.let { s -> rebuildKeepingFocus(s) { buildAddonHomeSection(s) } }
            return
        }
        runNet {
            val built = ArrayList<Pair<String, List<ShowItem>>>()
            for (u in urls) {
                if (gen != addonHomeGen || built.size >= 16) break
                val rows = runCatching { AddonMarketplace.fetchAddonCatalogRows(u, maxCatalogs = 4) }.getOrNull().orEmpty()
                for (r in rows) {
                    if (built.size >= 16) break
                    val items = r.items.map { m ->
                        val si = ShowItem(
                            id = m.id,
                            title = m.name,
                            type = m.type,
                            year = m.year,
                            rating = m.rating,
                            genre = m.genre,
                            synopsis = m.description,
                            poster = m.poster,
                            background = m.background,
                            typeKnown = true
                        )
                        if (m.id !in knownItems) knownItems[m.id] = si
                        si
                    }
                    if (items.isNotEmpty()) {
                        val heading = if (r.title.equals(r.addonName, true)) r.title else "${r.title} · ${r.addonName}"
                        built += heading to items
                    }
                }
            }
            mainHandler.post {
                if (isDestroyed || gen != addonHomeGen) return@post
                addonHomeRows = built
                addonHomeSection?.takeIf { it.isAttachedToWindow }?.let { s ->
                    rebuildKeepingFocus(s) { buildAddonHomeSection(s) }
                }
            }
        }
    }

    private fun bindHero(v: HeroViews, animate: Boolean) {
        val items = heroItems
        if (items.isEmpty()) {
            v.art.setArt(blend(bgColor(), accentColor(), 0.22f), bgColor(), "cosmistream".hashCode())
            bindArt(v.art, null, 0, 0)
            v.eyebrow.text = "CINEMETA"
            v.title.text = AppI18n.t(if (catalogState == CatalogState.LOADING) "Loading…" else "Nothing to show")
            v.meta.text = ""
            v.synopsis.text = AppI18n.t(if (catalogState == CatalogState.LOADING) "Fetching popular movies and series." else "")
            v.segments.removeAllViews()
            return
        }
        val idx = heroIndex.mod(items.size)
        val item = items[idx]
        val apply = {
            v.art.setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            bindArt(v.art, item.background ?: item.poster, screenW(), v.heightPx)
            v.eyebrow.text = AppI18n.t("FEATURED  ·  ${idx + 1} / ${items.size}")
            v.title.text = item.title
            v.meta.text = metaLine(item)
            v.synopsis.text = item.synopsis
            v.segments.removeAllViews()
            for (i in items.indices) {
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
                if (heroItems.isEmpty()) return
                heroIndex = (heroIndex + 1).mod(heroItems.size)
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
        tvHeroPreviewRunnable?.let { mainHandler.removeCallbacks(it) }
        tvHeroPreviewRunnable = null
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
        bar.addView(pill("Update", primary = true) {
            val ver = latestVersion
            val url = latestApkUrl
            if (ver != null && url != null) startAndroidUpdate(ver, url) else openUrl(latestReleaseUrl)
        })
        val dismiss = icon(R.drawable.ic_close, 18, mutedColor()).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = interactiveBg(Color.TRANSPARENT, 999)
            contentDescription = AppI18n.t("Dismiss")
            clickable(this) {
                latestVersion?.let { prefs.edit().putString("dismissed_update_version", it).apply() }
                latestVersion = null
                rerender()
            }
        }
        bar.addView(dismiss, lp(dp(34), dp(34)) { marginStart = dp(4) })
        return bar
    }

    /** Stremio-style single-line card metadata: "★ 7.5  •  2022  •  Drama, Mystery, Sci-Fi" (never trailing bullets). */
    private fun cardMetaLine(item: ShowItem, fallback: String? = null): String {
        val parts = ArrayList<String>()
        if (item.rating.isNotBlank()) parts += "★ ${item.rating.trim()}"
        val yearStr = if (item.year > 0) item.year.toString() else item.releaseInfo.trim().take(4).takeIf { it.all(Char::isDigit) }.orEmpty()
        if (yearStr.isNotBlank()) parts += yearStr
        if (item.genre.isNotBlank()) parts += item.genre.trim()
        else if (parts.isEmpty() && !fallback.isNullOrBlank()) parts += fallback.trim()
        else if (parts.isEmpty() && item.typeKnown) parts += item.type
        return parts.joinToString("  •  ")
    }

    /** Number of remaining regular episodes after (season, episode) when Cinemeta metadata is loaded, else 0. */
    private fun remainingEpisodesCount(item: ShowItem, season: Int, episode: Int): Int {
        if (!item.isSeries || season <= 0 || episode <= 0 || item.videos.isEmpty()) return 0
        val now = java.time.Instant.now()
        return item.videos.count { v ->
            v.season > 0 && v.episode > 0 &&
                (v.season > season || (v.season == season && v.episode > episode)) &&
                (v.released == null || ReleaseTexts.parseInstant(v.released)?.isAfter(now) != true)
        }
    }

    /** Stremio-style stacked "+N" episode count badge: warm gold in Cosmic Epoch (red-giant), theme accent in other themes. */
    private fun stackedCountBadge(count: Int): View {
        val wrap = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val badgeBase = if (activeTheme.id == "red-giant") highlightColor() else accentColor()
        val badgeTint = blend(badgeBase, Color.WHITE, 0.30f)
        val badgeText = if (isLight(badgeTint)) Color.parseColor("#12141A") else Color.WHITE
        val back = text("+$count", 12.5f, Color.TRANSPARENT, tfBold).apply {
            background = rounded(withAlpha(blend(badgeBase, Color.WHITE, 0.24f), 115), 6)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val label = text("+$count", 12.5f, badgeText, tfBold).apply {
            background = rounded(withAlpha(badgeTint, 215), 6)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        wrap.addView(back, FrameLayout.LayoutParams(WRAP, WRAP).apply {
            setMargins(dp(4), 0, 0, dp(4))
        })
        wrap.addView(label, FrameLayout.LayoutParams(WRAP, WRAP).apply {
            setMargins(0, dp(4), dp(4), 0)
        })
        return wrap
    }

    /** Stremio-style side-by-side landscape card caption: crisp white title on left (up to 2 lines),
     *  with "★ rating • year" over "genres" aligned neatly on the right. */
    private fun stremioLandscapeCaption(item: ShowItem, widthPx: Int, fallback: String? = null, tv: Boolean = isAndroidTv()): View {
        val row = hbox().apply {
            gravity = Gravity.TOP
            setPadding(dp(2), dp(9), dp(2), dp(4))
        }
        val titleView = text(item.title, if (tv) 14.5f else 15f, textColor(), tfBold).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.08f)
        }
        val topMetaParts = ArrayList<String>()
        if (item.rating.isNotBlank()) topMetaParts += "★ ${item.rating.trim()}"
        val yearStr = if (item.year > 0) item.year.toString() else item.releaseInfo.trim().take(5)
        if (yearStr.isNotBlank()) topMetaParts += yearStr
        val topMeta = topMetaParts.joinToString("  •  ")
        val bottomMeta = item.genre.trim().ifBlank { fallback.orEmpty().trim() }

        if (topMeta.isEmpty() && bottomMeta.isEmpty()) {
            row.addView(titleView, lp(widthPx - dp(4), WRAP))
            return row
        }
        row.addView(titleView, lp(0, WRAP) { weight = 1.08f })
        val right = vbox().apply { setPadding(dp(10), dp(1), 0, 0) }
        if (topMeta.isNotEmpty()) {
            right.addView(text(topMeta, if (tv) 12f else 12.5f, mutedColor(), tfRegular).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        if (bottomMeta.isNotEmpty()) {
            right.addView(text(bottomMeta, if (tv) 12f else 12.5f, mutedColor(), tfRegular).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                if (topMeta.isNotEmpty()) setPadding(0, dp(3), 0, 0)
            })
        }
        row.addView(right, lp(0, WRAP) { weight = 0.92f })
        return row
    }

    /** Keep-watching cards: 16:9 art with stacked gold "+N" badge, episode pill, progress edge, and Stremio side-by-side caption. */
    private fun continueRow(records: List<WatchRecord>): View {
        val tv = isAndroidTv()
        val startPad = dp(if (tv && activeTab == Tab.HOME) 88 else 20)
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            clipChildren = false
            setPadding(startPad, dp(if (tv) 10 else 0), dp(24), dp(if (tv) 14 else 0))
        }
        val row = hbox().apply {
            gravity = Gravity.TOP
            clipChildren = false
            clipToPadding = false
        }
        val w = if (tv) dp(268) else minOf((screenW() * 0.6f).toInt(), dp(320))
        val h = (w * 0.5625f).toInt()
        val radius = if (tv) 12 else 14
        for (rec in records) {
            val item = itemForId(rec.id, rec.type, rec.title, rec.poster, rec.background)
                .copy(epCode = rec.epCode, epTitle = rec.epTitle, progress = rec.percent)
            val col = vbox().apply {
                contentDescription = item.title
                clipChildren = false
                clipToPadding = false
            }
            val art = FrameLayout(this).apply {
                foreground = focusRingForeground(radius)
                isDuplicateParentStateEnabled = true
            }
            val artView = ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
                .setFade(Color.argb(180, 0, 0, 0), 0.55f)
                .setCornerRadius(dpf(radius.toFloat()))
            art.addView(artView, FrameLayout.LayoutParams(MATCH, MATCH))
            bindArt(artView, rec.background ?: item.background ?: rec.poster ?: item.poster, w, h)
            art.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(145, 0, 0, 0)) }
                addView(icon(R.drawable.ic_play, 22, Color.WHITE), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            art.addView(stopWatchingCircle(item.title, tv) { stopWatching(rec) },
                FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.START).apply {
                    setMargins(dp(10), dp(10), 0, 0)
                })
            val remEps = remainingEpisodesCount(item, rec.season, rec.episode)
            if (remEps > 0) {
                art.addView(stackedCountBadge(remEps),
                    FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
                        setMargins(0, dp(8), dp(10), 0)
                    })
            }
            shortEp(rec.epCode)?.let { epPill ->
                art.addView(text(epPill, 11.5f, Color.WHITE, tfBold).apply {
                    background = rounded(Color.argb(175, 10, 12, 18), 8)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply {
                    setMargins(dp(10), 0, 0, dp(16))
                })
            }
            art.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = rec.percent
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 70))
            }, FrameLayout.LayoutParams(MATCH, dp(3), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(8)) })
            col.addView(art, lp(w, h))
            val fallbackMeta = listOfNotNull(shortEp(rec.epCode), "${rec.minutesLeft}m left").joinToString("  •  ")
            col.addView(stremioLandscapeCaption(item, w, fallbackMeta, tv), lp(w, WRAP))
            // Samples resume in the player; other titles open details on the saved episode to pick a stream.
            clickable(col) { playOrDetails(item) }
            if (tv) {
                applyTvFocusScale(col, 1.08f) { focused -> if (focused) scheduleTvHeroPreview(item) }
            } else {
                col.background = interactiveBg(Color.TRANSPARENT, radius)
            }
            col.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle(item.title)
                    .setItems(arrayOf("Open details", "Stop watching")) { _, which ->
                        if (which == 0) openDetailsView(item) else stopWatching(rec)
                    }
                    .show()
                true
            }
            row.addView(col, lp(w, WRAP) { marginEnd = dp(if (tv) 18 else 14) })
        }
        hsv.addView(row)
        return hsv
    }

    /** Netflix-style Top 10 row for Android TV: giant rank numeral beside each 2:3 cinema poster. */
    private fun top10Row(items: List<ShowItem>): View {
        val startPad = dp(if (activeTab == Tab.HOME) 88 else 24)
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            clipChildren = false
            setPadding(startPad, dp(12), dp(28), dp(16))
        }
        val row = hbox().apply {
            gravity = Gravity.BOTTOM
            clipChildren = false
            clipToPadding = false
        }
        val w = dp(148)
        val h = (w * 1.5f).toInt()
        items.forEachIndexed { idx, item ->
            val rank = idx + 1
            val slot = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            val num = text(rank.toString(), if (rank >= 10) 74f else 90f, withAlpha(textColor(), 58), tfBlack).apply {
                letterSpacing = -0.06f
                includeFontPadding = false
            }
            slot.addView(num, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply {
                bottomMargin = dp(-8)
            })
            val card = posterCard(item, w)
            val leftOffset = dp(if (rank >= 10) 56 else 40)
            slot.addView(card, FrameLayout.LayoutParams(w, WRAP, Gravity.TOP or Gravity.START).apply {
                marginStart = leftOffset
            })
            row.addView(slot, lp(w + leftOffset, WRAP) { marginEnd = dp(20) })
        }
        hsv.addView(row)
        return hsv
    }

    private fun posterRow(items: List<ShowItem>): View {
        val tv = isAndroidTv()
        val startPad = dp(if (tv && activeTab == Tab.HOME) 88 else if (tv) 24 else 20)
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            clipChildren = false
            setPadding(startPad, dp(if (tv) 12 else 0), dp(if (tv) 28 else 8), dp(if (tv) 16 else 0))
        }
        val row = hbox().apply {
            gravity = Gravity.TOP
            clipChildren = false
            clipToPadding = false
        }
        val w = dp(if (tv) 152 else 128)
        val gap = dp(if (tv) 18 else 12)
        for (item in items) {
            row.addView(posterCard(item, w), lp(w, WRAP) { marginEnd = gap })
        }
        hsv.addView(row)
        return hsv
    }

    /** 2:3 poster with Stremio-style 2-line title + "★ rating • year • genres" caption below. */
    private fun posterCard(item: ShowItem, widthPx: Int): View {
        val tv = isAndroidTv()
        val radius = if (tv) 12 else 14
        val artH = (widthPx * 1.5f).toInt()
        val col = vbox().apply {
            contentDescription = item.title
            clipChildren = false
            clipToPadding = false
        }
        val card = FrameLayout(this).apply {
            foreground = focusRingForeground(radius)
            isDuplicateParentStateEnabled = true
        }
        val art = ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            .setFade(Color.argb(200, 0, 0, 0), 0.55f)
            .setCornerRadius(dpf(radius.toFloat()))
        card.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        val scale = widthPx / dpf(128f)
        // Title wordmark over the generated art; hidden once the real poster (which carries its own title) shows.
        val wordmark = text(item.title.uppercase(), 17f * scale, Color.WHITE, tfBlack)
        card.addView(wordmark.apply {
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
        traktPosterBadge(card, item)
        bindArt(art, item.poster, widthPx, artH) {
            wordmark.visibility = View.GONE
            art.setFade(Color.argb(90, 0, 0, 0), 0.8f)
        }
        val watched = progressFor(item)
        if (watched in 1..99) {
            card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = watched
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 70))
            }, FrameLayout.LayoutParams(MATCH, dp(4), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(6)) })
        }
        col.addView(card, lp(widthPx, artH))
        col.addView(text(item.title, if (tv) 14f else 13.5f, textColor(), tfBold).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), dp(8), dp(2), 0)
        }, lp(widthPx, WRAP))
        val metaText = cardMetaLine(item)
        if (metaText.isNotEmpty()) {
            col.addView(text(metaText, if (tv) 12f else 11.5f, mutedColor(), tfRegular).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(2), dp(2), dp(2))
            }, lp(widthPx, WRAP))
        }
        applyTvFocusScale(col, 1.09f) { focused ->
            if (focused && activeTab == Tab.HOME) scheduleTvHeroPreview(item)
        }
        clickable(col) { openDetailsView(item) }
        return col
    }

    private fun posterGrid(items: List<ShowItem>): View {
        val tv = isAndroidTv()
        val sidePad = dp(20)
        val gap = dp(if (tv) 16 else 12)
        val availW = contentWidthPx()
        val widthDp = availW / resources.displayMetrics.density
        val cols = maxOf(3, (widthDp / (if (tv) 165f else 150f)).toInt())
        val cellW = (availW - sidePad * 2 - gap * (cols - 1)) / cols
        val grid = vbox().apply {
            clipChildren = false
            clipToPadding = false
            setPadding(sidePad, dp(8), sidePad, dp(8))
        }
        for (chunk in items.chunked(cols)) {
            val row = hbox().apply {
                gravity = Gravity.TOP
                clipChildren = false
                clipToPadding = false
            }
            for ((i, item) in chunk.withIndex()) {
                row.addView(posterCard(item, cellW), lp(cellW, WRAP) { if (i > 0) marginStart = gap })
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
                        setColor(if (isAndroidTv()) withAlpha(accentColor(), 88) else Color.TRANSPARENT)
                        cornerRadii = radii
                        setStroke(dp(if (isAndroidTv()) 3 else 2), if (isAndroidTv()) Color.WHITE else accentColor())
                    })
                }
                setPadding(dp(12), 0, dp(12), 0)
            }
            if (on) seg.addView(icon(R.drawable.ic_check, 18, textColor()), lp(dp(18), dp(18)) { marginEnd = dp(6) })
            seg.addView(text(AppI18n.t(opt), 14f, textColor(), tfMedium))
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

    /** Browse source for Explore: the Cinemeta catalogs (popularity order) or the samples when offline. */
    private fun discoverBase(): List<ShowItem> = when (catalogState) {
        CatalogState.READY -> interleave(topMovies, topSeries)
        CatalogState.FAILED -> sampleCatalog
        CatalogState.LOADING -> emptyList()
    }

    private fun filteredDiscover(source: List<ShowItem>): List<ShowItem> {
        var items = source.filter {
            when (discoverType) {
                "Movies" -> it.typeKnown && !it.isSeries
                "Series" -> it.isSeries
                else -> true
            }
        }
        if (discoverGenre != "All") items = items.filter { discoverGenre in it.genres || it.genre == discoverGenre }
        return when (discoverSort) {
            "Top rated" -> items.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            "Newest" -> items.sortedByDescending { it.year }
            "Title" -> items.sortedBy { it.title.lowercase() }
            else -> items
        }
    }

    private fun searchKey(query: String) = discoverType + "|" + query.trim().lowercase()

    /** Debounced Cinemeta search for [query] in the current type filter; [onDone] runs on the main thread. */
    private fun scheduleSearch(query: String, onDone: () -> Unit) {
        searchRunnable?.let { mainHandler.removeCallbacks(it) }
        val key = searchKey(query)
        val types = when (discoverType) {
            "Movies" -> listOf("movie")
            "Series" -> listOf("series")
            else -> listOf("movie", "series")
        }
        val r = Runnable {
            searchRunnable = null
            runNet {
                val results = types.map { t -> runCatching { Cinemeta.search(t, query, USER_AGENT) } }
                mainHandler.post {
                    if (isDestroyed) return@post
                    val ok = results.mapNotNull { it.getOrNull() }
                    if (ok.isEmpty()) {
                        val err = results.firstNotNullOfOrNull { it.exceptionOrNull() }
                        searchErrors[key] = err?.let { friendlyError(it) } ?: "Search failed"
                    } else {
                        val lists = ok.map { metas -> metas.map { m -> remember(showItemFrom(m, knownItems[m.id], full = false)) } }
                        val merged = if (lists.size == 2) interleave(lists[0], lists[1]) else lists[0]
                        searchErrors.remove(key)
                        searchCache.remove(key)
                        searchCache[key] = merged
                        while (searchCache.size > 40) searchCache.remove(searchCache.keys.first())
                    }
                    onDone()
                }
            }
        }
        searchRunnable = r
        mainHandler.postDelayed(r, SEARCH_DEBOUNCE_MS)
    }

    private fun buildSearch(body: LinearLayout) {
        pageHeader(body, "Discover", showBack = false)

        // Material search bar: full-radius container, leading search icon, trailing clear.
        val searchBg = if (activeTheme.id == "red-giant") Color.parseColor("#240B11") else blend(bgColor(), surfaceColor(), 0.95f)
        val searchStroke = if (activeTheme.id == "red-giant") withAlpha(accentColor(), 110) else null
        val field = hbox().apply {
            background = rounded(searchBg, 999, strokeColor = searchStroke, strokeDp = 1)
            setPadding(dp(16), 0, dp(6), 0)
        }
        field.addView(icon(R.drawable.ic_search, 24, textColor()))
        val input = EditText(this).apply {
            hint = if (jellyfin != null) "Search movies, series and your Jellyfin" else "Search movies and series"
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
        // region official sources: YouTube entry
        val ytEntry = hbox().apply {
            background = interactiveBg(surfaceColor(), 16)
            setPadding(dp(16), dp(12), dp(12), dp(12))
        }
        ytEntry.addView(icon(R.drawable.ic_play, 24, accentColor()))
        val ytCol = vbox().apply { setPadding(dp(14), 0, 0, 0) }
        ytCol.addView(text("YouTube", 16f, textColor(), tfBold))
        ytCol.addView(text("Search, trending, subscriptions — no ads, SponsorBlock", 13f, mutedColor(), tfRegular).apply { setPadding(0, dp(2), 0, 0) })
        ytEntry.addView(ytCol, lp(0, WRAP) { weight = 1f })
        ytEntry.addView(chevron())
        clickable(ytEntry) { startActivity(Intent(this, YouTubeActivity::class.java)) }
        body.addView(ytEntry, lp(MATCH, WRAP) { setMargins(dp(20), 0, dp(20), dp(16)) })
        // endregion

        catalogNotice()?.let { body.addView(it, lp(MATCH, WRAP) { setMargins(dp(18), 0, dp(18), dp(16)) }) }

        body.addView(filterBar(
            segmented(listOf("All", "Movies", "Series"), discoverType) { discoverType = it; renderShell() },
            sortChip(discoverSort, listOf("Popular", "Top rated", "Newest", "Title")) { discoverSort = it; renderShell() }
        ))
        val genreCounts = HashMap<String, Int>()
        for (item in discoverBase()) for (g in item.genres) genreCounts[g] = (genreCounts[g] ?: 0) + 1
        val topGenres = genreCounts.entries.sortedByDescending { it.value }.take(14).map { it.key }.toMutableList()
        if (discoverGenre != "All" && discoverGenre !in topGenres) topGenres += discoverGenre
        val genres = listOf("All") + topGenres.sorted()
        body.addView(chipRow(*genres.map { g ->
            filterChip(g, g == discoverGenre) { discoverGenre = g; renderShell() }
        }.toTypedArray()))

        val results = vbox()
        val jfSection = vbox()
        fun refresh() {
            results.removeAllViews()
            val q = searchQuery.trim()
            if (q.isNotEmpty() && jellyfin != null) {
                results.addView(jfSection)
                buildJfSearchSection(jfSection, q, discoverType) {
                    screenTag == TAG_SHELL && activeTab == Tab.EXPLORE && searchQuery.trim() == q
                }
            }
            if (q.isEmpty()) {
                if (catalogState == CatalogState.LOADING) {
                    results.addView(loadingBlock("Loading catalog from Cinemeta…"))
                    return
                }
                val items = filteredDiscover(discoverBase())
                if (items.isEmpty()) {
                    results.addView(emptyState(R.drawable.ic_search, "No results", "Try a different type or clear the filters."))
                } else {
                    results.addView(posterGrid(items))
                }
                return
            }
            val key = searchKey(q)
            val cached = searchCache[key]
            val error = searchErrors[key]
            when {
                cached != null -> {
                    val items = filteredDiscover(cached)
                    if (items.isEmpty()) {
                        results.addView(emptyState(R.drawable.ic_search, "No results", "Cinemeta found nothing for \"$q\"."))
                    } else {
                        results.addView(posterGrid(items))
                    }
                }
                error != null -> {
                    // Offline: say so, offer Retry, and still show local matches (samples and titles seen earlier).
                    results.addView(emptyState(R.drawable.ic_search, "Search unavailable", "$error. Check your connection and try again."))
                    results.addView(pill("Retry", primary = true) {
                        searchErrors.remove(key)
                        images.clearFailures()
                        refresh()
                    }, lp(WRAP, WRAP) { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(16) })
                    val local = filteredDiscover((sampleCatalog + knownItems.values).distinctBy { it.id }
                        .filter { it.title.contains(q, ignoreCase = true) })
                    if (local.isNotEmpty()) {
                        results.addView(sectionTitle("Saved on this device"))
                        results.addView(posterGrid(local))
                    }
                }
                else -> {
                    results.addView(loadingBlock("Searching Cinemeta…"))
                    scheduleSearch(q) {
                        // Apply only if Explore still shows this query.
                        if (results.isAttachedToWindow && screenTag == TAG_SHELL && activeTab == Tab.EXPLORE && searchQuery.trim() == q) refresh()
                    }
                }
            }
        }
        refresh()
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val next = s?.toString().orEmpty()
                if (next == searchQuery) return
                searchQuery = next
                clear.visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                refresh()
            }
        })
        clickable(clear) { input.setText("") }
        body.addView(results)
    }

    /** Unified watch history (Trakt + alternative trackers + local watchedIds) for Library display. */
    private fun allWatchHistory(): LinkedHashMap<String, TraktHistoryItem> {
        val map = LinkedHashMap<String, TraktHistoryItem>()
        fun merge(h: TraktHistoryItem) {
            val prev = map[h.imdb]
            map[h.imdb] = if (prev == null) h else TraktHistoryItem(
                imdb = h.imdb,
                type = if (prev.type == "series" || h.type == "series") "series" else "movie",
                title = if (prev.title != prev.imdb) prev.title else h.title,
                year = if (prev.year > 0) prev.year else h.year,
                lastWatchedAt = maxOf(prev.lastWatchedAt, h.lastWatchedAt),
                watchedEpisodes = maxOf(prev.watchedEpisodes, h.watchedEpisodes)
            )
        }
        val tw = Trakt.watched(this)
        for (h in tw.history) merge(h)
        // Fallback for Trakt caches written before history metadata was stored
        for (imdb in tw.movies) {
            if (imdb !in map && MediaRef.isImdb(imdb)) {
                val k = knownItems[imdb]
                merge(TraktHistoryItem(imdb, "movie", k?.title ?: imdb, k?.year ?: 0, 0L, 1))
            }
        }
        for ((imdb, eps) in tw.episodes) {
            if (imdb !in map && MediaRef.isImdb(imdb)) {
                val k = knownItems[imdb]
                merge(TraktHistoryItem(imdb, "series", k?.title ?: imdb, k?.year ?: 0, tw.showsLastWatched[imdb] ?: 0L, eps.size))
            }
        }
        for (h in Trackers.history(this)) merge(h)
        // Local watchedIds
        val localSeriesEps = LinkedHashMap<String, Int>()
        for (k in watchedIds) {
            val c = k.indexOf(':')
            if (c > 0) {
                val sid = k.substring(0, c)
                if (MediaRef.isImdb(sid)) localSeriesEps[sid] = (localSeriesEps[sid] ?: 0) + 1
            } else if (MediaRef.isImdb(k)) {
                val item = knownItems[k]
                merge(TraktHistoryItem(k, if (item?.isSeries == true) "series" else "movie", item?.title ?: k, item?.year ?: 0, 0L, 1))
            }
        }
        for ((sid, cnt) in localSeriesEps) {
            val item = knownItems[sid]
            merge(TraktHistoryItem(sid, "series", item?.title ?: sid, item?.year ?: 0, 0L, cnt))
        }
        val sorted = map.values.sortedByDescending { it.lastWatchedAt }
        val ordered = LinkedHashMap<String, TraktHistoryItem>()
        for (h in sorted) ordered[h.imdb] = h
        return ordered
    }

    private fun buildLibrary(body: LinearLayout) {
        pageHeader(body, "Library", showBack = false)
        buildLocalSection(body)
        if (jellyfin != null) {
            val section = vbox()
            jfLibSection = section
            if (jfHomeState == JfState.IDLE) loadJellyfinHome()
            buildJellyfinLibrarySection(section)
            body.addView(section)
        }
        body.addView(hbox().apply {
            setPadding(dp(20), 0, dp(20), dp(10))
            addView(segmented(listOf("All", "History", "Watchlist"), libraryScope) { libraryScope = it; renderShell() })
        })
        body.addView(filterBar(
            segmented(listOf("All", "Movies", "Series"), libraryFilter) { libraryFilter = it; renderShell() },
            sortChip(librarySort, listOf("Recent", "Title", "Rating", "Year")) { librarySort = it; renderShell() }
        ))
        val historyMap = allWatchHistory()
        val candidateIds = LinkedHashSet<String>()
        when (libraryScope) {
            "History" -> candidateIds.addAll(historyMap.keys)
            "Watchlist" -> candidateIds.addAll(libraryIds)
            else -> {
                candidateIds.addAll(libraryIds)
                candidateIds.addAll(historyMap.keys)
            }
        }
        val missing = ArrayList<ShowItem>()
        val all = candidateIds.map { id ->
            val known = knownItems[id]
            val hist = historyMap[id]
            when {
                known != null -> known
                hist != null -> {
                    val stub = ShowItem(
                        id = hist.imdb,
                        title = hist.title,
                        type = if (hist.type == "series") "Series" else "Movie",
                        year = hist.year,
                        rating = "",
                        genre = "",
                        synopsis = "",
                        poster = "https://images.metahub.space/poster/medium/${hist.imdb}/img",
                        typeKnown = true
                    )
                    knownItems[id] = stub
                    stub
                }
                else -> itemForId(id, poster = if (MediaRef.isImdb(id)) "https://images.metahub.space/poster/medium/$id/img" else null)
                    .also { missing += it }
            }
        }
        var items = all.filter {
            when (libraryFilter) {
                "Movies" -> it.typeKnown && !it.isSeries
                "Series" -> it.isSeries
                else -> true
            }
        }
        val lastWatched = watchRecords.associate { it.id to it.updated }
        items = when (librarySort) {
            "Title" -> items.sortedBy { it.title.lowercase() }
            "Rating" -> items.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            "Year" -> items.sortedByDescending { it.year }
            else -> items.sortedWith(
                compareByDescending<ShowItem> { maxOf(historyMap[it.id]?.lastWatchedAt ?: 0L, lastWatched[it.id] ?: 0L) }
                    .thenBy { it.title.lowercase() }
            )
        }
        if (items.isEmpty()) {
            val emptyMsg = when (libraryScope) {
                "History" -> "No watch history yet. Connect a tracker in Settings → Trackers, or mark titles watched."
                "Watchlist" -> "Titles you add from a details page show up in $activeProfile's watchlist."
                else -> "Nothing here yet. Add titles with + or connect a tracker in Settings → Trackers."
            }
            body.addView(emptyState(R.drawable.ic_library, "Nothing here yet", emptyMsg))
        } else {
            body.addView(posterGrid(items))
        }
        for (stub in missing.take(20)) {
            fetchMeta(stub) { full, _ ->
                if (full == null) return@fetchMeta
                // Coalesce several arrivals into one re-render, and only while the library is on screen.
                mainHandler.removeCallbacks(libraryRefresh)
                mainHandler.postDelayed(libraryRefresh, 150L)
            }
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

    private fun formatAirDate(iso: String?): String {
        if (iso.isNullOrBlank() || iso.length < 10) return ""
        return runCatching {
            val utc = java.util.TimeZone.getTimeZone("UTC")
            val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = utc }
                .parse(iso.substring(0, 10)) ?: return ""
            val label = java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.getDefault()).apply { timeZone = utc }.format(date)
            if (date.time > System.currentTimeMillis()) "Upcoming · $label" else label
        }.getOrDefault("")
    }

    /**
     * Full-screen details: backdrop with a left-aligned title block, actions, episodes and streams.
     * Renders immediately from what is known, then fills in Cinemeta meta (description, cast, real seasons and
     * episodes) in place, so focus and scroll position survive. [selectedEp] is the (season, episode) whose
     * streams are listed; it defaults to the resume episode, then the first episode once meta arrives.
     */
    private fun openDetailsView(start: ShowItem, selectedEp: Pair<Int, Int>? = null) {
        resetTransientState()
        // A stream is likely picked next: get the shared torrent session's DHT going now (only for people who
        // stream torrents, so there is no BitTorrent traffic for those who never do).
        if (prefs.getBoolean("torrent_used", false)) TorrentStreamer.warmUp()
        val known = knownItems[start.id]
        // Richest copy we have, keeping the per-entry resume state (episode, progress) from [start].
        var item = if (known != null) {
            known.copy(epCode = start.epCode, epTitle = start.epTitle, progress = start.progress,
                streamUrl = known.streamUrl ?: start.streamUrl)
        } else start
        // Unique per render, so callbacks from an earlier visit to the same title never touch this screen.
        val tag = "details:${item.id}#${++detailsSerial}"
        screenTag = tag
        var selected: Pair<Int, Int>? = selectedEp ?: parseEp(item.epCode)
        var shownSeason: Int? = selected?.first
        var metaError: String? = null
        var streamToken = 0
        lateinit var renderEpisodes: (Boolean) -> Unit
        lateinit var loadMeta: () -> Unit
        rerender = { openDetailsView(item, selected) }
        applySystemBarAppearance(lightContent = true)

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val col = vbox()

        val tv = isAndroidTv()
        val backdropH = if (tv) (screenH() * 0.62f).toInt().coerceIn(dp(360), dp(540))
            else (screenH() * 0.52f).toInt().coerceIn(dp(360), dp(560))
        val backdrop = FrameLayout(this)
        val backdropArt = ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
            .setFade(bgColor(), 0.35f, topScrim = true, leftScrim = tv)
        backdrop.addView(backdropArt, FrameLayout.LayoutParams(MATCH, MATCH))
        val titleBlock = vbox().apply {
            setPadding(dp(if (tv) 44 else 20), 0, dp(if (tv) 44 else 20), dp(if (tv) 20 else 4))
        }
        val eyebrowView = text("", 12.5f, highlightColor(), tfBold).apply { letterSpacing = 0.14f }
        titleBlock.addView(eyebrowView)
        val titleView = text(item.title, if (tv) 42f else 36f, Color.WHITE, tfBlack).apply {
            letterSpacing = -0.02f
            setLineSpacing(0f, 0.9f)
            setPadding(0, dp(8), 0, 0)
            setShadowLayer(dpf(16f), 0f, dpf(3f), Color.argb(160, 0, 0, 0))
        }
        titleBlock.addView(titleView)
        val metaView = text("", if (tv) 15f else 14f, withAlpha(Color.WHITE, 230), tfMedium)
        val rtSlot = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        val metaRow = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
            addView(metaView, lp(WRAP, WRAP))
            addView(rtSlot, lp(WRAP, WRAP) { marginStart = dp(10) })
        }
        titleBlock.addView(metaRow)

        val play = hbox().apply {
            gravity = Gravity.CENTER
            val pBg = if (tv) Color.WHITE else accentColor()
            background = interactiveBg(pBg, if (tv) 10 else 999)
            if (tv) setPadding(dp(28), 0, dp(30), 0)
        }
        val playFg = if (tv) Color.BLACK else onAccentColor()
        play.addView(icon(R.drawable.ic_play, 24, playFg))
        val playText = text("", 16f, playFg, tfBold).apply { setPadding(dp(8), 0, 0, 0) }
        play.addView(playText)
        applyTvFocusScale(play, 1.06f)

        val inLib = item.id in libraryIds
        val actions = hbox().apply {
            gravity = if (tv) Gravity.CENTER_VERTICAL else Gravity.CENTER
            setPadding(0, dp(if (tv) 16 else 18), 0, dp(4))
        }
        val actionLp = { if (tv) lp(WRAP, WRAP) { marginEnd = dp(10) } else lp(0, WRAP) { weight = 1f } }
        if (tv) actions.addView(play, lp(WRAP, dp(50)) { marginEnd = dp(14) })
        actions.addView(roundAction(if (inLib) R.drawable.ic_check else R.drawable.ic_add, if (inLib) "In Library" else "Library", inLib) {
            toggleLibrary(item)
            openDetailsView(item, selected)
        }, actionLp())
        // Release notifications: follow / unfollow (or mute, for library series). Rebuilt when the meta arrives.
        val bellSlot = FrameLayout(this)
        actions.addView(bellSlot, actionLp())
        val curProv = activeMetadataProviderFor(item)
        actions.addView(roundAction(R.drawable.ic_movie, curProv.name, false) { showMetadataPicker(item) }, actionLp())
        actions.addView(roundAction(R.drawable.ic_open_in_new, "Share", false) {
            val yearPart = if (item.year > 0) " (${item.year})" else ""
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "${item.title}$yearPart · cosmistream://media/${item.id}")
            }
            runCatching { startActivity(Intent.createChooser(share, "Share ${item.title}")) }
        }, actionLp())
        val traktSlot = traktDetailsSlot(actions)

        val synopsisView = text("", if (tv) 15.5f else 16f, if (tv) withAlpha(Color.WHITE, 210) else blend(mutedColor(), textColor(), 0.35f), tfRegular).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(12), 0, 0)
            if (tv) { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
        }
        val infoView = text("", 13.5f, mutedColor(), tfRegular).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(10), 0, 0)
        }

        val content = vbox().apply { setPadding(dp(if (tv) 44 else 20), dp(if (tv) 8 else 18), dp(if (tv) 44 else 20), 0) }
        if (tv) {
            titleBlock.addView(synopsisView)
            titleBlock.addView(actions)
            backdrop.addView(titleBlock, FrameLayout.LayoutParams(minOf((screenW() * 0.64f).toInt(), dp(720)), WRAP, Gravity.BOTTOM or Gravity.START))
            col.addView(backdrop, lp(MATCH, backdropH))
            content.addView(infoView)
        } else {
            backdrop.addView(titleBlock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            col.addView(backdrop, lp(MATCH, backdropH))
            content.addView(play, lp(MATCH, dp(52)))
            content.addView(actions)
            content.addView(synopsisView)
            content.addView(infoView)
        }
        val defaultMetaLang = AppI18n.defaultMetadataLanguage(AppI18n.deviceLocale(this))
        val curLang = prefs.getString("meta_language", defaultMetaLang) ?: defaultMetaLang
        content.addView(text("Metadata: ${curProv.displayName} · $curLang · details from Cinemeta", 13.5f, mutedColor(), tfMedium).apply {
            setPadding(0, dp(10), 0, 0)
        })
        col.addView(content)

        val episodesSection = vbox().apply { if (tv) setPadding(dp(24), 0, dp(24), 0) }
        col.addView(episodesSection)

        val castSection = vbox().apply { if (tv) setPadding(dp(24), 0, dp(24), 0) }
        col.addView(castSection)

        val trailersSection = vbox().apply { if (tv) setPadding(dp(24), 0, dp(24), 0) }
        col.addView(trailersSection)

        val streamsHeader = sectionTitle("Streams")
        col.addView(streamsHeader)
        var selectedStreamSource = "All"
        val streamSources = LinkedHashSet<String>().apply { add("All") }
        val sourcePrefix = text("${AppI18n.t("Source")}:", 13.5f, mutedColor(), tfMedium)
        val sourceDropdownLabel = text(AppI18n.t("All"), 15f, textColor(), tfBold).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val sourceDropdown = hbox().apply {
            background = interactiveBg(surfaceColor(), 999, withAlpha(textColor(), 36))
            setPadding(dp(18), dp(12), dp(16), dp(12))
            gravity = Gravity.CENTER_VERTICAL
            addView(sourcePrefix, lp(WRAP, WRAP) { marginEnd = dp(8) })
            addView(sourceDropdownLabel, lp(0, WRAP) { weight = 1f; marginEnd = dp(8) })
            addView(icon(R.drawable.ic_dropdown, 20, mutedColor()))
        }
        applyTvFocusScale(sourceDropdown, 1.02f)
        // Dropdown sits directly on top of the sources list so switching between All / Torrentio / plugins is always first.
        col.addView(sourceDropdown, lp(MATCH, WRAP) {
            setMargins(dp(if (tv) 44 else 20), 0, dp(if (tv) 44 else 20), dp(10))
        })
        // Resolution tabs (All · 4K · 1440p · 1080p · 720p · SD · Other) under the source dropdown; counts follow the
        // source filter, only buckets that have streams are shown, and the row hides when there's one bucket or less.
        var selectedStreamRes = "All"
        val streamResOf = java.util.WeakHashMap<View, String>()
        var resTabsSignature = ""
        val resTabsRow = hbox()
        val resTabsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(if (tv) 44 else 20), 0, dp(if (tv) 44 else 20), dp(10))
            visibility = View.GONE
            addView(resTabsRow)
        }
        col.addView(resTabsScroll, lp(MATCH, WRAP))
        val streamsLabel = text("", 13.5f, accentColor(), tfBold).apply {
            setPadding(dp(if (tv) 44 else 22), 0, dp(22), dp(8))
            visibility = View.GONE
        }
        col.addView(streamsLabel)
        val streamCol = vbox().apply { setPadding(dp(if (tv) 44 else 20), 0, dp(if (tv) 44 else 20), 0) }
        col.addView(streamCol)
        val emptyFilterNote = text("", 13.5f, mutedColor(), tfRegular).apply {
            setPadding(dp(if (tv) 46 else 22), dp(4), dp(22), dp(8))
            visibility = View.GONE
        }
        col.addView(emptyFilterNote)
        col.addView(spacer(40 + (bottomInset / resources.displayMetrics.density).toInt()))

        fun streamSourceOf(v: View): String? = when (val t = v.tag) {
            is String -> t
            is Pair<*, *> -> t.first as? String
            else -> null
        }

        fun isCountedStreamView(v: View): Boolean = when (val t = v.tag) {
            is Pair<*, *> -> (t.second as? Boolean) != false
            else -> v !is TextView
        }

        fun countStreamsForSource(src: String): Int {
            var count = 0
            for (i in 0 until streamCol.childCount) {
                val ch = streamCol.getChildAt(i)
                val tagStr = streamSourceOf(ch) ?: continue
                if (src != "All" && !tagStr.equals(src, ignoreCase = true)) continue
                if (tagStr == "YouTube" && ch is LinearLayout) {
                    for (j in 0 until ch.childCount) {
                        if (ch.getChildAt(j) !is TextView) count++
                    }
                } else if (isCountedStreamView(ch)) {
                    count++
                }
            }
            return count
        }

        fun applyStreamSourceFilter() {
            if (selectedStreamSource != "All" && streamSources.none { it.equals(selectedStreamSource, ignoreCase = true) }) {
                selectedStreamSource = "All"
            }
            // Resolution buckets of the streams that pass the source filter.
            val resCounts = HashMap<String, Int>()
            var resTotal = 0
            for (i in 0 until streamCol.childCount) {
                val ch = streamCol.getChildAt(i)
                val res = streamResOf[ch] ?: continue
                val tagStr = streamSourceOf(ch)
                if (selectedStreamSource != "All" && (tagStr == null || !tagStr.equals(selectedStreamSource, ignoreCase = true))) continue
                resCounts[res] = (resCounts[res] ?: 0) + 1
                resTotal++
            }
            if (selectedStreamRes != "All" && !resCounts.containsKey(selectedStreamRes)) selectedStreamRes = "All"
            val resTabs = listOf("All") + STREAM_RES_BUCKETS.filter { resCounts.containsKey(it) }
            val signature = resTabs.joinToString(",") { r -> r + ":" + (if (r == "All") resTotal else resCounts[r]) } + "|" + selectedStreamRes
            if (signature != resTabsSignature) {
                resTabsSignature = signature
                val focusedRes = (0 until resTabsRow.childCount).map { resTabsRow.getChildAt(it) }
                    .firstOrNull { it.hasFocus() }?.tag as? String
                resTabsRow.removeAllViews()
                for (r in resTabs) {
                    val n = if (r == "All") resTotal else resCounts[r] ?: 0
                    val chip = filterChip(AppI18n.t(r) + " ($n)", r == selectedStreamRes) {
                        if (selectedStreamRes != r) {
                            selectedStreamRes = r
                            applyStreamSourceFilter()
                        }
                    }.apply { this.tag = r }
                    applyTvFocusScale(chip, 1.05f)
                    resTabsRow.addView(chip, lp(WRAP, dp(36)) { if (resTabsRow.childCount > 0) marginStart = dp(8) })
                }
                resTabsScroll.visibility = if (resTabs.size > 2) View.VISIBLE else View.GONE
                if (focusedRes != null && resTabsScroll.visibility == View.VISIBLE) {
                    val target = (0 until resTabsRow.childCount).map { resTabsRow.getChildAt(it) }
                        .firstOrNull { it.tag == focusedRes } ?: resTabsRow.getChildAt(0)
                    target?.requestFocus()
                }
            }
            var visibleAny = false
            for (i in 0 until streamCol.childCount) {
                val ch = streamCol.getChildAt(i)
                val tagStr = streamSourceOf(ch)
                val sourceOk = if (selectedStreamSource == "All") {
                    true
                } else {
                    tagStr != null && tagStr.equals(selectedStreamSource, ignoreCase = true)
                }
                // Rows without a resolution (notes, YouTube, browse cards) only show under the "All" resolution tab.
                val show = sourceOk && (selectedStreamRes == "All" || streamResOf[ch] == selectedStreamRes)
                ch.visibility = if (show) View.VISIBLE else View.GONE
                if (show) {
                    val hasContent = if (tagStr == "YouTube" && ch is LinearLayout) ch.childCount > 0 else true
                    if (hasContent) visibleAny = true
                }
            }
            val cnt = countStreamsForSource(selectedStreamSource)
            val dispSrc = if (selectedStreamSource == "All") AppI18n.t("All") else selectedStreamSource
            sourceDropdownLabel.text = if (cnt > 0) "$dispSrc ($cnt)" else dispSrc
            val showEmpty = selectedStreamSource != "All" && !visibleAny
            if (showEmpty) emptyFilterNote.text = AppI18n.t("No streams from $selectedStreamSource for this title.")
            emptyFilterNote.visibility = if (showEmpty) View.VISIBLE else View.GONE
        }

        fun registerStreamSource(name: String) {
            val clean = name.trim()
            if (clean.isNotEmpty() && streamSources.none { it.equals(clean, ignoreCase = true) }) {
                streamSources.add(clean)
            }
        }

        clickable(sourceDropdown) {
            val sources = streamSources.toList()
            val labels = sources.map { s ->
                val c = countStreamsForSource(s)
                val disp = if (s == "All") AppI18n.t("All") else s
                if (c > 0) "$disp ($c)" else disp
            }
            val currentIdx = sources.indexOfFirst { it.equals(selectedStreamSource, ignoreCase = true) }.coerceAtLeast(0)
            if (tv) {
                AlertDialog.Builder(this)
                    .setTitle(AppI18n.t("Filter streams by source"))
                    .setSingleChoiceItems(labels.toTypedArray(), currentIdx) { d, which ->
                        d.dismiss()
                        selectedStreamSource = sources[which]
                        applyStreamSourceFilter()
                    }
                    .show()
            } else {
                val menu = PopupMenu(this, sourceDropdown)
                labels.forEachIndexed { idx, lbl -> menu.menu.add(0, idx, idx, lbl) }
                menu.setOnMenuItemClickListener { mi ->
                    selectedStreamSource = sources[mi.itemId]
                    applyStreamSourceFilter()
                    true
                }
                menu.show()
            }
        }

        fun selectedVideo(): CinemetaVideo? = selected?.let { sel -> item.videos.firstOrNull { it.season == sel.first && it.episode == sel.second } }

        fun refreshHeader() {
            eyebrowView.text = (listOf(if (item.typeKnown) AppI18n.t(item.type.uppercase()) else "") + item.quality)
                .filter { it.isNotBlank() }.joinToString("  ·  ")
            titleView.text = item.title
            metaView.text = metaLine(item, listOf(item.duration, item.language))
            synopsisView.text = item.synopsis.ifBlank { if (item.metaLoaded) AppI18n.t("No description available.") else "" }
            synopsisView.visibility = if (synopsisView.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            val info = buildList {
                if (item.genres.isNotEmpty()) add(item.genres.joinToString(" · "))
            }.joinToString("\n")
            infoView.text = info
            infoView.visibility = if (info.isEmpty()) View.GONE else View.VISIBLE
            refreshBell(bellSlot, item)
            traktRefreshDetails(traktSlot, item, selected) { renderEpisodes(false) }
            val sel = selected
            playText.text = AppI18n.t(when {
                item.streamUrl != null -> if (progressFor(item) > 0) "Resume" else "Play"
                item.isSeries && sel != null -> "Play S${sel.first} E${sel.second}"
                item.isSeries -> "Episodes"
                else -> "Play"
            })
            if (backdropArt.tag == null) bindArt(backdropArt, item.background ?: item.poster, screenW(), backdropH)
        }

        fun scrollToStreams() {
            if (scroll.isInTouchMode) scroll.post { scroll.smoothScrollTo(0, streamsHeader.top) }
        }

        /** Lists the sample stream and add-on streams for the movie or the selected episode. */
        fun loadStreams(focusFirst: Boolean) {
            val token = ++streamToken
            cancelActivePluginSearches()
            streamCol.removeAllViews()
            streamResOf.clear()
            streamSources.clear()
            streamSources.add("All")
            val sel = selected
            val video = selectedVideo()
            // Stream fallback: this list's playable rows; what failed is remembered per title / episode.
            val fbFor = "${item.id}|${(if (item.isSeries && sel != null) episodeCode(sel.first, sel.second) else null).orEmpty()}"
            if (fbFor != fallbackFor) {
                fallbackFor = fbFor
                failedStreamKeys.clear()
            }
            val fbRows = ArrayList<FallbackStream>()
            fallbackStreams = fbRows
            /** Registers [card] as a fallback row and returns its click action (which marks it as the playing row). */
            fun fallbackRow(key: String, provider: String, card: View, play: (onFailed: () -> Unit) -> Unit): () -> Unit {
                val row = FallbackStream(key, provider, card, play)
                fbRows += row
                return { startFallbackStream(row) }
            }
            if (item.isSeries && sel != null) {
                streamsLabel.text = listOfNotNull("S${sel.first} E${sel.second}", video?.title).joinToString(" · ")
                streamsLabel.visibility = View.VISIBLE
            } else {
                streamsLabel.visibility = View.GONE
            }
            sourceDropdown.visibility = if (!item.isSeries || sel != null) View.VISIBLE else View.GONE
            fun note(msg: String) {
                streamCol.addView(text(msg, 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(2), dp(4), 0, dp(8)) })
            }
            // Pre-register installed Stremio stream add-ons (like Torrentio) immediately so they appear first in the dropdown.
            for (u in customAddonUrls.sorted()) {
                if (addonProvidesStreamsCache[u] == false) continue
                registerStreamSource(canonicalAddonSourceName(u))
            }
            // Anchor at the top of streamCol so Stremio add-on streams (Torrentio etc.) appear first right under the dropdown.
            val addonTopAnchor = View(this).apply { visibility = View.GONE }
            streamCol.addView(addonTopAnchor, lp(0, 0))
            val sampleUrl = item.streamUrl
            if (sampleUrl != null) {
                val host = runCatching { Uri.parse(sampleUrl).host }.getOrNull() ?: "web"
                registerStreamSource("Direct")
                streamCol.addView(streamCard("Direct", "Sample", "${item.title} · openly licensed sample", host) {
                    openPlayerOverlay(item) { openDetailsView(item, selected) }
                }.apply { this.tag = "Direct" })
            }
            // region official sources: YouTube rows
            addOfficialYouTubeRows(
                streamCol, item, sel, video,
                { token == streamToken && screenTag == tag && streamCol.isAttachedToWindow },
                onUpdated = { hasMatches ->
                    if (hasMatches) registerStreamSource("YouTube")
                    applyStreamSourceFilter()
                }
            ) {
                openDetailsView(item, selected)
            }
            // endregion
            when {
                !item.hasImdbId -> if (sampleUrl == null) note("Add-on streams need an IMDb id, and this title doesn't have one.")
                !item.typeKnown -> {
                    val err = metaError
                    note(if (err != null) "Couldn't load this title: $err" else "Loading details…")
                    if (err != null) {
                        streamCol.addView(pill("Retry", primary = true) { loadMeta() }, lp(WRAP, WRAP) { bottomMargin = dp(8) })
                    }
                }
                item.isSeries && sel == null -> note(when {
                    metaError != null -> "Couldn't load the episode list: $metaError"
                    !item.metaLoaded -> "Loading episodes…"
                    item.videos.isEmpty() -> "Cinemeta lists no episodes for this series yet."
                    else -> "Pick an episode to see its streams."
                })
                customAddonUrls.isEmpty() -> note("Install a Stremio-protocol add-on in Settings → Sources & add-ons to see more streams here.")
                else -> {
                    val loading = text("Loading streams from ${customAddonUrls.size} add-on(s)…", 13.5f, mutedColor(), tfRegular).apply {
                        setPadding(dp(2), dp(4), 0, dp(8))
                    }
                    val anchorIdx = streamCol.indexOfChild(addonTopAnchor).coerceAtLeast(0)
                    streamCol.addView(loading, anchorIdx)
                    // Stremio video ids: "tt…" for movies, "tt…:season:episode" for series episodes.
                    val type = item.stremioType
                    val videoId = if (item.isSeries && sel != null) "${item.id}:${sel.first}:${sel.second}" else item.id
                    val epCode = if (item.isSeries && sel != null) episodeCode(sel.first, sel.second) else null
                    val playItem = withNextEpisode(item.copy(epCode = epCode, epTitle = video?.title, nextEpCode = null, nextEpTitle = null), sel)
                    val ret = selected
                    var firstAddonCard: View? = null
                    fetchAddonStreams(type, videoId, onAddonBatch = { batch ->
                        if (token != streamToken || screenTag != tag || !streamCol.isAttachedToWindow) return@fetchAddonStreams
                        var insertPos = streamCol.indexOfChild(addonTopAnchor).coerceAtLeast(0)
                        for (st in batch) {
                            val isTorrent = st.url == null
                            val parsed = parseAddonStream(st, item.title)
                            val subtitle = listOfNotNull(shortEp(epCode), parsed.provider).joinToString(" · ")
                            val epLabel = listOfNotNull(shortEp(epCode), video?.title).joinToString(" · ")
                            val canDownload = isTorrent || DownloadMath.isDownloadableUrl(st.url)
                            val onDownload: (() -> Unit)? = if (!canDownload) null else { ->
                                if (isTorrent) confirmTorrentNotice { downloadStream(item.title, epLabel, st) } else downloadStream(item.title, epLabel, st)
                            }
                            var startRow: () -> Unit = {}
                            val card = streamCard(
                                provider = parsed.provider,
                                quality = parsed.quality,
                                title = parsed.headline,
                                sub = parsed.details,
                                badges = parsed.badges,
                                onDownload = onDownload
                            ) { startRow() }.apply { this.tag = parsed.provider }
                            if (isTorrent) prefetchTorrentOnFocus(card, st)
                            startRow = fallbackRow(st.infoHash ?: st.url.orEmpty(), parsed.provider, card) { _ ->
                                pendingStreamText = "${st.name} ${st.title}"
                                if (isTorrent) {
                                    confirmTorrentNotice { openPlayer(item.title, subtitle, null, playItem, torrent = st) { openDetailsView(item, ret) } }
                                } else {
                                    openPlayer(item.title, subtitle, st.url!!, playItem) { openDetailsView(item, ret) }
                                }
                            }
                            streamResOf[card] = streamResolutionOf(parsed.quality, st.name, st.title)
                            registerStreamSource(parsed.provider)
                            if (firstAddonCard == null) firstAddonCard = card
                            streamCol.addView(card, insertPos++)
                        }
                        applyStreamSourceFilter()
                    }) { results, errors ->
                        if (token != streamToken || screenTag != tag || !streamCol.isAttachedToWindow) return@fetchAddonStreams
                        streamCol.removeView(loading)
                        val summary = when {
                            results.isEmpty() && errors.isEmpty() -> "Your add-ons returned no streams for this title."
                            results.isEmpty() && errors.isNotEmpty() -> "Some add-ons failed: " + errors.joinToString("; ")
                            else -> null
                        }
                        summary?.let { note(it) }
                        applyStreamSourceFilter()
                        if (focusFirst) firstAddonCard?.requestFocus()
                    }
                }
            }
            // region Public torrent-index search (Bitsearch, BT4G): optional, isolated; rows join the add-on torrents.
            if (prefs.getBoolean(PREF_TORRENT_SEARCH, false) && item.typeKnown && (!item.isSeries || sel != null)) {
                val epCode = if (item.isSeries && sel != null) episodeCode(sel.first, sel.second) else null
                val playItem = withNextEpisode(item.copy(epCode = epCode, epTitle = video?.title, nextEpCode = null, nextEpTitle = null), sel)
                val ret = selected
                val query = TorrentSearch.queryFor(item.title, item.year, sel?.first, sel?.second)
                val tsFuture = runCatching {
                    pluginSearchExecutor.submit {
                        val found = TorrentSearch.search(query) { url, max -> httpGet(url, max) }
                        // Ordinary torrent rows (info hash + trackers), played exactly like a Torrentio torrent.
                        val rows = found.map { r ->
                            AddonStream(r.source, r.source, r.title + (r.size?.let { "\n💾 $it" } ?: ""), null, r.hash, null, r.trackers)
                        }
                        mainHandler.post {
                            if (isDestroyed || token != streamToken || screenTag != tag || !streamCol.isAttachedToWindow) return@post
                            if (rows.isEmpty()) return@post
                            var insertPos = streamCol.indexOfChild(addonTopAnchor).coerceAtLeast(0)
                            val epLabel = listOfNotNull(shortEp(epCode), video?.title).joinToString(" · ")
                            for (st in rows) {
                                val parsed = parseAddonStream(st, item.title)
                                val subtitle = listOfNotNull(shortEp(epCode), parsed.provider).joinToString(" · ")
                                var startRow: () -> Unit = {}
                                val card = streamCard(
                                    provider = parsed.provider,
                                    quality = parsed.quality,
                                    title = parsed.headline,
                                    sub = parsed.details,
                                    badges = parsed.badges,
                                    onDownload = { confirmTorrentNotice { downloadStream(item.title, epLabel, st) } }
                                ) { startRow() }.apply { this.tag = parsed.provider }
                                prefetchTorrentOnFocus(card, st)
                                startRow = fallbackRow(st.infoHash ?: st.title, parsed.provider, card) { _ ->
                                    pendingStreamText = "${st.name} ${st.title}"
                                    confirmTorrentNotice { openPlayer(item.title, subtitle, null, playItem, torrent = st) { openDetailsView(item, ret) } }
                                }
                                streamResOf[card] = streamResolutionOf(parsed.quality, st.name, st.title)
                                registerStreamSource(parsed.provider)
                                streamCol.addView(card, insertPos++)
                            }
                            applyStreamSourceFilter()
                        }
                    }
                }.getOrNull()
                if (tsFuture != null) activeSearchFutures += tsFuture
            }
            // endregion
            // region CloudStream plugins: each installed .cs3 runs its own search / episode lookup / loadLinks.
            if (item.typeKnown && (!item.isSeries || sel != null)) {
                val act = this@CosmiStreamActivity
                val csPlugins = app.cosmistream.android.cs.CsRepos.loadInstalled(act)
                    .filter { it.isInstalled() && it.serves(item.isSeries) }
                val epCode = if (item.isSeries && sel != null) episodeCode(sel.first, sel.second) else null
                val playItem = withNextEpisode(item.copy(epCode = epCode, epTitle = video?.title, nextEpCode = null, nextEpTitle = null), sel)
                val ret = selected
                for (plugin in csPlugins) {
                    registerStreamSource(plugin.name)
                    val pending = text("Searching ${plugin.name}…", 13.5f, mutedColor(), tfRegular).apply {
                        setPadding(dp(2), dp(4), 0, dp(8))
                        this.tag = plugin.name
                    }
                    streamCol.addView(pending)
                    val csFuture = runCatching {
                        pluginSearchExecutor.submit {
                            val titles = listOf(item.title)
                            val year = if (item.year > 0) item.year.toString() else ""
                            val res = runCatching {
                                app.cosmistream.android.cs.CsEngine.findLinks(applicationContext, plugin, titles, year, item.isSeries,
                                    sel?.first, sel?.second)
                            }
                            // Torrent links need their info hash (a .torrent file is downloaded for it).
                            val torrents = HashMap<app.cosmistream.android.cs.CsEngine.Link, AddonStream>()
                            for (l in res.getOrNull().orEmpty()) {
                                if (!l.isTorrent) continue
                                val info = app.cosmistream.android.cs.CsEngine.torrentInfo(l) ?: continue
                                torrents[l] = AddonStream(plugin.name, l.name, l.matchedTitle ?: item.title, null, info[0], null, info.drop(1))
                            }
                            mainHandler.post {
                                if (isDestroyed || token != streamToken || screenTag != tag || !streamCol.isAttachedToWindow) return@post
                                val at = streamCol.indexOfChild(pending).coerceAtLeast(0)
                                streamCol.removeView(pending)
                                val links = res.getOrNull()
                                if (links == null) {
                                    streamCol.addView(text("${plugin.name}: ${res.exceptionOrNull()?.message ?: "failed"}", 13.5f, mutedColor(), tfRegular).apply {
                                        setPadding(dp(2), dp(4), 0, dp(8))
                                        this.tag = plugin.name
                                    }, at)
                                    applyStreamSourceFilter()
                                    return@post
                                }
                                var pos = at
                                val subtitle = listOfNotNull(shortEp(epCode), plugin.name).joinToString(" · ")
                                val epLabel = listOfNotNull(shortEp(epCode), video?.title).joinToString(" · ")
                                for (l in links) {
                                    val tor = torrents[l]
                                    if (l.isTorrent && tor == null) continue
                                    val host = runCatching { Uri.parse(l.url).host }.getOrNull()?.removePrefix("www.")
                                    val kind = when {
                                        tor != null -> "Torrent"
                                        l.type == "M3U8" -> "HLS"
                                        l.type == "DASH" -> "DASH"
                                        else -> null
                                    }
                                    val sub = listOfNotNull(
                                        if (tor != null) null else host, kind,
                                        l.subtitles.size.takeIf { it > 0 }?.let { "$it subs" },
                                        l.matchedTitle?.takeIf { it.isNotBlank() }?.let { "“$it”" }
                                    ).joinToString(" · ")
                                    val canDownload = tor != null || (l.type == "VIDEO" && DownloadMath.isDownloadableUrl(l.url))
                                    var startRow: () -> Unit = {}
                                    val card = streamCard(
                                        provider = plugin.name,
                                        quality = l.qualityLabel().ifEmpty { kind ?: "Stream" },
                                        title = l.name,
                                        sub = sub,
                                        onDownload = if (!canDownload) null else { ->
                                            if (tor != null) confirmTorrentNotice { downloadStream(item.title, epLabel, tor) }
                                            else downloadStream(item.title, epLabel, AddonStream(plugin.name, l.name, l.name, l.url, null, null, emptyList()))
                                        }
                                    ) { startRow() }.apply { this.tag = plugin.name }
                                    prefetchTorrentOnFocus(card, tor)
                                    startRow = fallbackRow(tor?.infoHash ?: l.url, plugin.name, card) { _ ->
                                        pendingStreamText = "${l.name} ${sub}"
                                        if (tor != null) {
                                            confirmTorrentNotice { openPlayer(item.title, subtitle, null, playItem, torrent = tor) { openDetailsView(item, ret) } }
                                        } else {
                                            val extras = StreamExtras(
                                                userAgent = l.userAgent(),
                                                referrer = l.effectiveReferer(),
                                                subtitles = l.subtitles.mapIndexed { i, s ->
                                                    MpvPlayer.ExternalSub(s.url, s.lang ?: "Subtitle", s.lang, key = 9100 + i)
                                                },
                                                headers = l.extraHeaderLines()
                                            )
                                            openPlayer(item.title, subtitle, l.url, playItem, extras = extras) { openDetailsView(item, ret) }
                                        }
                                    }
                                    streamResOf[card] = streamResolutionOf(l.qualityLabel(), l.name, sub)
                                    streamCol.addView(card, pos++)
                                }
                                if (pos == at && links.isNotEmpty()) {
                                    streamCol.addView(text("${plugin.name} found only torrent links without an info hash.", 13.5f, mutedColor(), tfRegular).apply {
                                        setPadding(dp(2), dp(4), 0, dp(8))
                                        this.tag = plugin.name
                                    }, at)
                                }
                                applyStreamSourceFilter()
                            }
                        }
                    }.getOrNull()
                    if (csFuture != null) activeSearchFutures += csFuture
                }
            }
            // endregion
            // region Kodi ZIP video plugins: browse directly in-app + automatic stream discovery.
            if (item.typeKnown && (!item.isSeries || sel != null)) {
                val kodiPlugins = KodiZipAddons.loadInstalled(this@CosmiStreamActivity)
                    .filter { it.enabled && it.isVideoPlugin }
                val epCode = if (item.isSeries && sel != null) episodeCode(sel.first, sel.second) else null
                val playItem = withNextEpisode(item.copy(epCode = epCode, epTitle = video?.title, nextEpCode = null, nextEpTitle = null), sel)
                val ret = selected
                for (kz in kodiPlugins) {
                    registerStreamSource(kz.name)
                    val browseCard = streamCard(
                        provider = "Kodi",
                        quality = "Browse",
                        title = "Browse ${kz.name}",
                        sub = listOfNotNull(
                            kz.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                            "Open categories & streams inside CosmiStream"
                        ).joinToString(" · ")
                    ) {
                        openKodiPluginBrowser(kz) { openDetailsView(item, ret) }
                    }.apply { this.tag = kz.name to false }
                    streamCol.addView(browseCard)

                    val pending = text("Searching ${kz.name}…", 13.5f, mutedColor(), tfRegular).apply {
                        setPadding(dp(2), dp(4), 0, dp(8))
                        this.tag = kz.name
                    }
                    streamCol.addView(pending)
                    val kzFuture = runCatching {
                        pluginSearchExecutor.submit {
                            val year = if (item.year > 0) item.year.toString() else ""
                            val discovered = runCatching {
                                KodiRuntime.searchStreamsForTitle(
                                    applicationContext, kz, item.title, year, item.isSeries, sel?.first, sel?.second
                                )
                            }.getOrDefault(emptyList())
                            val notice = KodiRuntime.lastSearchNotice(kz.id)
                            mainHandler.post {
                                if (isDestroyed || token != streamToken || screenTag != tag || !streamCol.isAttachedToWindow) return@post
                                val at = streamCol.indexOfChild(pending).coerceAtLeast(0)
                                streamCol.removeView(pending)
                                var pos = at
                                val subtitle = listOfNotNull(shortEp(epCode), kz.name).joinToString(" · ")
                                for (ds in discovered) {
                                    var startRow: () -> Unit = {}
                                    val card = streamCard(
                                        provider = kz.name,
                                        quality = "Kodi",
                                        title = ds.title,
                                        sub = ds.details
                                    ) { startRow() }.apply { this.tag = kz.name }
                                    startRow = fallbackRow("kodi:${kz.id}:${ds.item.url}", kz.name, card) { onFailed ->
                                        resolveAndPlayKodiItem(kz.id, kz.name, ds.item, item.title, subtitle, playItem,
                                            onFailed = { pendingStreamKey = null; onFailed() }) {
                                            openDetailsView(item, ret)
                                        }
                                    }
                                    streamResOf[card] = streamResolutionOf(ds.title, ds.details)
                                    streamCol.addView(card, pos++)
                                }
                                if (discovered.isEmpty() && notice.isNotBlank()) {
                                    streamCol.addView(text(notice, 13f, mutedColor(), tfRegular).apply {
                                        setPadding(dp(2), dp(2), 0, dp(8))
                                        this.tag = kz.name
                                    }, pos)
                                }
                                applyStreamSourceFilter()
                            }
                        }
                    }.getOrNull()
                    if (kzFuture != null) activeSearchFutures += kzFuture
                }
            }
            // endregion
            applyStreamSourceFilter()
        }

        val episodeCards = ArrayList<Pair<CinemetaVideo, View>>()

        fun markSelectedEpisode() {
            for ((v, card) in episodeCards) {
                val on = selected == (v.season to v.episode)
                card.background = interactiveBg(if (on) withAlpha(accentColor(), 40) else Color.TRANSPARENT, 16)
            }
        }

        renderEpisodes = render@{ focusSeasonChip ->
            episodesSection.removeAllViews()
            episodeCards.clear()
            if (!item.isSeries) return@render
            episodesSection.addView(sectionTitle("Episodes"))
            val vids = item.videos
            if (vids.isEmpty()) {
                val err = metaError
                episodesSection.addView(text(when {
                    err != null -> "Couldn't load episodes: $err"
                    !item.metaLoaded && item.hasImdbId -> "Loading episodes…"
                    else -> "No episode list available for this series."
                }, 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
                if (err != null) {
                    episodesSection.addView(pill("Retry", primary = true) { loadMeta() },
                        lp(WRAP, WRAP) { setMargins(dp(20), dp(4), 0, dp(8)) })
                }
                return@render
            }
            val seasons = vids.map { it.season }.distinct()
            val season = shownSeason?.takeIf { it in seasons } ?: seasons.first()
            shownSeason = season
            var focusChip: View? = null
            val chips = seasons.map { sn ->
                val seasonVids = vids.filter { it.season == sn }
                val watchedCount = seasonVids.count { isWatchedLocallyOrTrakt(item, it.season, it.episode) }
                val base = if (sn == 0) "Specials" else "Season $sn"
                val label = when {
                    seasonVids.isNotEmpty() && watchedCount >= seasonVids.size -> "$base ✓"
                    watchedCount > 0 -> "$base · $watchedCount/${seasonVids.size}"
                    else -> base
                }
                filterChip(label, sn == season) {
                    shownSeason = sn
                    renderEpisodes(true)
                }.also { chip ->
                    if (sn == season) focusChip = chip
                    chip.setOnLongClickListener {
                        val allDone = seasonVids.isNotEmpty() && watchedCount >= seasonVids.size
                        setSeasonWatchedState(item, sn, !allDone)
                        Toast.makeText(this, "$base marked ${if (!allDone) "watched" else "unwatched"}", Toast.LENGTH_SHORT).show()
                        refreshHeader()
                        renderEpisodes(false)
                        true
                    }
                }
            }
            episodesSection.addView(chipRow(*chips.toTypedArray()))
            val list = vbox().apply { setPadding(dp(20), 0, dp(20), 0) }
            val resume = parseEp(item.epCode)
            for (v in vids.filter { it.season == season }) {
                val card = episodeCard(
                    item, v,
                    isResume = resume == (v.season to v.episode),
                    onToggleWatched = {
                        val nowWatched = !isWatchedLocallyOrTrakt(item, v.season, v.episode)
                        setWatchedState(item, v.season, v.episode, nowWatched)
                        Toast.makeText(this, "S${v.season} E${v.episode} marked ${if (nowWatched) "watched" else "unwatched"}", Toast.LENGTH_SHORT).show()
                        refreshHeader()
                        renderEpisodes(false)
                    }
                ) {
                    selected = v.season to v.episode
                    markSelectedEpisode()
                    refreshHeader()
                    loadStreams(focusFirst = true)
                    scrollToStreams()
                }
                episodeCards += v to card
                list.addView(card)
            }
            episodesSection.addView(list)
            markSelectedEpisode()
            // Keep D-pad focus on the season row after it is rebuilt.
            if (focusSeasonChip) focusChip?.requestFocus()
        }

        /** Series: keep a valid selected episode (resume episode if listed, else the first one). */
        fun ensureSelection() {
            if (!item.isSeries || item.videos.isEmpty()) return
            val sel = selected
            if (sel == null || item.videos.none { it.season == sel.first && it.episode == sel.second }) {
                val firstEp = item.videos.first()
                selected = firstEp.season to firstEp.episode
                shownSeason = firstEp.season
            }
            if (shownSeason == null) shownSeason = selected?.first
        }

        fun renderRtBadges(rt: DetailsExtras.RtScore?) {
            rtSlot.removeAllViews()
            if (rt == null || !rt.hasAny) {
                rtSlot.visibility = View.GONE
                return
            }
            if (rt.critics >= 0) {
                rtSlot.addView(rtScoreBadgeView(rt.critics, audience = false, certified = rt.certified, url = rt.url))
            }
            if (rt.audience >= 0) {
                rtSlot.addView(rtScoreBadgeView(rt.audience, audience = true, certified = false, url = rt.url),
                    lp(WRAP, WRAP) { marginStart = if (rt.critics >= 0) dp(8) else 0 })
            }
            rtSlot.visibility = View.VISIBLE
        }

        fun renderCast(members: List<DetailsExtras.CastMember>) {
            castSection.removeAllViews()
            if (members.isEmpty()) return
            castSection.addView(sectionTitle("Cast"))
            val row = hbox().apply {
                setPadding(dp(20), dp(4), dp(20), dp(8))
            }
            val returnToDetails = { openDetailsView(item, selected) }
            for (cm in members) {
                row.addView(castMemberCard(cm, tv) { openPersonView(cm, returnToDetails) })
            }
            val hScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(row)
            }
            castSection.addView(hScroll, lp(MATCH, WRAP))
        }

        fun renderTrailers(videos: List<DetailsExtras.TrailerItem>) {
            trailersSection.removeAllViews()
            if (videos.isEmpty()) return
            val byType = LinkedHashMap<String, MutableList<DetailsExtras.TrailerItem>>()
            val order = listOf("Trailer", "Teaser", "Clip", "Featurette", "Behind the Scenes", "Opening Credits", "Bloopers", "Recap")
            for (cat in order) {
                for (v in videos) if (v.type.equals(cat, true)) byType.getOrPut(cat) { ArrayList() }.add(v)
            }
            // Remaining (unknown) types once each, grouped case-insensitively under the first spelling seen.
            for (v in videos) {
                if (order.any { v.type.equals(it, true) }) continue
                val raw = v.type.trim().ifEmpty { "Other" }
                val key = byType.keys.firstOrNull { it.equals(raw, true) } ?: raw
                byType.getOrPut(key) { ArrayList() }.add(v)
            }

            var selectedCat = when {
                byType.containsKey("Trailer") -> "Trailer"
                byType.size == 1 -> byType.keys.first()
                else -> "All"
            }

            val startPad = dp(if (tv && activeTab == Tab.HOME) 88 else 20)
            val headRow = hbox().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(startPad, dp(if (tv) 28 else 26), dp(20), dp(12))
            }
            headRow.addView(text(AppI18n.t("Trailers"), if (tv) 20f else 21f, textColor(), tfBold))

            val catLabel = text(AppI18n.t(selectedCat), 13.5f, textColor(), tfBold)
            val catPill = hbox().apply {
                gravity = Gravity.CENTER_VERTICAL
                background = interactiveBg(surfaceColor(), 999, withAlpha(textColor(), 40))
                setPadding(dp(14), dp(7), dp(10), dp(7))
                addView(catLabel)
                addView(icon(R.drawable.ic_dropdown, 18, mutedColor()), lp(dp(18), dp(18)) { marginStart = dp(4) })
            }
            applyTvFocusScale(catPill, 1.05f)
            headRow.addView(catPill, lp(WRAP, WRAP) { marginStart = dp(12) })
            trailersSection.addView(headRow)

            val rowHost = FrameLayout(this)
            trailersSection.addView(rowHost, lp(MATCH, WRAP))

            fun rebuildTrailerRow() {
                catLabel.text = AppI18n.t(selectedCat)
                val list = if (selectedCat == "All") videos else byType[selectedCat].orEmpty()
                val row = hbox().apply { setPadding(dp(20), dp(4), dp(20), dp(8)) }
                for (v in list) {
                    row.addView(trailerCardView(item, v, tv) {
                        val intent = Intent(this, YouTubeActivity::class.java)
                            .putExtra(YouTubeActivity.EXTRA_URL, "https://www.youtube.com/watch?v=${v.ytId}")
                        startActivity(intent)
                    })
                }
                rowHost.removeAllViews()
                rowHost.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    addView(row)
                }, FrameLayout.LayoutParams(MATCH, WRAP))
            }

            clickable(catPill) {
                val cats = ArrayList<String>()
                if (byType.size > 1) cats += "All"
                cats.addAll(byType.keys)
                val labels = cats.map { c ->
                    val cnt = if (c == "All") videos.size else byType[c]?.size ?: 0
                    "${AppI18n.t(c)} ($cnt)"
                }
                val curIdx = cats.indexOf(selectedCat).coerceAtLeast(0)
                if (tv) {
                    AlertDialog.Builder(this)
                        .setTitle(AppI18n.t("Trailers"))
                        .setSingleChoiceItems(labels.toTypedArray(), curIdx) { d, which ->
                            d.dismiss()
                            selectedCat = cats[which]
                            rebuildTrailerRow()
                        }
                        .show()
                } else {
                    val menu = PopupMenu(this, catPill)
                    labels.forEachIndexed { idx, lbl -> menu.menu.add(0, idx, idx, lbl) }
                    menu.setOnMenuItemClickListener { mi ->
                        selectedCat = cats[mi.itemId]
                        rebuildTrailerRow()
                        true
                    }
                    menu.show()
                }
            }
            rebuildTrailerRow()
        }

        fun loadDetailsExtras() {
            val tmdbKey = prefs.getString("meta_tmdb_api_key", "").orEmpty().trim()
            val mdblistKey = if (prefs.getBoolean("meta_mdblist", true)) Trackers.get(this, "mdblist.apiKey") else ""

            // Immediate render from cache or Cinemeta fallback
            DetailsExtras.cachedRt(item.id)?.let { renderRtBadges(it) }
            val initCast = DetailsExtras.cachedCast(item.id)
                ?: item.cast.map { DetailsExtras.CastMember(it) }
            if (initCast.isNotEmpty()) renderCast(initCast)
            val initVideos = DetailsExtras.cachedVideos(item.id)
                ?.let { DetailsExtras.mergeVideos(it, item.trailers.map { t -> DetailsExtras.TrailerItem(t.ytId, t.title, t.type, t.official) }) }
                ?: item.trailers.map { DetailsExtras.TrailerItem(it.ytId, it.title, it.type, it.official) }
            if (initVideos.isNotEmpty()) renderTrailers(initVideos)

            if (item.hasImdbId) {
                val idSnap = item.id
                val titleSnap = item.title
                val yearSnap = item.year
                val seriesSnap = item.isSeries
                val baseTrailersSnap = item.trailers
                if (DetailsExtras.cachedRt(idSnap) == null) {
                    runNet {
                        val rt = DetailsExtras.fetchRtScore(idSnap, titleSnap, yearSnap, seriesSnap, mdblistKey)
                        runOnUiThread {
                            if (screenTag == tag && rt != null && rt.hasAny) renderRtBadges(rt)
                        }
                    }
                }
                if (DetailsExtras.cachedCast(idSnap) == null) {
                    runNet {
                        val richCast = DetailsExtras.fetchCast(this, idSnap, seriesSnap, tmdbKey, curLang)
                        runOnUiThread {
                            if (screenTag == tag && richCast.isNotEmpty()) renderCast(richCast)
                        }
                    }
                }
                if (DetailsExtras.cachedVideos(idSnap) == null) {
                    runNet {
                        val vids = DetailsExtras.fetchVideos(this, idSnap, seriesSnap, baseTrailersSnap, tmdbKey, curLang)
                        runOnUiThread {
                            if (screenTag == tag && vids.isNotEmpty()) renderTrailers(vids)
                        }
                    }
                }
            }
        }

        /** Applies freshly loaded meta in place. */
        fun applyMeta(full: ShowItem) {
            item = full.copy(epCode = item.epCode, epTitle = item.epTitle, progress = item.progress,
                streamUrl = item.streamUrl ?: full.streamUrl)
            metaError = null
            ensureSelection()
            refreshHeader()
            renderEpisodes(false)
            loadDetailsExtras()
            loadStreams(focusFirst = false)
        }

        loadMeta = {
            metaError = null
            renderEpisodes(false)
            fetchMeta(item) { full, err ->
                if (screenTag != tag) return@fetchMeta
                if (full != null) {
                    applyMeta(full)
                } else {
                    metaError = err
                    renderEpisodes(false)
                    loadStreams(focusFirst = false)
                }
            }
        }

        clickable(play) {
            when {
                item.streamUrl != null -> openPlayerOverlay(item) { openDetailsView(item, selected) }
                else -> {
                    if (customAddonUrls.isEmpty()) {
                        Toast.makeText(this, "Install a Stremio add-on in Settings → Sources & add-ons to get streams", Toast.LENGTH_LONG).show()
                    }
                    if (scroll.isInTouchMode) {
                        scrollToStreams()
                    } else {
                        (0 until streamCol.childCount).map { streamCol.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus()
                            ?: episodeCards.firstOrNull { selected == (it.first.season to it.first.episode) }?.second?.requestFocus()
                    }
                }
            }
        }

        if (item.metaLoaded) ensureSelection()
        refreshHeader()
        renderEpisodes(false)
        loadDetailsExtras()
        loadStreams(focusFirst = false)
        if (!item.metaLoaded && item.hasImdbId) loadMeta()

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

    /** Rotten Tomatoes badge (fresh red tomato / green splat for critics, popcorn bucket for audience). */
    private fun rtScoreBadgeView(score: Int, audience: Boolean, certified: Boolean, url: String?): View {
        val fresh = score >= 60
        val pct = "$score%"
        val row = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(3), dp(8), dp(3))
            background = interactiveBg(Color.argb(120, 0, 0, 0), 999, Color.argb(65, 255, 255, 255))
        }
        val iconView = object : View(this) {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: android.graphics.Canvas) {
                val s = minOf(width, height).toFloat()
                if (!audience) {
                    if (fresh) {
                        if (certified) {
                            paint.style = android.graphics.Paint.Style.STROKE
                            paint.strokeWidth = dpf(1.4f)
                            paint.color = Color.rgb(245, 197, 24)
                            canvas.drawCircle(s / 2f, s / 2f, s * 0.45f, paint)
                            paint.style = android.graphics.Paint.Style.FILL
                        }
                        paint.color = Color.rgb(235, 48, 38)
                        canvas.drawOval(s * 0.08f, s * 0.22f, s * 0.92f, s * 0.95f, paint)
                        paint.color = Color.rgb(52, 199, 89)
                        val p = android.graphics.Path().apply {
                            moveTo(s * 0.5f, s * 0.05f)
                            lineTo(s * 0.28f, s * 0.30f)
                            lineTo(s * 0.72f, s * 0.30f)
                            close()
                        }
                        canvas.drawPath(p, paint)
                    } else {
                        paint.color = Color.rgb(62, 185, 80)
                        canvas.drawCircle(s * 0.5f, s * 0.52f, s * 0.34f, paint)
                        canvas.drawCircle(s * 0.2f, s * 0.48f, s * 0.14f, paint)
                        canvas.drawCircle(s * 0.8f, s * 0.3f, s * 0.14f, paint)
                        canvas.drawCircle(s * 0.76f, s * 0.78f, s * 0.12f, paint)
                    }
                } else {
                    paint.color = if (fresh) Color.rgb(250, 204, 21) else Color.rgb(145, 180, 95)
                    canvas.drawCircle(s * 0.32f, s * 0.26f, s * 0.15f, paint)
                    canvas.drawCircle(s * 0.50f, s * 0.20f, s * 0.16f, paint)
                    canvas.drawCircle(s * 0.68f, s * 0.26f, s * 0.15f, paint)
                    paint.color = if (fresh) Color.rgb(235, 55, 45) else Color.rgb(95, 140, 82)
                    canvas.drawRoundRect(s * 0.20f, s * 0.34f, s * 0.80f, s * 0.94f, dpf(2f), dpf(2f), paint)
                    paint.color = Color.argb(215, 255, 255, 255)
                    canvas.drawRect(s * 0.38f, s * 0.38f, s * 0.47f, s * 0.90f, paint)
                    canvas.drawRect(s * 0.56f, s * 0.38f, s * 0.65f, s * 0.90f, paint)
                }
            }
        }
        row.addView(iconView, lp(dp(16), dp(16)) { marginEnd = dp(5) })
        val textCol = when {
            !audience && fresh -> Color.rgb(255, 102, 92)
            !audience -> Color.rgb(102, 214, 118)
            fresh -> Color.rgb(250, 204, 21)
            else -> Color.rgb(145, 198, 120)
        }
        row.addView(text(pct, 13f, textCol, tfBold))
        if (!url.isNullOrBlank()) {
            clickable(row) { openUrl(url) }
            applyTvFocusScale(row, 1.05f)
        }
        return row
    }

    /** Clickable circular cast member card: portrait photo (or initial avatar), actor name, character name. */
    private fun castMemberCard(cm: DetailsExtras.CastMember, tv: Boolean, onClick: () -> Unit): View {
        val avatarSize = dp(if (tv) 92 else 82)
        val cardW = dp(if (tv) 114 else 102)
        val col = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = interactiveBg(Color.TRANSPARENT, 16)
        }
        val avatarBox = FrameLayout(this).apply {
            val (topHex, _) = artPalette(cm.name)
            background = rounded(Color.parseColor(topHex), 999, withAlpha(Color.WHITE, 45))
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, v.width, v.height)
                }
            }
        }
        val initial = cm.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        val initialView = text(initial, if (tv) 30f else 26f, Color.WHITE, tfBold).apply {
            gravity = Gravity.CENTER
        }
        avatarBox.addView(initialView, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))

        val imgView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        avatarBox.addView(imgView, FrameLayout.LayoutParams(MATCH, MATCH))
        val photo = cm.photoUrl
        if (!photo.isNullOrBlank()) {
            val cached = images.get(photo, avatarSize)
            if (cached != null) {
                imgView.setImageBitmap(cached)
                imgView.visibility = View.VISIBLE
                initialView.visibility = View.GONE
            } else {
                imgView.tag = photo
                images.load(photo, avatarSize, avatarSize) { bmp ->
                    if (bmp == null || isDestroyed || imgView.tag != photo || !imgView.isAttachedToWindow) return@load
                    imgView.setImageBitmap(bmp)
                    imgView.visibility = View.VISIBLE
                    initialView.visibility = View.GONE
                }
            }
        }
        col.addView(avatarBox, lp(avatarSize, avatarSize))
        col.addView(text(cm.name, if (tv) 13.5f else 13f, textColor(), tfMedium).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, 0)
        }, lp(MATCH, WRAP))
        if (cm.character.isNotBlank()) {
            col.addView(text(cm.character, if (tv) 11.5f else 11f, mutedColor(), tfRegular).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }, lp(MATCH, WRAP))
        }
        clickable(col, onClick)
        applyTvFocusScale(col, 1.06f)
        return col.apply {
            layoutParams = lp(cardW, WRAP) { marginEnd = dp(8) }
        }
    }

    /** Landscape YouTube trailer/video card with play overlay, title and category label. */
    private fun trailerCardView(item: ShowItem, video: DetailsExtras.TrailerItem, tv: Boolean, onClick: () -> Unit): View {
        val cardW = dp(if (tv) 260 else 224)
        val thumbH = dp(if (tv) 146 else 126)
        val thumbUrl = "https://i.ytimg.com/vi/${video.ytId}/hqdefault.jpg"
        val title = video.title.ifBlank { video.type }
        val showSub = video.type.isNotBlank() && !video.type.equals(title, true)

        val col = vbox().apply {
            setPadding(dp(4), dp(4), dp(4), dp(6))
            background = interactiveBg(Color.TRANSPARENT, 16)
        }
        val thumbFrame = FrameLayout(this).apply {
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, dpf(14f))
                }
            }
        }
        val art = ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), video.ytId.hashCode())
        bindArt(art, thumbUrl, cardW, thumbH)
        thumbFrame.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        thumbFrame.addView(View(this).apply { setBackgroundColor(Color.argb(72, 0, 0, 0)) }, FrameLayout.LayoutParams(MATCH, MATCH))
        val playCircle = FrameLayout(this).apply {
            background = rounded(Color.argb(230, 255, 255, 255), 999)
            addView(icon(R.drawable.ic_play, 22, Color.rgb(18, 20, 26)), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        thumbFrame.addView(playCircle, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER))
        col.addView(thumbFrame, lp(MATCH, thumbH))
        col.addView(text(title, if (tv) 14f else 13.5f, textColor(), tfBold).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), dp(8), dp(2), 0)
        }, lp(MATCH, WRAP))
        if (showSub) {
            col.addView(text(AppI18n.t(video.type), 12f, mutedColor(), tfRegular).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(2), dp(2), 0)
            }, lp(MATCH, WRAP))
        }
        clickable(col, onClick)
        applyTvFocusScale(col, 1.04f)
        return col.apply {
            layoutParams = lp(cardW, WRAP) { marginEnd = dp(10) }
        }
    }

    /** Full-screen Cast Info view: portrait, bio, personal facts, links, and clickable filmography. */
    private fun openPersonView(member: DetailsExtras.CastMember, onBack: () -> Unit) {
        resetTransientState()
        val tag = "person:${member.name}#${++detailsSerial}"
        screenTag = tag
        val tv = isAndroidTv()
        rerender = { openPersonView(member, onBack) }
        applySystemBarAppearance(lightContent = true)

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val col = vbox().apply {
            setPadding(0, topInset + dp(68), 0, dp(40) + bottomInset)
        }
        val heroHost = vbox()
        val creditsHost = vbox()
        col.addView(heroHost)
        col.addView(creditsHost)

        val tmdbKey = prefs.getString("meta_tmdb_api_key", "").orEmpty().trim()
        val defaultMetaLang = AppI18n.defaultMetadataLanguage(AppI18n.deviceLocale(this))
        val curLang = prefs.getString("meta_language", defaultMetaLang) ?: defaultMetaLang

        fun renderHero(info: DetailsExtras.PersonInfo, loading: Boolean) {
            heroHost.removeAllViews()
            val padH = dp(if (tv) 44 else 20)
            val hero = vbox().apply { setPadding(padH, 0, padH, dp(10)) }
            val topRow = hbox().apply { gravity = Gravity.TOP }
            val pW = dp(if (tv) 144 else 112)
            val pH = dp(if (tv) 196 else 152)
            val portraitBox = FrameLayout(this).apply {
                val (topHex, _) = artPalette(info.name)
                background = rounded(Color.parseColor(topHex), 18, withAlpha(textColor(), 36))
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, v.width, v.height, dpf(18f))
                    }
                }
            }
            val initLbl = text(info.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?", 42f, Color.WHITE, tfBold).apply {
                gravity = Gravity.CENTER
            }
            portraitBox.addView(initLbl, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
            val imgView = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
            }
            portraitBox.addView(imgView, FrameLayout.LayoutParams(MATCH, MATCH))
            if (!info.photoUrl.isNullOrBlank()) {
                val cached = images.get(info.photoUrl, pW)
                if (cached != null) {
                    imgView.setImageBitmap(cached); imgView.visibility = View.VISIBLE; initLbl.visibility = View.GONE
                } else {
                    imgView.tag = info.photoUrl
                    images.load(info.photoUrl, pW, pH) { bmp ->
                        if (bmp == null || isDestroyed || imgView.tag != info.photoUrl || !imgView.isAttachedToWindow) return@load
                        imgView.setImageBitmap(bmp); imgView.visibility = View.VISIBLE; initLbl.visibility = View.GONE
                    }
                }
            }
            topRow.addView(portraitBox, lp(pW, pH))

            val metaCol = vbox().apply { setPadding(dp(16), dp(2), 0, 0) }
            metaCol.addView(text(info.name, if (tv) 32f else 24f, textColor(), tfBlack).apply {
                setLineSpacing(0f, 1.05f)
            })
            val facts = buildList {
                if (info.knownFor.isNotBlank()) add(info.knownFor)
                if (info.birthday.isNotBlank()) add("${AppI18n.t("Born")} ${formatBirthFact(info.birthday, info.deathday)}")
                if (info.deathday.isNotBlank()) add("${AppI18n.t("Died")} ${formatIsoDate(info.deathday)}")
                if (info.birthplace.isNotBlank()) add(info.birthplace)
            }
            if (facts.isNotEmpty()) {
                metaCol.addView(text(facts.joinToString("\n"), 13f, mutedColor(), tfMedium).apply {
                    setPadding(0, dp(8), 0, 0)
                    setLineSpacing(0f, 1.25f)
                })
            }
            val links = hbox().apply { setPadding(0, dp(10), 0, 0) }
            if (info.imdbId?.startsWith("nm") == true) {
                links.addView(pill("IMDb", primary = false) { openUrl("https://www.imdb.com/name/${info.imdbId}/") },
                    lp(WRAP, WRAP) { marginEnd = dp(8) })
            }
            if (info.homepage.startsWith("https://")) {
                links.addView(pill(AppI18n.t("Website"), primary = false) { openUrl(info.homepage) })
            }
            if (links.childCount > 0) metaCol.addView(links)
            topRow.addView(metaCol, lp(0, WRAP) { weight = 1f })
            hero.addView(topRow)

            val bio = info.biography.trim()
            if (loading && bio.isEmpty()) {
                hero.addView(text(AppI18n.t("Loading biography and filmography…"), 14f, mutedColor(), tfRegular).apply {
                    setPadding(0, dp(16), 0, 0)
                })
            } else if (bio.isEmpty()) {
                hero.addView(text(AppI18n.t("No biography available."), 14f, mutedColor(), tfRegular).apply {
                    setPadding(0, dp(16), 0, 0)
                })
            } else {
                val longBio = bio.length > 360
                var expanded = !longBio
                val bioView = text(if (longBio) bio.take(360).trim() + "…" else bio, 14.5f, blend(mutedColor(), textColor(), 0.4f), tfRegular).apply {
                    setPadding(0, dp(16), 0, 0)
                    setLineSpacing(0f, 1.28f)
                }
                hero.addView(bioView)
                if (longBio) {
                    val toggle = text(AppI18n.t("Show More"), 13.5f, accentColor(), tfBold).apply {
                        setPadding(0, dp(8), dp(12), dp(4))
                    }
                    clickable(toggle) {
                        expanded = !expanded
                        bioView.text = if (expanded) bio else bio.take(360).trim() + "…"
                        toggle.text = AppI18n.t(if (expanded) "Show Less" else "Show More")
                    }
                    applyTvFocusScale(toggle, 1.05f)
                    hero.addView(toggle, lp(WRAP, WRAP))
                }
            }
            heroHost.addView(hero)
        }

        fun renderCredits(info: DetailsExtras.PersonInfo) {
            creditsHost.removeAllViews()
            val all = info.credits
            if (all.isEmpty()) return
            val moviesCount = all.count { !it.series }
            val seriesCount = all.count { it.series }

            creditsHost.addView(sectionTitle("Filmography"))
            var activeFilter = "All"
            val rowHost = FrameLayout(this)

            lateinit var rebuildRow: () -> Unit
            val chipSpecs = buildList {
                add("All" to "${AppI18n.t("All")} (${all.size})")
                if (moviesCount > 0) add("Movies" to "${AppI18n.t("Movies")} ($moviesCount)")
                if (seriesCount > 0) add("Series" to "${AppI18n.t("Series")} ($seriesCount)")
            }
            val chipHost = FrameLayout(this)
            fun rebuildChips() {
                chipHost.removeAllViews()
                val chips = chipSpecs.map { (key, lbl) ->
                    filterChip(lbl, key == activeFilter) {
                        activeFilter = key
                        rebuildChips()
                        rebuildRow()
                    }
                }
                chipHost.addView(chipRow(*chips.toTypedArray()))
            }

            rebuildRow = {
                val filtered = all.filter {
                    when (activeFilter) {
                        "Movies" -> !it.series
                        "Series" -> it.series
                        else -> true
                    }
                }
                val row = hbox().apply { setPadding(dp(20), dp(4), dp(20), dp(10)) }
                val cardW = dp(if (tv) 134 else 118)
                val posterH = (cardW * 1.5f).toInt()
                for (cr in filtered) {
                    val card = vbox().apply {
                        setPadding(dp(4), dp(4), dp(4), dp(6))
                        background = interactiveBg(Color.TRANSPARENT, 14)
                    }
                    val (topHex, botHex) = artPalette(cr.imdbId ?: "tmdb:${cr.tmdbId}")
                    val posterFrame = FrameLayout(this).apply {
                        clipToOutline = true
                        outlineProvider = object : android.view.ViewOutlineProvider() {
                            override fun getOutline(v: View, outline: android.graphics.Outline) {
                                outline.setRoundRect(0, 0, v.width, v.height, dpf(14f))
                            }
                        }
                    }
                    val art = ArtView(this).setArt(Color.parseColor(topHex), Color.parseColor(botHex), cr.title.hashCode())
                    bindArt(art, cr.posterUrl, cardW, posterH)
                    posterFrame.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
                    val typeTag = text(AppI18n.t(if (cr.series) "SERIES" else "MOVIE"), 9.5f, Color.WHITE, tfBold).apply {
                        background = rounded(Color.argb(175, 0, 0, 0), 999)
                        setPadding(dp(7), dp(2), dp(7), dp(2))
                    }
                    posterFrame.addView(typeTag, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply {
                        setMargins(dp(7), dp(7), 0, 0)
                    })
                    card.addView(posterFrame, lp(MATCH, posterH))
                    card.addView(text(cr.title, 13f, textColor(), tfBold).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(2), dp(7), dp(2), 0)
                    }, lp(MATCH, WRAP))
                    val sub = buildList {
                        if (cr.year > 0) add(cr.year.toString())
                        if (cr.role.isNotBlank()) add(cr.role)
                    }.joinToString(" · ")
                    if (sub.isNotBlank()) {
                        card.addView(text(sub, 11.5f, mutedColor(), tfRegular).apply {
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(dp(2), dp(2), dp(2), 0)
                        }, lp(MATCH, WRAP))
                    }
                    clickable(card) {
                        val openWithId: (String) -> Unit = { imdb ->
                            val existing = knownItems[imdb]
                            val target = existing ?: ShowItem(
                                id = imdb,
                                title = cr.title,
                                type = if (cr.series) "Series" else "Movie",
                                year = cr.year,
                                rating = "",
                                genre = "",
                                synopsis = "",
                                poster = cr.posterUrl,
                                background = "https://images.metahub.space/background/medium/$imdb/img",
                                artTopHex = topHex,
                                artBottomHex = botHex
                            )
                            openDetailsView(target)
                        }
                        if (cr.imdbId != null && cr.imdbId.startsWith("tt")) {
                            openWithId(cr.imdbId)
                        } else if (cr.tmdbId > 0L && tmdbKey.isNotBlank()) {
                            runNet {
                                val resolved = DetailsExtras.resolveImdbId(tmdbKey, cr.tmdbId, cr.series)
                                if (resolved != null) runOnUiThread { if (screenTag == tag) openWithId(resolved) }
                            }
                        }
                    }
                    applyTvFocusScale(card, 1.05f)
                    row.addView(card, lp(cardW, WRAP) { marginEnd = dp(8) })
                }
                rowHost.removeAllViews()
                rowHost.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    addView(row)
                }, FrameLayout.LayoutParams(MATCH, WRAP))
            }

            creditsHost.addView(chipHost, lp(MATCH, WRAP))
            creditsHost.addView(rowHost, lp(MATCH, WRAP))
            rebuildChips()
            rebuildRow()
        }

        val stub = DetailsExtras.PersonInfo(
            member.name, "", "", "", "", "", member.photoUrl, member.imdbId, member.tmdbId, member.traktSlug, "", emptyList()
        )
        renderHero(stub, loading = true)

        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        val back = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(135, 0, 0, 0), 999)
            addView(icon(R.drawable.ic_back, 24, Color.WHITE), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = "Back"
        }
        clickable(back) { onBack() }
        root.addView(back, FrameLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(dp(16), topInset + dp(10), 0, 0) })
        backAction = onBack

        rootContainer.removeAllViews()
        rootContainer.addView(root)

        runNet {
            val info = DetailsExtras.fetchPersonInfo(this, member, tmdbKey, curLang)
            runOnUiThread {
                if (screenTag != tag) return@runOnUiThread
                if (info == null) {
                    renderHero(stub, loading = false)
                } else {
                    renderHero(info, loading = false)
                    renderCredits(info)
                }
            }
        }
    }

    private fun formatIsoDate(iso: String): String {
        if (iso.length < 10) return iso
        return try {
            val parts = iso.substring(0, 10).split("-")
            val months = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
            val y = parts[0].toInt()
            val m = parts[1].toInt().coerceIn(1, 12)
            val d = parts[2].toInt()
            "${months[m - 1]} $d, $y"
        } catch (_: Exception) {
            iso
        }
    }

    private fun formatBirthFact(birthday: String, deathday: String): String {
        val formatted = formatIsoDate(birthday)
        return try {
            val bp = birthday.substring(0, 10).split("-").map { it.toInt() }
            val endCal = java.util.Calendar.getInstance()
            if (deathday.length >= 10) {
                val dp = deathday.substring(0, 10).split("-").map { it.toInt() }
                endCal.set(dp[0], dp[1] - 1, dp[2])
            }
            var age = endCal.get(java.util.Calendar.YEAR) - bp[0]
            val endM = endCal.get(java.util.Calendar.MONTH) + 1
            val endD = endCal.get(java.util.Calendar.DAY_OF_MONTH)
            if (endM < bp[1] || (endM == bp[1] && endD < bp[2])) age--
            if (age in 0..130) "$formatted ($age)" else formatted
        } catch (_: Exception) {
            formatted
        }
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

    private fun episodeCard(
        item: ShowItem,
        ep: CinemetaVideo,
        isResume: Boolean,
        onToggleWatched: () -> Unit,
        onClick: () -> Unit
    ): View {
        val watched = isWatchedLocallyOrTrakt(item, ep.season, ep.episode)
        val epPct = if (watched) 0 else episodeProgressFor(item, ep.season, ep.episode)
        val inProgress = !watched && (isResume || epPct in 1..99)
        val card = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = interactiveBg(Color.TRANSPARENT, 16)
            setPadding(0, dp(8), dp(4), dp(8))
        }
        val thumbW = dp(132)
        val thumbH = (thumbW * 0.56f).toInt()
        val thumb = FrameLayout(this)
        val art = ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex),
            item.seed + (ep.season * 1000 + ep.episode) * 7919).setCornerRadius(dpf(12f))
        thumb.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        bindArt(art, ep.thumbnail, thumbW, thumbH)
        if (watched) {
            thumb.addView(View(this).apply { background = rounded(Color.argb(95, 0, 0, 0), 12) }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        thumb.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(140, 0, 0, 0)) }
            addView(icon(R.drawable.ic_play, 20, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        if (watched) {
            thumb.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#22C55E")) }
                addView(icon(R.drawable.ic_check, 13, Color.WHITE), FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER))
                contentDescription = "Watched"
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        } else if (epPct in 1..99) {
            thumb.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = epPct
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 75))
            }, FrameLayout.LayoutParams(MATCH, dp(4), Gravity.BOTTOM).apply { setMargins(dp(6), 0, dp(6), dp(5)) })
        }
        card.addView(thumb, lp(thumbW, thumbH))
        val info = vbox().apply { setPadding(dp(14), dp(2), dp(8), 0) }
        info.addView(text("${ep.episode}. ${ep.title}", 15.5f, if (watched) blend(textColor(), mutedColor(), 0.35f) else textColor(), tfBold).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        val metaRow = hbox().apply { setPadding(0, dp(5), 0, dp(5)); gravity = Gravity.CENTER_VERTICAL }
        val metaText = listOf(formatAirDate(ep.released), item.duration).filter { it.isNotBlank() }.joinToString(" · ")
        if (metaText.isNotEmpty()) metaRow.addView(text(metaText, 13f, mutedColor(), tfMedium))
        if (watched) {
            metaRow.addView(text("✓ Watched", 11.5f, Color.WHITE, tfBold).apply {
                background = rounded(Color.parseColor("#16A34A"), 6)
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }, lp(WRAP, WRAP) { if (metaText.isNotEmpty()) marginStart = dp(8) })
        } else if (inProgress) {
            val progLabel = if (epPct in 1..99) "In progress · $epPct%" else "In progress"
            metaRow.addView(text(progLabel, 11.5f, onAccentColor(), tfBold).apply {
                background = rounded(accentColor(), 6)
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }, lp(WRAP, WRAP) { if (metaText.isNotEmpty()) marginStart = dp(8) })
        }
        if (metaRow.childCount > 0) info.addView(metaRow)
        if (ep.overview.isNotBlank()) {
            info.addView(text(ep.overview, 13f, mutedColor(), tfRegular).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        card.addView(info, lp(0, WRAP) { weight = 1f })
        val watchBtn = FrameLayout(this).apply {
            background = interactiveBg(if (watched) withAlpha(Color.parseColor("#22C55E"), 52) else surfaceColor(), 999)
            addView(
                icon(R.drawable.ic_check, 18, if (watched) Color.parseColor("#4ADE80") else mutedColor()),
                FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
            )
            contentDescription = if (watched) "Watched. Mark episode ${ep.episode} unwatched" else "Mark episode ${ep.episode} watched"
        }
        clickable(watchBtn) { onToggleWatched() }
        card.addView(watchBtn, lp(dp(38), dp(38)) { marginStart = dp(6) })
        card.contentDescription = "Episode ${ep.episode}, ${ep.title}" + if (watched) ", watched" else ""
        clickable(card, onClick)
        card.setOnLongClickListener { onToggleWatched(); true }
        return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(4) } }
    }

    private data class StreamBadge(val label: String, val color: Int)
    private data class ParsedStream(
        val provider: String,
        val quality: String,
        val headline: String,
        val details: String,
        val badges: List<StreamBadge>
    )

    /** Parses Stremio add-on stream name/title/description into quality, seeders, size, tags, source and details (like Desktop). */
    private fun parseAddonStream(st: AddonStream, fallbackTitle: String): ParsedStream {
        val isTorrent = st.url == null
        val all = st.name + "\n" + st.title
        val nameLines = st.name.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val titleLines = st.title.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // Clean canonical provider name (e.g. "Torrentio" even for "[RD+] Torrentio" or "torrentio.strem.fun")
        val firstName = nameLines.firstOrNull().orEmpty()
        val provider = canonicalAddonSourceName(st.addon, firstName)

        // Resolution / quality badge
        val resMatch = STREAM_RES_REGEX.find(all)?.groupValues?.get(1)?.lowercase(java.util.Locale.ROOT)
        val quality = when (resMatch) {
            "2160p", "4k" -> "4K"
            "1440p", "1080p", "720p", "480p" -> resMatch
            else -> nameLines.getOrNull(1)?.take(10)
                ?: if (isTorrent) "Torrent" else "HTTP"
        }

        // Headline (first line of title/description)
        val headline = titleLines.firstOrNull() ?: firstName.ifBlank { fallbackTitle }

        val badges = ArrayList<StreamBadge>()

        // Seeders (👤 215 or "215 seeds")
        val seedStr = STREAM_SEEDS_REGEX.find(all)?.groupValues?.get(1)
        val seeds = seedStr?.toIntOrNull()
        if (seeds != null) {
            val seedColor = when {
                seeds >= 25 -> Color.parseColor("#38C98E")
                seeds >= 5 -> Color.parseColor("#EAB308")
                else -> Color.parseColor("#EB5C6C")
            }
            badges += StreamBadge("● $seeds", seedColor)
        }

        // File size (💾 4.21 GB)
        STREAM_SIZE_REGEX.find(all)?.let { m ->
            badges += StreamBadge("${m.groupValues[1]} ${m.groupValues[2].uppercase(java.util.Locale.ROOT)}", textColor())
        }

        // Key video/audio tags (HDR / DV / HEVC / Atmos)
        val extraTags = ArrayList<String>()
        if (STREAM_DV_REGEX.containsMatchIn(all)) extraTags += "DV"
        else if (STREAM_HDR_REGEX.containsMatchIn(all)) extraTags += "HDR"
        if (STREAM_ATMOS_REGEX.containsMatchIn(all)) extraTags += "Atmos"
        else if (STREAM_HEVC_REGEX.containsMatchIn(all)) extraTags += "HEVC"
        for (t in extraTags.take(2)) {
            badges += StreamBadge(t, highlightColor())
        }

        // Source / indexer (⚙️ 1337x / Rutracker)
        val sourceName = STREAM_SOURCE_REGEX.find(all)?.groupValues?.get(1)?.trim()
            ?.substringBefore('\n')?.trim()?.take(18)
        if (!sourceName.isNullOrBlank()) {
            badges += StreamBadge(sourceName, mutedColor())
        }

        // Remaining detail lines (strip already-parsed 👤/💾/⚙️ tokens so info isn't repeated)
        val restParts = ArrayList<String>()
        for (line in titleLines.drop(1)) {
            val cleaned = line
                .replace(STREAM_SEEDS_REGEX, "")
                .replace(Regex("💾\\s*\\d+(?:[.,]\\d+)?\\s*(?:GB|MB|GiB|MiB)", RegexOption.IGNORE_CASE), "")
                .replace(STREAM_SOURCE_REGEX, "")
                .replace("👤", "")
                .replace("💾", "")
                .replace("⚙️", "")
                .replace("⚙", "")
                .replace(Regex("\\s{2,}"), " ")
                .trim(' ', '·', '|', '-', '/')
            if (cleaned.isNotEmpty()) restParts += cleaned
        }
        val details = when {
            restParts.isNotEmpty() -> restParts.joinToString(" · ")
            badges.isNotEmpty() -> ""
            isTorrent -> "BitTorrent"
            else -> runCatching { Uri.parse(st.url).host }.getOrNull() ?: "Direct HTTP"
        }

        return ParsedStream(provider, quality, headline, details, badges)
    }

    private fun streamCard(
        provider: String,
        quality: String,
        title: String,
        sub: String,
        badges: List<StreamBadge> = emptyList(),
        onDownload: (() -> Unit)? = null,
        onClick: () -> Unit
    ): View {
        val card = hbox().apply {
            background = interactiveBg(surfaceColor(), 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val left = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val qualPill = text(quality.ifBlank { "Stream" }, 12.5f, accentColor(), tfBlack).apply {
            gravity = Gravity.CENTER
            background = rounded(withAlpha(accentColor(), 36), 8)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        left.addView(qualPill, lp(WRAP, WRAP))
        left.addView(text(provider, 11.5f, mutedColor(), tfBold).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(5), 0, 0)
        }, lp(MATCH, WRAP))
        card.addView(left, lp(dp(78), WRAP))
        card.addView(View(this).apply { setBackgroundColor(dividerColor()) }, lp(dp(1), dp(44)) { marginStart = dp(10); marginEnd = dp(12) })
        val right = vbox()
        right.addView(text(title, 14f, textColor(), tfMedium).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.12f)
        })
        if (badges.isNotEmpty()) {
            val badgeRow = hbox().apply { setPadding(0, dp(6), 0, 0) }
            val badgeScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFocusable = false
            }
            val inner = hbox()
            for ((idx, b) in badges.withIndex()) {
                val pillView = text(b.label, 11.5f, b.color, tfBold).apply {
                    background = rounded(withAlpha(b.color, 26), 6)
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                    maxLines = 1
                }
                inner.addView(pillView, lp(WRAP, WRAP) { if (idx > 0) marginStart = dp(6) })
            }
            badgeScroll.addView(inner)
            badgeRow.addView(badgeScroll, lp(MATCH, WRAP))
            right.addView(badgeRow, lp(MATCH, WRAP))
        }
        if (sub.isNotBlank()) {
            right.addView(text(sub, 12f, mutedColor(), tfRegular).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(5), 0, 0)
            })
        }
        card.addView(right, lp(0, WRAP) { weight = 1f })
        card.addView(icon(R.drawable.ic_play, 22, accentColor()), lp(dp(22), dp(22)) { marginStart = dp(8) })
        clickable(card, onClick)
        if (onDownload == null) return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(10) } }
        // Separate D-pad stop next to the card: right from the card reaches Download.
        val wrap = hbox()
        wrap.addView(card, lp(0, WRAP) { weight = 1f })
        val dl = FrameLayout(this).apply {
            background = interactiveBg(surfaceColor(), 18)
            addView(icon(R.drawable.ic_download, 22, textColor()), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            contentDescription = "Download"
        }
        clickable(dl, onDownload)
        wrap.addView(dl, lp(dp(56), MATCH) { marginStart = dp(8) })
        return wrap.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(10) } }
    }

    /**
     * After ~350 ms of D-pad focus or mouse hover on a torrent stream [row], fetches its metadata in the background
     * (Settings → "Prepare torrents on hover / focus"), so Play skips the metadata wait. Only once a torrent has been
     * streamed before (the torrent notice was accepted), like the session warm-up.
     */
    private fun prefetchTorrentOnFocus(row: View, st: AddonStream?) {
        if (st == null) return
        val hash = st.infoHash ?: return
        val target = if (row.isFocusable) row else (row as? ViewGroup)?.getChildAt(0) ?: row
        val fire = Runnable {
            if (!isDestroyed && target.isAttachedToWindow && prefs.getBoolean(PREF_TORRENT_PREFETCH, true) &&
                prefs.getBoolean("torrent_used", false)
            ) {
                TorrentStreamer.prefetchMetadata(cacheDir, hash, st.name, st.trackers)
            }
        }
        val prevFocus = target.onFocusChangeListener
        target.setOnFocusChangeListener { v, hasFocus ->
            prevFocus?.onFocusChange(v, hasFocus)
            mainHandler.removeCallbacks(fire)
            if (hasFocus) mainHandler.postDelayed(fire, TORRENT_PREFETCH_DELAY_MS)
        }
        target.setOnHoverListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER -> {
                    mainHandler.removeCallbacks(fire)
                    mainHandler.postDelayed(fire, TORRENT_PREFETCH_DELAY_MS)
                }
                MotionEvent.ACTION_HOVER_EXIT -> if (!target.hasFocus()) mainHandler.removeCallbacks(fire)
            }
            false
        }
    }

    /** Queues an add-on stream (direct file or torrent) for download. */
    private fun downloadStream(title: String, epLabel: String, st: AddonStream) {
        val hash = st.infoHash
        val msg = if (st.url == null && hash != null) {
            Downloads.enqueueTorrent(this, title, epLabel, st.addon, hash, st.fileIdx, st.trackers)
        } else {
            Downloads.enqueueHttp(this, title, epLabel, st.addon, st.url ?: return)
        }
        downloadQueued(msg)
    }

    /** Toast for an enqueue result; asks once for the notification permission (progress / finished alerts). */
    private fun downloadQueued(error: String?) {
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            return
        }
        val waiting = Downloads.list().firstOrNull()?.state == DlState.WAITING_NETWORK
        Toast.makeText(this, if (waiting) "Added to Downloads · ${Downloads.waitingReason().lowercase()}" else "Added to Downloads",
            Toast.LENGTH_SHORT).show()
        if (!prefs.getBoolean("dl_notify_asked", false)) {
            prefs.edit().putBoolean("dl_notify_asked", true).apply()
            requestNotifyPermission()
        }
    }

    // endregion

    // region jellyfin

    /**
     * Jellyfin context handed to [openPlayer]: stream, headers, external subs and what to report. Mutable because the
     * player can switch streams mid-playback (transcoding fallback, quality change, api_key fallback).
     */
    private class JfPlayback(
        val client: JellyfinClient,
        val item: JfItem,
        var source: JfMediaSource,
        var playSessionId: String?,
        /** [JellyfinClient.PLAY_DIRECT] or [JellyfinClient.PLAY_TRANSCODE]. */
        var playMethod: String,
        var url: String,
        var subtitles: List<MpvPlayer.ExternalSub>,
        /** Bitrate cap of the current stream (bit/s); null = original quality. */
        var maxBitrate: Long?,
        /** Stream indexes the server was asked for (transcodes carry only that audio track); null = server default. */
        var audioIndex: Int?,
        var subtitleIndex: Int?,
        /** Leaves the player for the item last played (auto-play of the next episode keeps the same destination). */
        val exitTo: (JfItem) -> Unit
    ) {
        val itemId: String get() = item.id
        val mediaSourceId: String get() = source.id
        val headers: List<String> get() = client.mpvHeaders()
        val transcoding: Boolean get() = playMethod == JellyfinClient.PLAY_TRANSCODE
    }

    /** Preferred streaming quality from the player's Quality menu (bit/s); null = original / direct play. */
    private fun jfPreferredBitrate(): Long? = prefs.getLong("jf_max_bitrate", 0L).takeIf { it > 0L }

    private fun jfQualityLabel(bitrate: Long?): String = if (bitrate == null) "Original" else "${bitrate / 1_000_000} Mbps"

    /**
     * Stream URL and subtitles for [source]: the server's HLS transcode when it handed one out (or direct play isn't
     * allowed), else the file itself. Subtitles get an api_key fallback URL for servers that ignore auth headers.
     */
    private fun jfPlaybackFor(
        c: JellyfinClient, item: JfItem, source: JfMediaSource, playSessionId: String?, transcode: Boolean, maxBitrate: Long?,
        audioIndex: Int?, subtitleIndex: Int?, apiKeyInUrl: Boolean, exitTo: (JfItem) -> Unit
    ): JfPlayback {
        val hls = c.transcodeUrl(source)?.takeIf { transcode || !source.supportsDirectPlay }
        val transcoding = hls != null
        val base = hls ?: c.streamUrl(item.id, source.id, playSessionId)
        val subs = source.streams
            .filter { st ->
                st.type == "Subtitle" && st.index >= 0 &&
                    (st.isExternal || (transcoding && st.deliveryMethod == "External" && !st.isImageSubtitle))
            }
            .map { st ->
                val title = listOfNotNull(st.title, if (st.isForced) "Forced" else null).joinToString(" · ").ifBlank { null }
                val subUrl = c.subtitleUrl(item.id, source, st)
                MpvPlayer.ExternalSub(
                    url = if (apiKeyInUrl) c.withApiKey(subUrl) else subUrl,
                    title = title ?: st.language?.let { MpvPlayer.displayLanguage(it) } ?: "External",
                    lang = st.language,
                    fallbackUrl = c.withApiKey(subUrl),
                    key = st.index
                )
            }
        return JfPlayback(
            client = c, item = item, source = source, playSessionId = playSessionId,
            playMethod = if (transcoding) JellyfinClient.PLAY_TRANSCODE else JellyfinClient.PLAY_DIRECT,
            url = if (apiKeyInUrl) c.withApiKey(base) else base,
            subtitles = subs,
            maxBitrate = if (transcoding) maxBitrate else null,
            audioIndex = audioIndex, subtitleIndex = subtitleIndex,
            exitTo = exitTo
        )
    }

    /**
     * Asks the server how to play [item] (direct play, or a transcode at the preferred quality) off the main thread,
     * then opens the player, unless [isCurrent] says the user moved on meanwhile. [onFail] gets a user-facing message.
     */
    private fun jfStartPlayback(
        c: JellyfinClient, item: JfItem, startMs: Long, exitTo: (JfItem) -> Unit, isCurrent: () -> Boolean, onFail: (String) -> Unit
    ) {
        val pref = jfPreferredBitrate()
        runJf {
            val r = runCatching {
                if (pref == null) c.playbackInfo(item.id, req = JfPlayRequest(startMs = startMs)) to null
                else try {
                    c.playbackInfo(item.id, req = JfPlayRequest(maxBitrate = pref, forceTranscode = true, startMs = startMs)) to pref
                } catch (e: JellyfinException) {
                    // No transcoding for this user / server: play the original instead.
                    if (e.unauthorized) throw e
                    c.playbackInfo(item.id, req = JfPlayRequest(startMs = startMs)) to null
                }
            }
            mainHandler.post {
                if (isDestroyed || !isCurrent()) return@post
                val (info, bitrate) = r.getOrElse { e -> onFail(jfError(e)); return@post }
                val source = info.source ?: run { onFail("This item has no playable media on the server."); return@post }
                playJellyfin(c, item, source, info.playSessionId, startMs, bitrate, exitTo)
            }
        }
    }

    private fun jfDeviceId(): String {
        jfPrefs.getString("device_id", null)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = java.util.UUID.randomUUID().toString().replace("-", "")
        jfPrefs.edit().putString("device_id", id).apply()
        return id
    }

    private fun jfDeviceName(): String {
        val name = runCatching { android.provider.Settings.Global.getString(contentResolver, "device_name") }.getOrNull()
        return JellyfinClient.quoteParam(name?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Android").ifEmpty { "Android" }
    }

    /** A client without a session (connect / test); carries the device identity. */
    private fun jfBaseClient(): JellyfinClient =
        JellyfinClient("CosmiStream", jfDeviceName(), jfDeviceId(), CURRENT_VERSION, USER_AGENT)

    private fun jfLoadSession() {
        val server = jfPrefs.getString("server", null)
        val userId = jfPrefs.getString("user_id", null)
        val token = jfPrefs.getString("token", null)
        jellyfin = if (!server.isNullOrBlank() && !userId.isNullOrBlank() && !token.isNullOrBlank()) {
            jfBaseClient().withSession(JellyfinSession(server, userId, token,
                jfPrefs.getString("user_name", null).orEmpty(), jfPrefs.getString("server_name", null).orEmpty()))
        } else null
    }

    private fun jfSaveSession(s: JellyfinSession) {
        jfPrefs.edit()
            .putString("server", s.server)
            .putString("user_id", s.userId)
            .putString("token", s.token)
            .putString("user_name", s.userName)
            .putString("server_name", s.serverName)
            .apply()
        jellyfin = jfBaseClient().withSession(s)
        jfResetHome()
        loadJellyfinHome()
    }

    private fun jfDisconnect() {
        val old = jellyfin
        jellyfin = null
        jfPrefs.edit().remove("server").remove("user_id").remove("token").remove("user_name").remove("server_name").apply()
        jfResetHome()
        jfLibCache = null
        jfGridCaches.clear()
        jfSearchCache.clear()
        jfSearchErrors.clear()
        // Revoke the token on the server too; failures don't matter (it's forgotten locally either way).
        if (old != null) jfReport { old.logout() }
    }

    private fun jfResetHome() {
        jfHomeRequest++
        jfHomeState = JfState.IDLE
        jfHomeError = null
        jfAuthExpired = false
        jfResume = emptyList()
        jfNextUp = emptyList()
        jfViews = emptyList()
        jfLatest = emptyMap()
    }

    /** Runs Jellyfin browse work off the main thread, after any pending progress report (so it sees fresh watch state). */
    private fun runJf(task: () -> Unit) {
        val pending = jfPendingReport
        try {
            jfExecutor.execute {
                if (pending != null) runCatching { pending.get(4, TimeUnit.SECONDS) }
                task()
            }
        } catch (e: RejectedExecutionException) {
            // Activity destroyed.
        }
    }

    /** Fire-and-forget playback report on a serial executor that is drained (not interrupted) on destroy. */
    private fun jfReport(task: () -> Unit): Future<*>? {
        val wrapped = Runnable {
            try {
                task()
            } catch (t: Throwable) {
                // Messages never contain the token; keep the log to the failure type and text.
                Log.w(JF_LOG_TAG, "Jellyfin report failed: ${LogRedact.text(t.message)}")
            }
        }
        return try {
            jfReportExecutor.submit(wrapped)
        } catch (e: RejectedExecutionException) {
            Thread(wrapped, "cosmistream-jellyfin-report").start()
            null
        }
    }

    private fun jfError(t: Throwable): String = if (t is JellyfinException) t.message ?: "Jellyfin error" else friendlyError(t)

    private fun jfLibraryViews(): List<JfItem> =
        jfViews.filter { it.collectionType in JF_BROWSABLE_TYPES }

    /** Loads the Jellyfin home rows (resume, next up, views + latest per view). Keeps old data visible meanwhile. */
    private fun loadJellyfinHome() {
        val c = jellyfin ?: return
        val request = ++jfHomeRequest
        jfHomeState = JfState.LOADING
        jfHomeStale = false
        runJf {
            val resume = runCatching { c.resume() }
            val next = runCatching { c.nextUp() }
            val views = runCatching { c.views() }
            val latest = LinkedHashMap<String, List<JfItem>>()
            var latestError: Throwable? = null
            for (v in views.getOrNull().orEmpty().filter { it.collectionType in JF_LATEST_TYPES }) {
                runCatching { c.latest(v.id) }
                    .onSuccess { if (it.isNotEmpty()) latest[v.id] = it }
                    .onFailure { latestError = latestError ?: it }
            }
            mainHandler.post {
                if (isDestroyed || request != jfHomeRequest || jellyfin !== c) return@post
                val failures = listOfNotNull(resume.exceptionOrNull(), next.exceptionOrNull(), views.exceptionOrNull(), latestError)
                jfAuthExpired = failures.any { it is JellyfinException && it.unauthorized }
                resume.getOrNull()?.let { jfResume = it }
                next.getOrNull()?.let { jfNextUp = it }
                views.getOrNull()?.let { jfViews = it }
                if (views.isSuccess) jfLatest = latest
                val allFailed = resume.isFailure && next.isFailure && views.isFailure
                jfHomeState = if (allFailed) JfState.FAILED else JfState.READY
                jfHomeError = failures.firstOrNull()?.let { jfError(it) }
                onJellyfinHomeChanged()
            }
        }
    }

    /** Rebuilds the Jellyfin sections of Home / Library in place (no full re-render, so focus elsewhere survives). */
    private fun onJellyfinHomeChanged() {
        if (screenTag != TAG_SHELL) return
        jfHomeSection?.takeIf { it.isAttachedToWindow && activeTab == Tab.HOME }?.let { rebuildKeepingFocus(it) { buildJellyfinHome(it) } }
        jfLibSection?.takeIf { it.isAttachedToWindow && activeTab == Tab.LIBRARY }?.let { rebuildKeepingFocus(it) { buildJellyfinLibrarySection(it) } }
    }

    private fun rebuildKeepingFocus(container: LinearLayout, build: () -> Unit) {
        val hadFocus = container.hasFocus()
        build()
        if (hadFocus) container.requestFocus()
    }

    /** Status card for Jellyfin rows: error text + Retry (or Sign in when the token was rejected). */
    private fun jfNotice(message: String): View {
        val bar = hbox().apply {
            background = rounded(surfaceColor(), 20)
            setPadding(dp(16), dp(14), dp(12), dp(14))
        }
        bar.addView(iconTile(R.drawable.ic_info, 40))
        val col = vbox().apply { setPadding(dp(14), 0, dp(10), 0) }
        col.addView(text(if (jfAuthExpired) "Jellyfin sign-in needed" else "Can't reach Jellyfin", 16f, textColor(), tfBold))
        col.addView(text(message, 13.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(3), 0, 0) })
        bar.addView(col, lp(0, WRAP) { weight = 1f })
        if (jfAuthExpired) {
            bar.addView(pill("Sign in", primary = true) { activeTab = Tab.SETTINGS; settingsPage = PAGE_JELLYFIN; renderShell() })
        } else {
            bar.addView(pill("Retry", primary = true) { images.clearFailures(); loadJellyfinHome(); onJellyfinHomeChanged() })
        }
        return bar.apply { layoutParams = lp(MATCH, WRAP) { setMargins(dp(18), dp(18), dp(18), 0) } }
    }

    private fun buildJellyfinHome(container: LinearLayout) {
        container.removeAllViews()
        val c = jellyfin ?: return
        val hasData = jfResume.isNotEmpty() || jfNextUp.isNotEmpty() || jfLatest.isNotEmpty()
        if (!hasData) {
            when (jfHomeState) {
                JfState.IDLE, JfState.LOADING -> container.addView(loadingBlock("Loading your Jellyfin library…"))
                JfState.FAILED -> container.addView(jfNotice(jfHomeError ?: "Couldn't load your Jellyfin library"))
                JfState.READY -> jfHomeError?.let { container.addView(jfNotice(it)) }
            }
            return
        }
        if (jfAuthExpired) jfHomeError?.let { container.addView(jfNotice(it)) }
        val back = { renderShell() }
        val toggle: (JfItem) -> Unit = { jfQuickTogglePlayed(it) { _, ok -> if (ok) loadJellyfinHome() } }
        if (jfResume.isNotEmpty()) {
            container.addView(sectionTitle("Continue watching (Jellyfin)"))
            container.addView(jfWideRow(c, jfResume, showProgress = true, onLongPress = toggle) { openJfItem(it, back) })
        }
        if (jfNextUp.isNotEmpty()) {
            container.addView(sectionTitle("Next up"))
            container.addView(jfWideRow(c, jfNextUp, showProgress = false, onLongPress = toggle) { openJfItem(it, back) })
        }
        for (view in jfViews) {
            val items = jfLatest[view.id] ?: continue
            val browsable = view.collectionType in JF_BROWSABLE_TYPES
            container.addView(if (browsable) sectionTitle("Latest in ${view.name}", "All") { openJellyfinLibrary(view) }
                else sectionTitle("Latest in ${view.name}"))
            container.addView(jfPosterRow(c, items, onLongPress = toggle) { openJfItem(it, back) })
        }
    }

    /** Library tab: one tile per Jellyfin library, opening the paginated library screen. */
    private fun buildJellyfinLibrarySection(container: LinearLayout) {
        container.removeAllViews()
        val c = jellyfin ?: return
        val libs = jfLibraryViews()
        container.addView(sectionTitle("Jellyfin libraries").apply { setPadding(dp(20), dp(4), dp(16), dp(12)) })
        when {
            libs.isNotEmpty() -> {
                val hsv = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    clipToPadding = false
                    setPadding(dp(20), 0, dp(8), dp(8))
                }
                val row = hbox().apply { gravity = Gravity.TOP }
                val w = minOf((screenW() * 0.5f).toInt(), dp(240))
                val h = (w * 0.5625f).toInt()
                for (view in libs) {
                    val col = vbox().apply {
                        background = interactiveBg(Color.TRANSPARENT, 14)
                        contentDescription = view.name
                    }
                    val art = ArtView(this).setArt(Color.parseColor(artPalette(view.id).first), Color.parseColor(artPalette(view.id).second), view.id.hashCode())
                        .setFade(Color.argb(150, 0, 0, 0), 0.4f)
                        .setCornerRadius(dpf(14f))
                    val frame = FrameLayout(this)
                    frame.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
                    val label = text(view.name, 17f, Color.WHITE, tfBlack).apply {
                        gravity = Gravity.CENTER
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setShadowLayer(dpf(6f), 0f, dpf(2f), Color.argb(160, 0, 0, 0))
                    }
                    frame.addView(label, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(dp(10), 0, dp(10), 0) })
                    bindArt(art, view.primaryTag?.let { c.imageUrl(view.id, "Primary", it, 800) }, w, h) { label.visibility = View.GONE }
                    col.addView(frame, lp(w, h))
                    col.addView(text(view.name, 14.5f, textColor(), tfBold).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(2), dp(8), dp(2), dp(4))
                    }, lp(w, WRAP))
                    clickable(col) { openJellyfinLibrary(view) }
                    row.addView(col, lp(w, WRAP) { marginEnd = dp(14) })
                }
                hsv.addView(row)
                container.addView(hsv)
            }
            jfHomeState == JfState.LOADING || jfHomeState == JfState.IDLE ->
                container.addView(text("Loading libraries…", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
            jfHomeError != null -> container.addView(jfNotice(jfHomeError!!))
            else -> container.addView(text("No libraries on this server.", 13.5f, mutedColor(), tfRegular).apply {
                setPadding(dp(22), 0, dp(22), dp(8))
            })
        }
    }

    /** "S1 E3" for episodes; "" otherwise. */
    private fun jfEpLabel(item: JfItem): String = when {
        !item.isEpisode -> ""
        item.parentIndexNumber >= 0 && item.indexNumber >= 0 -> "S${item.parentIndexNumber} E${item.indexNumber}"
        item.indexNumber >= 0 -> "E${item.indexNumber}"
        else -> ""
    }

    /** Series name for episodes, the item's own name otherwise. */
    private fun jfDisplayTitle(item: JfItem): String = if (item.isEpisode) item.seriesName ?: item.name else item.name

    private fun jfRuntime(ms: Long): String {
        val total = (ms / 60_000L).toInt()
        return when {
            total <= 0 -> ""
            total < 60 -> "${total}m"
            total % 60 == 0 -> "${total / 60}h"
            else -> "${total / 60}h ${total % 60}m"
        }
    }

    private fun jfPercent(item: JfItem): Int {
        val ud = item.userData
        if (ud.played) return 100
        if (ud.playedPercentage > 0.0) return ud.playedPercentage.toInt().coerceIn(0, 100)
        return if (item.runTimeTicks > 0L) (ud.positionTicks * 100 / item.runTimeTicks).toInt().coerceIn(0, 100) else 0
    }

    private fun jfMetaLine(item: JfItem): CharSequence {
        val parts = ArrayList<String>()
        if (item.communityRating > 0.0) parts += "★ " + String.format(java.util.Locale.US, "%.1f", item.communityRating)
        if (item.officialRating.isNotBlank()) parts += item.officialRating
        if (item.year > 0) parts += item.year.toString()
        jfRuntime(item.runtimeMs).takeIf { it.isNotEmpty() }?.let { parts += it }
        when {
            item.isSeries -> parts += "Series"
            item.isMovie -> parts += "Movie"
        }
        val plain = parts.joinToString("  ·  ")
        return android.text.SpannableString(plain).apply {
            if (plain.startsWith("★")) {
                setSpan(android.text.style.ForegroundColorSpan(highlightColor()), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun jfWideRow(c: JellyfinClient, items: List<JfItem>, showProgress: Boolean, onLongPress: ((JfItem) -> Unit)? = null, onClick: (JfItem) -> Unit): View {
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
                contentDescription = listOf(jfDisplayTitle(item), jfEpLabel(item)).filter { it.isNotBlank() }.joinToString(", ")
            }
            val (top, bottom) = artPalette(item.id)
            val frame = FrameLayout(this)
            val art = ArtView(this).setArt(Color.parseColor(top), Color.parseColor(bottom), item.id.hashCode()).setCornerRadius(dpf(14f))
            frame.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
            bindArt(art, c.wideUrl(item, 800) ?: c.posterUrl(item, 800), w, h)
            frame.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(130, 0, 0, 0)) }
                addView(icon(R.drawable.ic_play, 22, Color.WHITE), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            val pct = jfPercent(item)
            if (showProgress && pct in 1..99) {
                frame.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = pct
                    progressTintList = ColorStateList.valueOf(accentColor())
                    progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 60))
                }, FrameLayout.LayoutParams(MATCH, dp(3), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(8)) })
            }
            col.addView(frame, lp(w, h))
            col.addView(text(jfDisplayTitle(item), 15.5f, textColor(), tfBold).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(10), dp(2), 0)
            }, lp(w, WRAP))
            val left = if (showProgress && item.runtimeMs > 0L && item.userData.positionMs > 0L) {
                "${((item.runtimeMs - item.userData.positionMs) / 60_000L).coerceAtLeast(1)}m left"
            } else ""
            val sub = listOf(jfEpLabel(item), if (item.isEpisode) item.name else "", left).filter { it.isNotBlank() }.joinToString(" · ")
            col.addView(text(sub.ifEmpty { if (item.year > 0) item.year.toString() else " " }, 13f, mutedColor(), tfMedium).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(4), dp(2), dp(4))
            }, lp(w, WRAP))
            clickable(col) { onClick(item) }
            if (onLongPress != null && item.canMarkPlayed) col.setOnLongClickListener { onLongPress(item); true }
            row.addView(col, lp(w, WRAP) { marginEnd = dp(14) })
        }
        hsv.addView(row)
        return hsv
    }

    private fun jfPosterRow(c: JellyfinClient, items: List<JfItem>, onLongPress: ((JfItem) -> Unit)? = null, onClick: (JfItem) -> Unit): View {
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(20), 0, dp(8), 0)
        }
        val row = hbox()
        val w = dp(128)
        for (item in items) {
            val card = jfPosterCard(c, item, w) { onClick(item) }
            if (onLongPress != null && item.canMarkPlayed) card.setOnLongClickListener { onLongPress(item); true }
            row.addView(card, lp(w, (w * 1.5f).toInt()) { marginEnd = dp(12) })
        }
        hsv.addView(row)
        return hsv
    }

    /** 2:3 poster like [posterCard], with watched / unwatched-count badges and resume progress from Jellyfin UserData. */
    private fun jfPosterCard(c: JellyfinClient, item: JfItem, widthPx: Int, onClick: () -> Unit): View {
        val card = FrameLayout(this).apply {
            foreground = focusRingForeground(16)
            contentDescription = jfDisplayTitle(item)
        }
        val (top, bottom) = artPalette(item.id)
        val art = ArtView(this).setArt(Color.parseColor(top), Color.parseColor(bottom), item.id.hashCode())
            .setFade(Color.argb(200, 0, 0, 0), 0.55f)
            .setCornerRadius(dpf(16f))
        card.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        val scale = widthPx / dpf(128f)
        val wordmark = text(jfDisplayTitle(item).uppercase(), 17f * scale, Color.WHITE, tfBlack)
        card.addView(wordmark.apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.02f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(dpf(6f), 0f, dpf(2f), Color.argb(160, 0, 0, 0))
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(8), 0, dp(8), (dp(18) * scale).toInt()) })
        val ud = item.userData
        when {
            ud.played -> card.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accentColor()) }
                contentDescription = "Watched"
                addView(icon(R.drawable.ic_check, 14, onAccentColor()), FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
            item.isSeries && ud.unplayedCount > 0 -> card.addView(text(if (ud.unplayedCount > 99) "99+" else ud.unplayedCount.toString(),
                11.5f, onAccentColor(), tfBold).apply {
                gravity = Gravity.CENTER
                background = rounded(accentColor(), 999)
                setPadding(dp(7), dp(3), dp(7), dp(3))
                minWidth = dp(22)
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
        }
        bindArt(art, c.posterUrl(item, 400) ?: c.musicArtUrl(item, 400), widthPx, (widthPx * 1.5f).toInt()) {
            wordmark.visibility = View.GONE
            art.setFade(Color.argb(90, 0, 0, 0), 0.8f)
        }
        val pct = jfPercent(item)
        if (!ud.played && ud.positionTicks > 0L && pct in 1..99) {
            card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 70))
            }, FrameLayout.LayoutParams(MATCH, dp(4), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(6)) })
        }
        clickable(card, onClick)
        return card
    }

    /** Opens the right screen for a Jellyfin item: series details (on the episode), movie details, or a library. */
    private fun openJfItem(item: JfItem, onBack: () -> Unit) {
        val seriesId = item.seriesId
        when {
            (item.isEpisode || item.type == "Season") && seriesId != null -> {
                val seed = JfItem(
                    id = seriesId, name = item.seriesName ?: item.name, type = "Series",
                    seriesPrimaryTag = item.seriesPrimaryTag,
                    primaryTag = item.seriesPrimaryTag,
                    parentBackdropItemId = item.parentBackdropItemId, parentBackdropTags = item.parentBackdropTags
                )
                openJellyfinDetails(seriesId, seed, focusEpisode = item.takeIf { it.isEpisode }, onBack = onBack)
            }
            item.isMusicAlbum -> openJfAlbum(item, onBack)
            item.isMusicArtist -> openJfArtist(item, onBack)
            item.isAudio -> jfPlayTrack(item, onBack)
            item.isPhoto -> jellyfin?.let { c -> openJfPhotoViewer(c, listOf(item), 0, onBack) }
            item.isBook -> jfOpenBook(item)
            item.type == "PhotoAlbum" || (item.type == "Folder" && item.mediaType.isEmpty() && item.collectionType.isEmpty()) ->
                openJfPhotoFolder(item, onBack)
            item.isFolder -> openJellyfinLibrary(item)
            else -> openJellyfinDetails(item.id, item, onBack = onBack)
        }
    }

    /** Paginated grid of a library's movies and series (sorted by name), with "Load more". */
    private fun openJellyfinLibrary(view: JfItem) {
        val c = jellyfin ?: run { renderShell(); return }
        val toShell = { jfGridCaches.clear(); renderShell() }
        when (view.collectionType) {
            "music" -> { openJfMusicLibrary(view); return }
            "photos", "homevideos" -> { openJfPhotoFolder(view, toShell); return }
            "books" -> { openJfBooks(view); return }
        }
        resetTransientState()
        val tag = "jflib:${view.id}#${++detailsSerial}"
        screenTag = tag
        rerender = { openJellyfinLibrary(view) }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        val cache = jfLibCache?.takeIf { it.viewId == view.id && it.client === c }
            ?: JfLibCache(view.id, c).also { jfLibCache = it }
        var loading = false
        var error: String? = null

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val body = vbox()
        val back: () -> Unit = { jfLibCache = null; renderShell() }
        pageHeader(body, view.name, showBack = true) { back() }
        val countText = text("", 13.5f, mutedColor(), tfMedium).apply { setPadding(dp(22), 0, dp(22), dp(10)) }
        body.addView(countText)
        val grid = vbox()
        body.addView(grid)
        val footer = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), dp(8), dp(20), 0) }
        body.addView(footer, lp(MATCH, WRAP))
        body.addView(spacer(40 + (bottomInset / resources.displayMetrics.density).toInt()))
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        lateinit var loadPage: () -> Unit
        val cardsById = HashMap<String, View>()

        fun renderGrid(focusId: String?) {
            grid.removeAllViews()
            cardsById.clear()
            val sidePad = dp(20)
            val gap = dp(12)
            val widthDp = screenW() / resources.displayMetrics.density
            val cols = maxOf(3, (widthDp / 150f).toInt())
            val cellW = (screenW() - sidePad * 2 - gap * (cols - 1)) / cols
            val cellH = (cellW * 1.5f).toInt()
            val inner = vbox().apply { setPadding(sidePad, dp(4), sidePad, 0) }
            for (chunk in cache.items.chunked(cols)) {
                val row = hbox().apply { gravity = Gravity.TOP }
                for ((i, item) in chunk.withIndex()) {
                    val card = jfPosterCard(c, item, cellW) {
                        cache.focusId = item.id
                        openJfItem(item) { openJellyfinLibrary(view) }
                    }
                    if (item.canMarkPlayed) card.setOnLongClickListener {
                        // Long-press (touch, or a long OK on a remote): toggle watched in place.
                        jfQuickTogglePlayed(item, apply = { updated ->
                            val i = cache.items.indexOfFirst { it.id == updated.id }
                            if (i >= 0 && screenTag == tag) {
                                cache.items[i] = updated
                                renderGrid(updated.id)
                            }
                        }) { _, _ -> }
                        true
                    }
                    cardsById[item.id] = card
                    row.addView(card, lp(cellW, cellH) { if (i > 0) marginStart = gap })
                }
                inner.addView(row, lp(MATCH, WRAP) { bottomMargin = gap })
            }
            grid.addView(inner)
            countText.text = when {
                cache.total < 0 -> ""
                cache.total == 0 -> ""
                else -> "${cache.items.size} of ${cache.total} titles"
            }
            focusId?.let { id -> cardsById[id]?.let { v -> v.post { v.requestFocus() } } }
        }

        fun renderFooter() {
            footer.removeAllViews()
            val err = error
            when {
                loading -> footer.addView(loadingBlock(if (cache.items.isEmpty()) "Loading ${view.name}…" else "Loading more…"))
                err != null -> {
                    footer.addView(text(err, 14f, mutedColor(), tfRegular).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)) })
                    footer.addView(pill("Retry", primary = true) { loadPage() })
                }
                cache.total >= 0 && cache.items.size < cache.total ->
                    footer.addView(pill("Load more", primary = false) { loadPage() }, lp(WRAP, WRAP) { topMargin = dp(4) })
                cache.total == 0 -> footer.addView(emptyState(R.drawable.ic_library, "Nothing here", "This library has no movies or series."))
            }
        }

        loadPage = {
            if (!loading) {
                loading = true
                error = null
                renderFooter()
                val start = cache.items.size
                runJf {
                    val r = runCatching { c.libraryItems(view.id, start, JF_PAGE_SIZE) }
                    mainHandler.post {
                        if (isDestroyed || screenTag != tag || !grid.isAttachedToWindow) return@post
                        loading = false
                        r.onSuccess { page ->
                            val firstNew = page.items.firstOrNull { n -> cache.items.none { it.id == n.id } }
                            val known = cache.items.mapTo(HashSet()) { it.id }
                            cache.items += page.items.filter { known.add(it.id) }
                            // A short page means the end even if the server's total says otherwise.
                            cache.total = if (page.items.size < JF_PAGE_SIZE) cache.items.size else maxOf(page.total, cache.items.size)
                            renderGrid(if (start > 0) firstNew?.id else null)
                        }.onFailure { error = jfError(it) }
                        renderFooter()
                    }
                }
            }
        }

        renderGrid(cache.focusId)
        renderFooter()
        if (cache.items.isEmpty()) loadPage()

        backAction = back
        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    /**
     * Jellyfin details: backdrop + title block, Play / Resume (+ Start over), overview and facts; series get season
     * chips and episodes with watched / progress state. Data is fetched fresh on every visit (watch state changes).
     */
    private fun openJellyfinDetails(itemId: String, seed: JfItem?, focusEpisode: JfItem? = null, onBack: () -> Unit = { renderShell() }) {
        val c = jellyfin ?: run { renderShell(); return }
        resetTransientState()
        val tag = "jfdetails:$itemId#${++detailsSerial}"
        screenTag = tag
        var item: JfItem? = seed?.takeIf { it.id == itemId }
        var loadError: String? = null
        var seasons: List<JfItem> = emptyList()
        var shownSeasonId: String? = focusEpisode?.seasonId
        val episodesBySeason = HashMap<String, List<JfItem>>()
        val episodeErrors = HashMap<String, String>()
        val loadingSeasons = HashSet<String>()
        var target: JfItem? = focusEpisode
        var playPending = false
        rerender = { openJellyfinDetails(itemId, item ?: seed, target, onBack) }
        applySystemBarAppearance(lightContent = true)

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val col = vbox()
        val backdropH = (screenH() * 0.52f).toInt().coerceIn(dp(360), dp(560))
        val backdrop = FrameLayout(this)
        val (artTop, artBottom) = artPalette(itemId)
        val backdropArt = ArtView(this).setArt(Color.parseColor(artTop), Color.parseColor(artBottom), itemId.hashCode())
            .setFade(bgColor(), 0.35f, topScrim = true)
        backdrop.addView(backdropArt, FrameLayout.LayoutParams(MATCH, MATCH))
        val titleBlock = vbox().apply { setPadding(dp(20), 0, dp(20), dp(4)) }
        val eyebrowView = text("", 12.5f, highlightColor(), tfBold).apply { letterSpacing = 0.12f }
        titleBlock.addView(eyebrowView)
        val titleView = text(item?.name ?: "", 36f, Color.WHITE, tfBlack).apply {
            letterSpacing = -0.02f
            setLineSpacing(0f, 0.9f)
            setPadding(0, dp(8), 0, 0)
            setShadowLayer(dpf(14f), 0f, dpf(3f), Color.argb(140, 0, 0, 0))
        }
        titleBlock.addView(titleView)
        val metaView = text("", 14f, withAlpha(Color.WHITE, 220), tfMedium).apply { setPadding(0, dp(10), 0, 0) }
        titleBlock.addView(metaView)
        backdrop.addView(titleBlock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        col.addView(backdrop, lp(MATCH, backdropH))

        val content = vbox().apply { setPadding(dp(20), dp(18), dp(20), 0) }
        val playRow = hbox()
        val play = hbox().apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 999)
        }
        play.addView(icon(R.drawable.ic_play, 24, onAccentColor()))
        val playText = text("Loading…", 16f, onAccentColor(), tfBold).apply { setPadding(dp(8), 0, 0, 0) }
        play.addView(playText)
        playRow.addView(play, lp(0, dp(52)) { weight = 1f })
        val startOver = pill("Start over", primary = false) {}
        startOver.visibility = View.GONE
        playRow.addView(startOver, lp(WRAP, dp(52)) { marginStart = dp(10) })
        content.addView(playRow, lp(MATCH, WRAP))
        val statusView = text("", 13.5f, mutedColor(), tfMedium).apply {
            setPadding(dp(2), dp(10), 0, 0)
            visibility = View.GONE
        }
        content.addView(statusView)
        val actionsRow = hbox().apply { setPadding(0, dp(14), 0, 0) }
        content.addView(actionsRow, lp(MATCH, WRAP))
        val synopsisView = text("", 16f, blend(mutedColor(), textColor(), 0.35f), tfRegular).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(14), 0, 0)
        }
        content.addView(synopsisView)
        val infoView = text("", 13.5f, mutedColor(), tfRegular).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(10), 0, 0)
        }
        content.addView(infoView)
        content.addView(text("From Jellyfin · ${c.session?.serverName?.ifBlank { null } ?: "your server"}", 13.5f, mutedColor(), tfMedium).apply {
            setPadding(0, dp(10), 0, 0)
        })
        col.addView(content)
        val episodesSection = vbox()
        col.addView(episodesSection)
        col.addView(spacer(40 + (bottomInset / resources.displayMetrics.density).toInt()))

        fun showStatus(msg: String?) {
            statusView.text = msg.orEmpty()
            statusView.visibility = if (msg.isNullOrEmpty()) View.GONE else View.VISIBLE
        }


        /** What the main button plays: the movie / episode itself, or the series' target episode. */
        fun playTarget(): JfItem? {
            val it = item ?: return null
            return if (it.isSeries) target else it.takeIf { x -> x.isPlayable || !x.isFolder }
        }

        fun resumeMsOf(x: JfItem): Long = if (!x.userData.played && x.userData.positionMs >= 5_000L) x.userData.positionMs else 0L

        fun refreshPlay() {
            val it = item
            val t = playTarget()
            val resume = t?.let { x -> resumeMsOf(x) } ?: 0L
            val ep = t?.let { x -> jfEpLabel(x) }.orEmpty()
            playText.text = when {
                playPending -> "Starting…"
                it == null -> if (loadError != null) "Unavailable" else "Loading…"
                it.isSeries && t == null -> if (seasons.isEmpty() && loadError == null) "Loading…" else "Episodes"
                resume > 0L -> listOf("Resume", ep, "· ${formatTime(resume)}").filter { s -> s.isNotBlank() }.joinToString(" ")
                ep.isNotEmpty() -> "Play $ep"
                else -> "Play"
            }
            startOver.visibility = if (resume > 0L && !playPending) View.VISIBLE else View.GONE
        }

        var boundBackdrop: String? = null
        fun refreshHeader() {
            val it = item ?: run {
                titleView.text = seed?.name ?: ""
                return
            }
            eyebrowView.text = listOf(when {
                it.isSeries -> "SERIES"
                it.isMovie -> "MOVIE"
                it.isEpisode -> "EPISODE"
                else -> it.type.uppercase()
            }, "JELLYFIN").joinToString("  ·  ")
            titleView.text = jfDisplayTitle(it)
            metaView.text = jfMetaLine(it)
            synopsisView.text = it.overview
            synopsisView.visibility = if (it.overview.isBlank()) View.GONE else View.VISIBLE
            val info = buildList {
                if (it.genres.isNotEmpty()) add(it.genres.joinToString(" · "))
                if (it.isEpisode) add(listOf(jfEpLabel(it), it.name).filter { s -> s.isNotBlank() }.joinToString(" · "))
                if (it.userData.played) add("Watched")
                else if (it.isSeries && it.userData.unplayedCount > 0) add("${it.userData.unplayedCount} unwatched episode(s)")
            }.joinToString("\n")
            infoView.text = info
            infoView.visibility = if (info.isEmpty()) View.GONE else View.VISIBLE
            val url = c.backdropUrl(it, 1600)
            if (url != null && url != boundBackdrop) {
                boundBackdrop = url
                bindArt(backdropArt, url, screenW(), backdropH)
            }
        }

        fun startPlayback(x: JfItem, startMs: Long) {
            if (playPending) return
            playPending = true
            showStatus("Preparing playback…")
            refreshPlay()
            // Back from the player (also after auto-playing further episodes) lands here, on the episode last played.
            val exitTo: (JfItem) -> Unit = { last ->
                openJellyfinDetails(itemId, item ?: seed, if (last.isEpisode && last.seriesId == itemId) last else target, onBack)
            }
            jfStartPlayback(c, x, startMs, exitTo, isCurrent = { screenTag == tag }) { msg ->
                playPending = false
                showStatus("Can't play: $msg")
                refreshPlay()
            }
        }

        /** Resume / Start over choice when there is a saved position, else plays from the start. */
        fun playWithChoice(x: JfItem) {
            val resume = resumeMsOf(x)
            if (resume <= 0L) { startPlayback(x, 0L); return }
            AlertDialog.Builder(this)
                .setTitle(listOf(jfEpLabel(x), x.name).filter { it.isNotBlank() }.joinToString(" · "))
                .setItems(arrayOf("Resume from ${formatTime(resume)}", "Start over")) { _, which ->
                    startPlayback(x, if (which == 0) resume else 0L)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        lateinit var renderEpisodes: (Boolean) -> Unit
        lateinit var loadEpisodes: (String) -> Unit
        val episodeCards = ArrayList<Pair<JfItem, View>>()

        lateinit var renderActions: (Boolean) -> Unit
        /** Focus targets that survive a re-render: episode id / "season" / "item" -> the view to focus. */
        val toggleViews = HashMap<String, View>()
        /** Rebuilds the screen's state after a watched toggle (optimistic: the server is told afterwards). */
        fun applyPlayed(target0: JfItem, played: Boolean) {
            val it = item
            fun flip(x: JfItem): JfItem = x.copy(userData = x.userData.copy(played = played,
                positionTicks = if (played) 0L else x.userData.positionTicks, playedPercentage = if (played) 0.0 else x.userData.playedPercentage))
            when {
                it != null && target0.id == it.id -> {
                    item = flip(it).let { x -> if (x.isSeries) x.copy(userData = x.userData.copy(unplayedCount = if (played) 0 else x.userData.unplayedCount)) else x }
                    if (it.isSeries) {
                        for (k in episodesBySeason.keys.toList()) episodesBySeason[k] = episodesBySeason[k]!!.map(::flip)
                        seasons = seasons.map(::flip)
                    }
                }
                target0.type == "Season" -> {
                    seasons = seasons.map { s -> if (s.id == target0.id) flip(s) else s }
                    episodesBySeason[target0.id]?.let { eps -> episodesBySeason[target0.id] = eps.map(::flip) }
                }
                else -> for (k in episodesBySeason.keys.toList()) {
                    episodesBySeason[k] = episodesBySeason[k]!!.map { e -> if (e.id == target0.id) flip(e) else e }
                }
            }
            target = target?.let { t -> episodesBySeason.values.flatten().firstOrNull { e -> e.id == t.id } ?: t }
        }

        /** Marks [x] (item, season or episode) watched / unwatched: UI first, then the server; reverts on failure. */
        fun togglePlayed(x: JfItem, refocus: () -> Unit) {
            val played = !x.userData.played
            val before = Triple(item, seasons, HashMap(episodesBySeason))
            val beforeTarget = target
            applyPlayed(x, played)
            refreshHeader()
            refreshPlay()
            renderActions(false)
            renderEpisodes(false)
            refocus()
            jfHomeStale = true
            runJf {
                val r = runCatching { c.setPlayed(x.id, played) }
                mainHandler.post {
                    if (isDestroyed) return@post
                    r.onFailure { e ->
                        Toast.makeText(this, "Couldn't update \"${x.name}\": ${jfError(e)}", Toast.LENGTH_LONG).show()
                        if (screenTag != tag) return@post
                        item = before.first
                        seasons = before.second
                        episodesBySeason.clear()
                        episodesBySeason.putAll(before.third)
                        target = beforeTarget
                        refreshHeader()
                        refreshPlay()
                        renderActions(false)
                        renderEpisodes(false)
                    }
                }
            }
        }

        fun markTarget() {
            for ((ep, card) in episodeCards) {
                card.background = interactiveBg(if (ep.id == target?.id) withAlpha(accentColor(), 40) else Color.TRANSPARENT, 16)
            }
        }

        renderEpisodes = render@{ focusSeasonChip ->
            episodesSection.removeAllViews()
            episodeCards.clear()
            val it = item ?: return@render
            if (!it.isSeries) return@render
            episodesSection.addView(sectionTitle("Episodes"))
            if (seasons.isEmpty()) {
                episodesSection.addView(text(if (loadError != null) "Couldn't load seasons: $loadError" else "Loading seasons…",
                    13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
                return@render
            }
            val seasonId = shownSeasonId?.takeIf { id -> seasons.any { s -> s.id == id } } ?: seasons.first().id
            shownSeasonId = seasonId
            var focusChip: View? = null
            val chips = seasons.map { s ->
                val label = s.name.ifBlank { if (s.indexNumber == 0) "Specials" else "Season ${s.indexNumber}" }
                val badge = if (s.userData.played) " ✓" else ""
                filterChip(label + badge, s.id == seasonId) {
                    shownSeasonId = s.id
                    if (episodesBySeason[s.id] == null) loadEpisodes(s.id)
                    renderEpisodes(true)
                }.also { chip -> if (s.id == seasonId) focusChip = chip }
            }
            episodesSection.addView(chipRow(*chips.toTypedArray()))
            seasons.firstOrNull { s -> s.id == seasonId }?.let { season ->
                val label = if (season.userData.played) "Mark season unwatched" else "Mark season watched"
                val seasonToggle = pill(label, primary = false) { togglePlayed(season) { toggleViews["season"]?.requestFocus() } }
                seasonToggle.contentDescription = label
                toggleViews["season"] = seasonToggle
                episodesSection.addView(seasonToggle, lp(WRAP, WRAP) { setMargins(dp(20), 0, 0, dp(12)) })
            }
            val eps = episodesBySeason[seasonId]
            val err = episodeErrors[seasonId]
            when {
                eps == null && err != null -> {
                    episodesSection.addView(text("Couldn't load episodes: $err", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
                    episodesSection.addView(pill("Retry", primary = true) { loadEpisodes(seasonId); renderEpisodes(false) },
                        lp(WRAP, WRAP) { setMargins(dp(20), dp(4), 0, dp(8)) })
                }
                eps == null -> episodesSection.addView(text("Loading episodes…", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
                eps.isEmpty() -> episodesSection.addView(text("No episodes in this season.", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
                else -> {
                    val list = vbox().apply { setPadding(dp(20), 0, dp(20), 0) }
                    for (ep in eps) {
                        val card = jfEpisodeCard(c, it, ep, onToggleWatched = { togglePlayed(ep) { toggleViews[ep.id]?.requestFocus() } },
                            registerToggle = { v -> toggleViews[ep.id] = v }) {
                            target = ep
                            markTarget()
                            refreshPlay()
                            playWithChoice(ep)
                        }
                        episodeCards += ep to card
                        list.addView(card)
                    }
                    episodesSection.addView(list)
                    markTarget()
                }
            }
            if (focusSeasonChip) focusChip?.requestFocus()
        }

        /** Picks the episode the main button plays: requested one, then next up, partly watched, first unwatched, first. */
        fun chooseTarget(eps: List<JfItem>, wanted: String?) {
            target = eps.firstOrNull { it.id == wanted }
                ?: eps.firstOrNull { resumeMsOf(it) > 0L }
                ?: eps.firstOrNull { !it.userData.played }
                ?: eps.firstOrNull()
        }

        loadEpisodes = { seasonId ->
            val seriesId = item?.id
            if (seriesId != null && loadingSeasons.add(seasonId)) {
                episodeErrors.remove(seasonId)
                runJf {
                    val r = runCatching { c.episodes(seriesId, seasonId) }
                    mainHandler.post {
                        if (isDestroyed || screenTag != tag) return@post
                        loadingSeasons.remove(seasonId)
                        r.onSuccess { episodesBySeason[seasonId] = it }.onFailure { episodeErrors[seasonId] = jfError(it) }
                        if (shownSeasonId == seasonId) renderEpisodes(false)
                    }
                }
            }
        }

        fun loadAll() {
            loadError = null
            val requested = target
            runJf {
                val r = runCatching {
                    val full = c.item(itemId)
                    if (full.isSeries) {
                        val seasonList = c.seasons(full.id)
                        val next = runCatching { c.nextUp(1, full.id).firstOrNull() }.getOrNull()
                        var wantedId = requested?.id ?: next?.id
                        var season = seasonList.firstOrNull { it.id == (requested?.seasonId ?: next?.seasonId) }
                            ?: seasonList.firstOrNull { it.indexNumber > 0 && !it.userData.played }
                            ?: seasonList.firstOrNull { it.indexNumber > 0 }
                            ?: seasonList.firstOrNull()
                        var eps = season?.let { s -> runCatching { c.episodes(full.id, s.id) } }
                        // Back from the player after finishing the requested episode: move on to what's next.
                        if (requested != null && next != null && next.id != requested.id &&
                            eps?.getOrNull()?.firstOrNull { it.id == requested.id }?.userData?.played == true) {
                            wantedId = next.id
                            val nextSeason = seasonList.firstOrNull { it.id == next.seasonId }
                            if (nextSeason != null && nextSeason.id != season?.id) {
                                season = nextSeason
                                eps = runCatching { c.episodes(full.id, nextSeason.id) }
                            }
                        }
                        Triple(full, Triple(seasonList, season, eps), wantedId)
                    } else {
                        Triple(full, null, null)
                    }
                }
                mainHandler.post {
                    if (isDestroyed || screenTag != tag) return@post
                    r.onSuccess { (full, seriesData, wantedId) ->
                        item = full
                        if (seriesData != null) {
                            val (seasonList, season, eps) = seriesData
                            seasons = seasonList
                            if (season != null) {
                                shownSeasonId = season.id
                                eps?.onSuccess { list ->
                                    episodesBySeason[season.id] = list
                                    chooseTarget(list, wantedId)
                                }?.onFailure { e -> episodeErrors[season.id] = jfError(e) }
                            }
                        }
                    }.onFailure { e ->
                        loadError = jfError(e)
                        showStatus("Couldn't load details: $loadError")
                    }
                    refreshHeader()
                    refreshPlay()
                    renderActions(false)
                    renderEpisodes(false)
                    // TV: start on the main action once it means something.
                    if (!scroll.isInTouchMode && !root.hasFocus()) play.requestFocus()
                }
            }
        }

        renderActions = { focus ->
            actionsRow.removeAllViews()
            val it = item
            if (it != null && it.canMarkPlayed) {
                val played = it.userData.played
                val action = roundAction(R.drawable.ic_check, if (played) "Watched" else "Mark watched", played) {
                    togglePlayed(it) { toggleViews["item"]?.requestFocus() }
                }
                val circle = (action as LinearLayout).getChildAt(0)
                circle.contentDescription = if (played) "Watched. Mark as unwatched" else "Mark as watched"
                toggleViews["item"] = circle
                actionsRow.addView(action, lp(dp(96), WRAP))
                if (focus) circle.requestFocus()
            }
            // Original file of the movie / the episode the main button plays (GET /Items/{id}/Download).
            val dlTarget = playTarget()?.takeIf { x -> x.isPlayable && x.mediaType != "Audio" }
            if (dlTarget != null) {
                actionsRow.addView(roundAction(R.drawable.ic_download, "Download", false) {
                    val label = listOf(jfEpLabel(dlTarget), if (dlTarget.isEpisode) dlTarget.name else "").filter { x -> x.isNotBlank() }.joinToString(" · ")
                    val msg = runCatching {
                        Downloads.enqueueHttp(this, jfDisplayTitle(dlTarget), label, "Jellyfin", c.downloadUrl(dlTarget.id), c.downloadHeaders())
                    }.getOrElse { e -> jfError(e) }
                    downloadQueued(msg)
                }, lp(dp(96), WRAP))
            }
            actionsRow.visibility = if (actionsRow.childCount > 0) View.VISIBLE else View.GONE
        }

        clickable(play) {
            val it = item
            val t = playTarget()
            when {
                playPending -> Unit
                it == null && loadError != null -> { showStatus("Retrying…"); loadAll() }
                it == null -> Unit
                t == null -> episodeCards.firstOrNull()?.second?.requestFocus()
                    ?: Toast.makeText(this, "Pick an episode", Toast.LENGTH_SHORT).show()
                else -> startPlayback(t, resumeMsOf(t))
            }
        }
        clickable(startOver) { playTarget()?.let { startPlayback(it, 0L) } }

        refreshHeader()
        refreshPlay()
        renderActions(false)
        loadAll()

        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        val back = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(120, 0, 0, 0), 999)
            addView(icon(R.drawable.ic_back, 24, Color.WHITE), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = "Back"
        }
        clickable(back) { onBack() }
        root.addView(back, FrameLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(dp(16), topInset + dp(10), 0, 0) })
        backAction = onBack

        rootContainer.removeAllViews()
        rootContainer.addView(root)
        play.requestFocus()
    }

    /**
     * Episode row: still + title / date / state. [onToggleWatched] adds a D-pad reachable watched toggle at the end
     * (also on long-press of the row); [registerToggle] receives that button so the caller can refocus it.
     */
    private fun jfEpisodeCard(
        c: JellyfinClient, series: JfItem, ep: JfItem, onToggleWatched: (() -> Unit)? = null,
        registerToggle: (View) -> Unit = {}, onClick: () -> Unit
    ): View {
        val card = hbox().apply {
            gravity = Gravity.TOP
            background = interactiveBg(Color.TRANSPARENT, 16)
            setPadding(0, dp(8), 0, dp(8))
        }
        val thumbW = dp(132)
        val thumbH = (thumbW * 0.56f).toInt()
        val thumb = FrameLayout(this)
        val (top, bottom) = artPalette(series.id)
        val art = ArtView(this).setArt(Color.parseColor(top), Color.parseColor(bottom), ep.id.hashCode()).setCornerRadius(dpf(12f))
        thumb.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        // Episode still, falling back to the series' thumb / backdrop.
        bindArt(art, c.wideUrl(ep, 400) ?: c.backdropUrl(series, 400), thumbW, thumbH)
        thumb.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(140, 0, 0, 0)) }
            addView(icon(if (ep.userData.played) R.drawable.ic_check else R.drawable.ic_play, 20, Color.WHITE),
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        val pct = jfPercent(ep)
        if (!ep.userData.played && ep.userData.positionTicks > 0L && pct in 1..99) {
            thumb.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 70))
            }, FrameLayout.LayoutParams(MATCH, dp(3), Gravity.BOTTOM).apply { setMargins(dp(8), 0, dp(8), dp(6)) })
        }
        card.addView(thumb, lp(thumbW, thumbH))
        val info = vbox().apply { setPadding(dp(14), dp(2), 0, 0) }
        val number = if (ep.indexNumber >= 0) "${ep.indexNumber}. " else ""
        info.addView(text(number + ep.name, 15.5f, if (ep.userData.played) blend(textColor(), mutedColor(), 0.4f) else textColor(), tfBold).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        val metaRow = hbox().apply { setPadding(0, dp(5), 0, dp(5)) }
        val metaText = listOf(formatAirDate(ep.premiereDate), jfRuntime(ep.runtimeMs)).filter { it.isNotBlank() }.joinToString(" · ")
        if (metaText.isNotEmpty()) metaRow.addView(text(metaText, 13f, mutedColor(), tfMedium))
        val badge = when {
            ep.userData.played -> "Watched"
            ep.userData.positionTicks > 0L -> ep.runtimeMs.takeIf { it > 0L }?.let { "${((it - ep.userData.positionMs) / 60_000L).coerceAtLeast(1)}m left" } ?: "In progress"
            else -> null
        }
        if (badge != null) {
            val played = ep.userData.played
            metaRow.addView(text(badge, 11.5f, if (played) textColor() else onAccentColor(), tfBold).apply {
                background = rounded(if (played) blend(surfaceColor(), textColor(), 0.12f) else accentColor(), 6)
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }, lp(WRAP, WRAP) { if (metaText.isNotEmpty()) marginStart = dp(8) })
        }
        if (metaRow.childCount > 0) info.addView(metaRow)
        if (ep.overview.isNotBlank()) {
            info.addView(text(ep.overview, 13f, mutedColor(), tfRegular).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        card.addView(info, lp(0, WRAP) { weight = 1f })
        card.contentDescription = listOfNotNull("Episode ${ep.indexNumber}", ep.name, badge).joinToString(", ")
        clickable(card, onClick)
        if (onToggleWatched != null) {
            val played = ep.userData.played
            val toggle = FrameLayout(this).apply {
                background = interactiveBg(if (played) withAlpha(accentColor(), 60) else Color.TRANSPARENT, 999,
                    if (played) null else outlineColor())
                addView(icon(R.drawable.ic_check, 20, if (played) accentColor() else mutedColor()), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                contentDescription = if (played) "Watched. Mark episode ${ep.indexNumber} unwatched" else "Mark episode ${ep.indexNumber} watched"
            }
            clickable(toggle) { onToggleWatched() }
            card.addView(toggle, lp(dp(40), dp(40)) { marginStart = dp(8); gravity = Gravity.CENTER_VERTICAL })
            registerToggle(toggle)
            card.setOnLongClickListener { onToggleWatched(); true }
        }
        return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(4) } }
    }

    /** Opens the embedded player on a Jellyfin stream (token in HTTP headers, external subs added, progress reported). */
    private fun playJellyfin(
        c: JellyfinClient, item: JfItem, source: JfMediaSource, playSessionId: String?, startMs: Long, maxBitrate: Long?,
        exitTo: (JfItem) -> Unit
    ) {
        val playback = jfPlaybackFor(c, item, source, playSessionId, transcode = maxBitrate != null, maxBitrate = maxBitrate,
            audioIndex = null, subtitleIndex = null,
            apiKeyInUrl = false, exitTo = exitTo)
        val title = jfDisplayTitle(item)
        val subtitle = if (item.isEpisode) listOf(jfEpLabel(item), item.name).filter { it.isNotBlank() }.joinToString(" · ")
            else item.year.takeIf { it > 0 }?.toString()
        // Minimal ShowItem so the player's chapter-based intro skip / up-next works; Jellyfin progress is reported to the server.
        val showItem = ShowItem(
            id = "jellyfin:${item.id}", title = title, type = if (item.isEpisode) "Series" else "Movie",
            year = item.year, rating = "", genre = item.genres.firstOrNull().orEmpty(), synopsis = item.overview
        )
        openPlayer(title, subtitle, playback.url, showItem, startPositionMs = startMs, jellyfin = playback, onExit = { exitTo(item) })
    }

    /**
     * Watched toggle from a card's long-press: [apply] updates the UI at once (and again with the old item if the
     * server refuses); [onDone] gets the new item and whether the server accepted it.
     */
    private fun jfQuickTogglePlayed(item: JfItem, apply: ((JfItem) -> Unit)? = null, onDone: (JfItem, Boolean) -> Unit) {
        val c = jellyfin ?: return
        val played = !item.userData.played
        val ud = item.userData
        val updated = item.copy(userData = ud.copy(
            played = played,
            positionTicks = if (played) 0L else ud.positionTicks,
            playedPercentage = if (played) 0.0 else ud.playedPercentage,
            unplayedCount = if (played && item.isSeries) 0 else ud.unplayedCount
        ))
        apply?.invoke(updated)
        Toast.makeText(this, "${jfDisplayTitle(item)}: marked ${if (played) "watched" else "unwatched"}", Toast.LENGTH_SHORT).show()
        jfHomeStale = true
        runJf {
            val r = runCatching { c.setPlayed(item.id, played) }
            mainHandler.post {
                if (isDestroyed) return@post
                r.onFailure { e ->
                    apply?.invoke(item)
                    Toast.makeText(this, "Couldn't update \"${item.name}\": ${jfError(e)}", Toast.LENGTH_LONG).show()
                }
                onDone(updated, r.isSuccess)
            }
        }
    }

    // region jellyfin grids (music, photos, books)

    private enum class JfTileShape { POSTER, SQUARE }

    /**
     * Paged grid of Jellyfin items with "Load more", like the movie library screen. Pages stay in [jfGridCaches]
     * under [key] so coming back from an item restores the list and the focused tile.
     */
    private fun openJfGrid(
        key: String,
        title: String,
        shape: JfTileShape,
        emptyText: String,
        fetch: (JellyfinClient, Int, Int) -> JfPage,
        onBack: () -> Unit,
        reopen: () -> Unit,
        header: ((LinearLayout) -> Unit)? = null,
        onOpen: (JfItem, List<JfItem>) -> Unit
    ) {
        val c = jellyfin ?: run { renderShell(); return }
        resetTransientState()
        val tag = "jfgrid:$key#${++detailsSerial}"
        screenTag = tag
        rerender = reopen
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        val cache = jfGridCaches[key]?.takeIf { it.client === c } ?: JfLibCache(key, c).also { jfGridCaches[key] = it }
        var loading = false
        var error: String? = null

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val body = vbox()
        pageHeader(body, title, showBack = true) { onBack() }
        header?.invoke(body)
        val countText = text("", 13.5f, mutedColor(), tfMedium).apply { setPadding(dp(22), 0, dp(22), dp(10)) }
        body.addView(countText)
        val grid = vbox()
        body.addView(grid)
        val footer = vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), dp(8), dp(20), 0) }
        body.addView(footer, lp(MATCH, WRAP))
        body.addView(spacer(40 + (bottomInset / resources.displayMetrics.density).toInt()))
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        lateinit var loadPage: () -> Unit
        val tiles = HashMap<String, View>()

        fun renderGrid(focusId: String?) {
            grid.removeAllViews()
            tiles.clear()
            val sidePad = dp(20)
            val gap = dp(12)
            val widthDp = screenW() / resources.displayMetrics.density
            val cols = maxOf(3, (widthDp / (if (shape == JfTileShape.SQUARE) 140f else 150f)).toInt())
            val cellW = (screenW() - sidePad * 2 - gap * (cols - 1)) / cols
            val inner = vbox().apply { setPadding(sidePad, dp(4), sidePad, 0) }
            for (chunk in cache.items.chunked(cols)) {
                val row = hbox().apply { gravity = Gravity.TOP }
                for ((i, item) in chunk.withIndex()) {
                    val open = {
                        cache.focusId = item.id
                        onOpen(item, cache.items.toList())
                    }
                    val tile = if (shape == JfTileShape.POSTER) jfPosterCard(c, item, cellW, open) else jfSquareTile(c, item, cellW, open)
                    tiles[item.id] = tile
                    row.addView(tile, lp(cellW, if (shape == JfTileShape.POSTER) (cellW * 1.5f).toInt() else WRAP) { if (i > 0) marginStart = gap })
                }
                inner.addView(row, lp(MATCH, WRAP) { bottomMargin = gap })
            }
            grid.addView(inner)
            countText.text = if (cache.total > 0) "${cache.items.size} of ${cache.total}" else ""
            focusId?.let { id -> tiles[id]?.let { v -> v.post { v.requestFocus() } } }
        }

        fun renderFooter() {
            footer.removeAllViews()
            val err = error
            when {
                loading -> footer.addView(loadingBlock(if (cache.items.isEmpty()) "Loading $title…" else "Loading more…"))
                err != null -> {
                    footer.addView(text(err, 14f, mutedColor(), tfRegular).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12)) })
                    footer.addView(pill("Retry", primary = true) { loadPage() })
                }
                cache.total >= 0 && cache.items.size < cache.total ->
                    footer.addView(pill("Load more", primary = false) { loadPage() }, lp(WRAP, WRAP) { topMargin = dp(4) })
                cache.total == 0 -> footer.addView(emptyState(R.drawable.ic_library, "Nothing here", emptyText))
            }
        }

        loadPage = {
            if (!loading) {
                loading = true
                error = null
                renderFooter()
                val start = cache.items.size
                runJf {
                    val r = runCatching { fetch(c, start, JF_PAGE_SIZE) }
                    mainHandler.post {
                        if (isDestroyed || screenTag != tag || !grid.isAttachedToWindow) return@post
                        loading = false
                        r.onSuccess { page ->
                            val known = cache.items.mapTo(HashSet()) { it.id }
                            val fresh = page.items.filter { known.add(it.id) }
                            cache.items += fresh
                            cache.total = if (page.items.size < JF_PAGE_SIZE) cache.items.size else maxOf(page.total, cache.items.size)
                            renderGrid(if (start > 0) fresh.firstOrNull()?.id else null)
                        }.onFailure { error = jfError(it) }
                        renderFooter()
                    }
                }
            }
        }

        renderGrid(cache.focusId)
        renderFooter()
        if (cache.items.isEmpty()) loadPage()

        backAction = onBack
        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    /** Square tile (album art, artist, photo, folder) with a title / subtitle under it (photos: picture only). */
    private fun jfSquareTile(c: JellyfinClient, item: JfItem, w: Int, onClick: () -> Unit): View {
        val col = vbox().apply {
            background = interactiveBg(Color.TRANSPARENT, 14)
            contentDescription = listOf(item.name, if (item.isMusicAlbum) item.artistLine else "").filter { it.isNotBlank() }.joinToString(", ")
        }
        val frame = FrameLayout(this)
        val (top, bottom) = artPalette(item.id)
        val art = ArtView(this).setArt(Color.parseColor(top), Color.parseColor(bottom), item.id.hashCode()).setCornerRadius(dpf(12f))
        frame.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        val url = when {
            item.isPhoto -> c.primaryImageUrl(item.id, item.primaryTag, 400)
            item.isMusicAlbum || item.isAudio -> c.musicArtUrl(item, 400)
            item.primaryTag != null -> c.imageUrl(item.id, "Primary", item.primaryTag, 400)
            else -> null
        }
        val glyphRes = when {
            item.isPhoto -> null
            item.isPhotoFolder || item.isFolder -> R.drawable.ic_library
            item.type == "Video" -> R.drawable.ic_play
            item.isMusicArtist -> R.drawable.ic_person
            else -> null
        }
        if (glyphRes != null) {
            frame.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(140, 0, 0, 0)) }
                addView(icon(glyphRes, 18, Color.WHITE), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(8), 0, 0, dp(8)) })
        }
        bindArt(art, url, w, w)
        col.addView(frame, lp(w, w))
        if (!item.isPhoto) {
            col.addView(text(item.name, 14.5f, textColor(), tfBold).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(8), dp(2), 0)
            }, lp(w, WRAP))
            val sub = when {
                item.isMusicAlbum -> listOf(item.artistLine, if (item.year > 0) item.year.toString() else "").filter { it.isNotBlank() }.joinToString(" · ")
                (item.isPhotoFolder || item.isFolder) && item.childCount > 0 -> "${item.childCount} item${if (item.childCount == 1) "" else "s"}"
                else -> ""
            }
            if (sub.isNotEmpty()) {
                col.addView(text(sub, 12.5f, mutedColor(), tfMedium).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(2), dp(3), dp(2), dp(4))
                }, lp(w, WRAP))
            }
        }
        clickable(col, onClick)
        return col
    }

    /** Music library: albums or album artists (segmented switch), each opening its own screen. */
    private fun openJfMusicLibrary(view: JfItem) {
        val artists = jfMusicArtists
        val reopen = { openJfMusicLibrary(view) }
        openJfGrid(
            key = "music:${view.id}:${if (artists) "artists" else "albums"}",
            title = view.name,
            shape = JfTileShape.SQUARE,
            emptyText = if (artists) "No artists in this library." else "No albums in this library.",
            fetch = { c, start, limit -> if (artists) c.musicArtists(view.id, start, limit) else c.musicAlbums(view.id, start, limit) },
            onBack = { jfGridCaches.clear(); renderShell() },
            reopen = reopen,
            header = { body ->
                val row = hbox().apply { setPadding(dp(20), 0, dp(20), dp(12)) }
                row.addView(segmented(listOf("Albums", "Artists"), if (artists) "Artists" else "Albums") { pick ->
                    jfMusicArtists = pick == "Artists"
                    if (jfMusicArtists != artists) openJfMusicLibrary(view)
                }, lp(0, dp(40)) { weight = 1f })
                body.addView(row)
            }
        ) { item, _ -> if (item.isMusicArtist) openJfArtist(item, reopen) else openJfAlbum(item, reopen) }
    }

    private fun openJfArtist(artist: JfItem, onBack: () -> Unit) {
        val reopen = { openJfArtist(artist, onBack) }
        openJfGrid(
            key = "artist:${artist.id}",
            title = artist.name,
            shape = JfTileShape.SQUARE,
            emptyText = "No albums by ${artist.name} on this server.",
            fetch = { c, start, _ -> if (start > 0) JfPage(emptyList(), start, start) else c.artistAlbums(artist.id).let { JfPage(it, it.size, 0) } },
            onBack = onBack,
            reopen = reopen
        ) { item, _ -> openJfAlbum(item, reopen) }
    }

    /** Album: cover, title, artist, Play / Shuffle, and the track list (tap a track to play the album from there). */
    private fun openJfAlbum(seed: JfItem, onBack: () -> Unit) {
        val c = jellyfin ?: run { renderShell(); return }
        resetTransientState()
        val tag = "jfalbum:${seed.id}#${++detailsSerial}"
        screenTag = tag
        rerender = { openJfAlbum(seed, onBack) }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        var album = seed
        var tracks: List<JfItem>? = null
        var error: String? = null

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val body = vbox()
        pageHeader(body, "", showBack = true) { onBack() }
        val head = hbox().apply { gravity = Gravity.TOP; setPadding(dp(20), 0, dp(20), 0) }
        val coverW = minOf((screenW() * 0.36f).toInt(), dp(200))
        val (top, bottom) = artPalette(seed.id)
        val cover = ArtView(this).setArt(Color.parseColor(top), Color.parseColor(bottom), seed.id.hashCode()).setCornerRadius(dpf(14f))
        head.addView(cover, lp(coverW, coverW))
        val info = vbox().apply { setPadding(dp(18), dp(4), 0, 0) }
        info.addView(text("ALBUM · JELLYFIN", 12f, highlightColor(), tfBold).apply { letterSpacing = 0.12f })
        val titleView = text(seed.name, 24f, textColor(), tfBlack).apply { setPadding(0, dp(8), 0, 0); maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
        info.addView(titleView)
        val artistView = text("", 15f, blend(mutedColor(), textColor(), 0.4f), tfMedium).apply { setPadding(0, dp(6), 0, 0) }
        info.addView(artistView)
        val metaView = text("", 13.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(6), 0, 0) }
        info.addView(metaView)
        head.addView(info, lp(0, WRAP) { weight = 1f })
        body.addView(head)
        val buttons = hbox().apply { setPadding(dp(20), dp(18), dp(20), dp(6)) }
        val playBtn = pill("Play", primary = true) {}
        val shuffleBtn = pill("Shuffle", primary = false) {}
        buttons.addView(playBtn)
        buttons.addView(shuffleBtn, lp(WRAP, WRAP) { marginStart = dp(10) })
        body.addView(buttons)
        val list = vbox().apply { setPadding(dp(12), dp(8), dp(12), 0) }
        body.addView(list)
        body.addView(spacer(40 + (bottomInset / resources.displayMetrics.density).toInt()))
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        val reopen = { openJfAlbum(album, onBack) }
        var loadTracks: () -> Unit = {}
        fun play(queue: List<JfItem>, index: Int) {
            if (queue.isNotEmpty()) openJfAudioPlayer(c, queue, index.coerceIn(0, queue.lastIndex), reopen)
        }

        fun render() {
            artistView.text = album.artistLine
            titleView.text = album.name
            bindArt(cover, c.musicArtUrl(album, 400), coverW, coverW)
            list.removeAllViews()
            val t = tracks
            val err = error
            val totalMs = t?.sumOf { it.runtimeMs } ?: album.runtimeMs
            metaView.text = listOfNotNull(
                album.year.takeIf { it > 0 }?.toString(),
                t?.let { "${it.size} track${if (it.size == 1) "" else "s"}" },
                jfRuntime(totalMs).ifBlank { null }
            ).joinToString(" · ")
            when {
                t == null && err != null -> {
                    list.addView(text("Couldn't load the tracks: $err", 14f, mutedColor(), tfRegular).apply { setPadding(dp(10), dp(12), dp(10), dp(8)) })
                    list.addView(pill("Retry", primary = true) { error = null; render(); loadTracks() }, lp(WRAP, WRAP) { marginStart = dp(8) })
                }
                t == null -> list.addView(loadingBlock("Loading tracks…"))
                t.isEmpty() -> list.addView(text("This album has no tracks.", 14f, mutedColor(), tfRegular).apply { setPadding(dp(10), dp(12), dp(10), dp(8)) })
                else -> {
                    val multiDisc = t.map { it.parentIndexNumber }.distinct().size > 1
                    t.forEachIndexed { i, tr -> list.addView(jfTrackRow(tr, i, multiDisc, album.albumArtist ?: album.artistLine) { play(t, i) }) }
                }
            }
            playBtn.alpha = if (t.isNullOrEmpty()) 0.5f else 1f
            shuffleBtn.alpha = playBtn.alpha
        }

        fun loadTracksNow() {
            runJf {
                val r = runCatching {
                    val full = if (album.albumArtist == null && album.artists.isEmpty()) runCatching { c.item(album.id) }.getOrNull() else null
                    full to c.albumTracks(album.id)
                }
                mainHandler.post {
                    if (isDestroyed || screenTag != tag) return@post
                    r.onSuccess { (full, list) ->
                        full?.let { album = it }
                        tracks = list
                    }.onFailure { error = jfError(it) }
                    render()
                    if (!scroll.isInTouchMode && !root.hasFocus()) playBtn.requestFocus()
                }
            }
        }
        loadTracks = { loadTracksNow() }
        clickable(playBtn) { tracks?.let { play(it, 0) } }
        clickable(shuffleBtn) { tracks?.takeIf { it.isNotEmpty() }?.let { play(it.shuffled(), 0) } }
        render()
        loadTracksNow()

        backAction = onBack
        rootContainer.removeAllViews()
        rootContainer.addView(root)
        playBtn.requestFocus()
    }

    private fun jfTrackRow(track: JfItem, position: Int, showDisc: Boolean, albumArtist: String, onClick: () -> Unit): View {
        val row = hbox().apply {
            background = interactiveBg(Color.TRANSPARENT, 12)
            setPadding(dp(10), dp(11), dp(10), dp(11))
        }
        val number = when {
            track.indexNumber > 0 && showDisc && track.parentIndexNumber > 0 -> "${track.parentIndexNumber}.${track.indexNumber}"
            track.indexNumber > 0 -> track.indexNumber.toString()
            else -> (position + 1).toString()
        }
        row.addView(text(number, 14f, mutedColor(), tfMedium).apply { gravity = Gravity.END }, lp(dp(34), WRAP) { marginEnd = dp(14) })
        val col = vbox()
        col.addView(text(track.name, 15.5f, textColor(), tfBold).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val artists = track.artists.joinToString(", ")
        if (artists.isNotBlank() && !artists.equals(albumArtist, ignoreCase = true)) {
            col.addView(text(artists, 13f, mutedColor(), tfRegular).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0) })
        }
        row.addView(col, lp(0, WRAP) { weight = 1f })
        if (track.runtimeMs > 0L) row.addView(text(formatTime(track.runtimeMs), 13.5f, mutedColor(), tfMedium), lp(WRAP, WRAP) { marginStart = dp(10) })
        row.contentDescription = "${track.name}${if (artists.isNotBlank()) ", $artists" else ""}"
        clickable(row, onClick)
        return row
    }

    /** A single track (search result): plays its album from that track, or just the track. */
    private fun jfPlayTrack(track: JfItem, onBack: () -> Unit) {
        val c = jellyfin ?: return
        val tag = screenTag
        Toast.makeText(this, "Loading ${track.name}…", Toast.LENGTH_SHORT).show()
        runJf {
            val queue = track.albumId?.let { id -> runCatching { c.albumTracks(id) }.getOrNull() }
                ?.takeIf { list -> list.any { it.id == track.id } } ?: listOf(track)
            mainHandler.post {
                if (isDestroyed || screenTag != tag) return@post
                openJfAudioPlayer(c, queue, queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0), onBack)
            }
        }
    }

    /**
     * Now playing: audio-only mpv over a queue of tracks (cover, title / artist, seek, prev / play-pause / next,
     * queue list). Each track is reported to Jellyfin (Playing / Progress / Stopped). Playback ends when leaving the
     * screen or the app (no background service).
     */
    private fun openJfAudioPlayer(c: JellyfinClient, queue: List<JfItem>, startIndex: Int, onExit: () -> Unit) {
        resetTransientState()
        val tag = "jfaudio#${++detailsSerial}"
        screenTag = tag
        rerender = { }
        var onState: () -> Unit = {}
        var onError: (String, Int) -> Unit = { _, _ -> }
        val player = try {
            MpvPlayer(this, object : MpvPlayer.Listener {
                override fun onStateChanged() = onState()
                override fun onTracksChanged() = Unit
                override fun onChaptersChanged() = Unit
                override fun onError(message: String, httpStatus: Int) = onError(message, httpStatus)
            }, audioOnly = true)
        } catch (t: Throwable) {
            Toast.makeText(this, "Player unavailable: ${t.message ?: t.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            onExit()
            return
        }
        mpvPlayer = player
        player.setHttpHeaders(c.mpvHeaders())
        // The player stops when the app goes to the background (onStop); keep the screen from timing out meanwhile.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applySystemBarAppearance(lightContent = !isLight(bgColor()))

        var index = startIndex.coerceIn(0, queue.lastIndex)
        var started = false
        var lastReportAt = 0L
        var lastPos = -1L
        var lastPaused = false
        var apiKey = false
        var failures = 0
        var advancedFrom = -1

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val body = vbox()
        pageHeader(body, "Now playing", showBack = true) { onExit() }
        val coverW = minOf((screenW() * 0.62f).toInt(), (screenH() * 0.42f).toInt(), dp(340))
        val (top, bottom) = artPalette(queue[index].albumId ?: queue[index].id)
        val cover = ArtView(this).setArt(Color.parseColor(top), Color.parseColor(bottom), index).setCornerRadius(dpf(18f))
        body.addView(cover, lp(coverW, coverW) { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
        val titleView = text("", 22f, textColor(), tfBlack).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        body.addView(titleView, lp(MATCH, WRAP) { setMargins(dp(24), dp(18), dp(24), 0) })
        val artistView = text("", 15f, mutedColor(), tfMedium).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        body.addView(artistView, lp(MATCH, WRAP) { setMargins(dp(24), dp(6), dp(24), 0) })
        val errorView = text("", 13.5f, Color.parseColor("#FF6B6B"), tfMedium).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        body.addView(errorView, lp(MATCH, WRAP) { setMargins(dp(24), dp(8), dp(24), 0) })

        val posText = text("0:00", 13f, mutedColor(), tfMedium)
        val durText = text("--:--", 13f, mutedColor(), tfMedium).apply { gravity = Gravity.END }
        val seekBar = SeekBar(this).apply {
            max = 1
            keyProgressIncrement = SEEK_STEP_MS.toInt()
            progressTintList = ColorStateList.valueOf(accentColor())
            thumbTintList = ColorStateList.valueOf(accentColor())
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(textColor(), 50))
            contentDescription = "Seek"
        }
        val seekRow = hbox().apply { setPadding(dp(16), dp(14), dp(16), 0) }
        seekRow.addView(posText, lp(dp(52), WRAP))
        seekRow.addView(seekBar, lp(0, WRAP) { weight = 1f })
        seekRow.addView(durText, lp(dp(52), WRAP))
        body.addView(seekRow, lp(MATCH, WRAP))

        fun circleButton(res: Int, sizeDp: Int, iconDp: Int, desc: String, primary: Boolean, mirror: Boolean = false): FrameLayout =
            FrameLayout(this).apply {
                background = interactiveBg(if (primary) accentColor() else surfaceColor(), 999)
                addView(icon(res, iconDp, if (primary) onAccentColor() else textColor()).apply { if (mirror) scaleX = -1f },
                    FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER))
                contentDescription = desc
            }
        val controlsRow = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(8)) }
        val prevBtn = circleButton(R.drawable.ic_skip_next, 52, 26, "Previous track", primary = false, mirror = true)
        val playBtn = circleButton(R.drawable.ic_pause, 66, 32, "Play / pause", primary = true)
        val playIcon = playBtn.getChildAt(0) as ImageView
        val nextBtn = circleButton(R.drawable.ic_skip_next, 52, 26, "Next track", primary = false)
        controlsRow.addView(prevBtn, lp(dp(52), dp(52)))
        controlsRow.addView(playBtn, lp(dp(66), dp(66)) { marginStart = dp(22); marginEnd = dp(22) })
        controlsRow.addView(nextBtn, lp(dp(52), dp(52)))
        body.addView(controlsRow, lp(MATCH, WRAP))

        val queueSection = vbox().apply { setPadding(dp(12), 0, dp(12), 0) }
        body.addView(queueSection)
        body.addView(spacer(40 + (bottomInset / resources.displayMetrics.density).toInt()))
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        val queueRows = ArrayList<View>()
        lateinit var playIndex: (Int, Long) -> Unit
        fun renderQueue() {
            queueSection.removeAllViews()
            queueRows.clear()
            if (queue.size <= 1) return
            queueSection.addView(text("QUEUE", 12.5f, mutedColor(), tfBold).apply { letterSpacing = 0.1f; setPadding(dp(10), dp(18), 0, dp(6)) })
            queue.forEachIndexed { i, tr ->
                val row = jfTrackRow(tr, i, showDisc = false, albumArtist = tr.albumArtist.orEmpty()) { playIndex(i, 0L) }
                if (i == index) row.background = interactiveBg(withAlpha(accentColor(), 40), 12)
                queueRows += row
                queueSection.addView(row)
            }
        }

        fun reportStopped() {
            if (!started) return
            val tr = queue[index]
            val pos = if (player.fileLoaded) player.positionMs else lastPos.coerceAtLeast(0L)
            started = false
            jfPendingReport = jfReport { c.reportStopped(tr.id, tr.id, null, pos) }
            jfHomeStale = true
        }

        fun showTrack() {
            val tr = queue[index]
            titleView.text = tr.name
            artistView.text = listOf(tr.artistLine, tr.album.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
            bindArt(cover, c.musicArtUrl(tr, 800), coverW, coverW)
            errorView.visibility = View.GONE
            prevBtn.alpha = if (index > 0) 1f else 0.5f
            nextBtn.alpha = if (index < queue.lastIndex) 1f else 0.5f
            renderQueue()
        }

        playIndex = { i, startMs ->
            reportStopped()
            index = i.coerceIn(0, queue.lastIndex)
            advancedFrom = -1
            lastPos = -1L
            showTrack()
            val url = c.audioUrl(queue[index].id)
            player.load(if (apiKey) c.withApiKey(url) else url, startMs)
        }

        fun refreshPlayIcon() {
            playIcon.setImageResource(if (player.paused || player.eofReached) R.drawable.ic_play else R.drawable.ic_pause)
        }
        onState = { refreshPlayIcon() }
        onError = { message, status ->
            if ((status == 401 || status == 403) && !apiKey) {
                apiKey = true
                player.load(c.withApiKey(c.audioUrl(queue[index].id)), 0L)
            } else {
                failures++
                errorView.text = "Can't play “${queue[index].name}”: $message"
                errorView.visibility = View.VISIBLE
                // Skip a broken track, but don't loop through a queue that fails entirely.
                if (index < queue.lastIndex && failures < queue.size) mainHandler.postDelayed({
                    if (mpvPlayer === player && screenTag == tag) playIndex(index + 1, 0L)
                }, 1_500L)
            }
        }
        clickable(playBtn) { player.togglePause(); refreshPlayIcon() }
        clickable(prevBtn) {
            // Like most players: restart the track unless it just began.
            if (player.positionMs > 3_000L || index == 0) player.seekTo(0L) else playIndex(index - 1, 0L)
        }
        clickable(nextBtn) { if (index < queue.lastIndex) playIndex(index + 1, 0L) }

        var dragging = false
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                posText.text = formatTime(progress.toLong())
                if (!dragging) player.seekTo(progress.toLong())
            }
            override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) { dragging = false; player.seekTo(sb.progress.toLong()) }
        })

        playerKeyHandler = handler@{ e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@handler false
            when (e.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { player.togglePause(); refreshPlayIcon(); true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); refreshPlayIcon(); true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); refreshPlayIcon(); true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { nextBtn.performClick(); true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { prevBtn.performClick(); true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { player.seekBy(SEEK_STEP_MS); true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { player.seekBy(-SEEK_STEP_MS); true }
                else -> false
            }
        }
        progressRecorder = { reportStopped() }

        val tick = object : Runnable {
            override fun run() {
                if (mpvPlayer !== player) return
                player.poll()
                val pos = player.positionMs
                val dur = player.durationMs.takeIf { it > 0L } ?: queue[index].runtimeMs
                if (player.fileLoaded) {
                    failures = 0
                    val now = android.os.SystemClock.elapsedRealtime()
                    val paused = player.paused || player.eofReached
                    val tr = queue[index]
                    if (!started) {
                        started = true
                        lastReportAt = now
                        jfReport { c.reportStart(tr.id, tr.id, null, pos, paused) }
                    } else if (paused != lastPaused || now - lastReportAt >= JF_PROGRESS_INTERVAL_MS ||
                        (lastPos >= 0L && kotlin.math.abs(pos - lastPos) > 4_000L)) {
                        val event = if (paused != lastPaused) (if (paused) "Pause" else "Unpause") else "TimeUpdate"
                        lastReportAt = now
                        jfReport { c.reportProgress(tr.id, tr.id, null, pos, paused, event) }
                    }
                    lastPos = pos
                    lastPaused = paused
                    // keep-open pauses on the last frame: move on to the next track once.
                    if (player.eofReached && advancedFrom != index) {
                        advancedFrom = index
                        if (index < queue.lastIndex) playIndex(index + 1, 0L)
                    }
                }
                if (dur > 0L) {
                    seekBar.isEnabled = true
                    if (seekBar.max.toLong() != dur) seekBar.max = dur.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    if (!dragging) {
                        seekBar.progress = pos.toInt()
                        posText.text = formatTime(pos)
                    }
                    durText.text = formatTime(dur)
                } else {
                    seekBar.isEnabled = false
                }
                refreshPlayIcon()
                mainHandler.postDelayed(this, 500L)
            }
        }
        playerTickRunnable = tick
        mainHandler.post(tick)

        playIndex(index, 0L)
        // Leaving the app stops the music (onStop releases the player); come back to the album, not a dead screen.
        playerExit = onExit
        backAction = onExit
        rootContainer.removeAllViews()
        rootContainer.addView(root)
        playBtn.requestFocus()
    }

    /** Photo / home-video library level: folders open the next level, photos the viewer, videos their details. */
    private fun openJfPhotoFolder(folder: JfItem, onBack: () -> Unit) {
        val reopen = { openJfPhotoFolder(folder, onBack) }
        openJfGrid(
            key = "photos:${folder.id}",
            title = folder.name,
            shape = JfTileShape.SQUARE,
            emptyText = "This folder is empty.",
            fetch = { c, start, limit -> c.folderItems(folder.id, start, limit) },
            onBack = onBack,
            reopen = reopen
        ) { item, loaded ->
            val c = jellyfin
            when {
                item.isPhoto && c != null -> {
                    val photos = loaded.filter { it.isPhoto }
                    openJfPhotoViewer(c, photos, photos.indexOfFirst { it.id == item.id }.coerceAtLeast(0), reopen)
                }
                item.isPhotoFolder || item.isFolder -> openJfPhotoFolder(item, reopen)
                else -> openJfItem(item, reopen)
            }
        }
    }

    /** Full-screen photos: left / right (D-pad, swipe or the arrows), OK / tap toggles the overlay. */
    private fun openJfPhotoViewer(c: JellyfinClient, photos: List<JfItem>, start: Int, onExit: () -> Unit) {
        if (photos.isEmpty()) { onExit(); return }
        resetTransientState()
        val tag = "jfphoto#${++detailsSerial}"
        screenTag = tag
        rerender = { }
        applySystemBarAppearance(lightContent = true)
        var index = start.coerceIn(0, photos.lastIndex)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
        val spinner = ProgressBar(this).apply { isIndeterminate = true; indeterminateTintList = ColorStateList.valueOf(accentColor()) }
        root.addView(spinner, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        val failText = text("Couldn't load this photo", 15f, Color.WHITE, tfMedium).apply { visibility = View.GONE }
        root.addView(failText, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        val overlay = FrameLayout(this)
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        val topBar = hbox().apply {
            setPadding(dp(16), topInset + dp(10), dp(16), dp(24))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(170, 0, 0, 0), Color.TRANSPARENT))
        }
        val back = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(120, 0, 0, 0), 999)
            addView(icon(R.drawable.ic_back, 24, Color.WHITE), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            contentDescription = "Back"
        }
        clickable(back) { onExit() }
        topBar.addView(back, lp(dp(46), dp(46)))
        val nameView = text("", 16f, Color.WHITE, tfBold).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(dp(14), 0, dp(10), 0) }
        topBar.addView(nameView, lp(0, WRAP) { weight = 1f })
        val countView = text("", 14f, withAlpha(Color.WHITE, 200), tfMedium)
        topBar.addView(countView)
        overlay.addView(topBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        fun arrow(res: Int, desc: String, gravity: Int): FrameLayout = FrameLayout(this).apply {
            background = interactiveBg(Color.argb(110, 0, 0, 0), 999)
            addView(icon(res, 28, Color.WHITE), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
            contentDescription = desc
            overlay.addView(this, FrameLayout.LayoutParams(dp(52), dp(52), gravity or Gravity.CENTER_VERTICAL).apply { setMargins(dp(14), 0, dp(14), 0) })
        }
        val prev = arrow(R.drawable.ic_chevron_left, "Previous photo", Gravity.START)
        val next = arrow(R.drawable.ic_chevron_right, "Next photo", Gravity.END)

        val reqW = screenW().coerceAtMost(1920)
        val reqH = screenH().coerceAtMost(1920)
        fun urlOf(p: JfItem) = c.primaryImageUrl(p.id, p.primaryTag, reqW, reqH)
        fun show(i: Int) {
            index = i
            val p = photos[i]
            nameView.text = p.name
            countView.text = if (photos.size > 1) "${i + 1} / ${photos.size}" else ""
            prev.visibility = if (i > 0) View.VISIBLE else View.INVISIBLE
            next.visibility = if (i < photos.lastIndex) View.VISIBLE else View.INVISIBLE
            root.contentDescription = p.name
            failText.visibility = View.GONE
            val cached = images.get(urlOf(p), reqW)
            if (cached != null) {
                image.setImageBitmap(cached)
                spinner.visibility = View.GONE
            } else {
                image.setImageDrawable(null)
                spinner.visibility = View.VISIBLE
                images.load(urlOf(p), reqW, reqH) { bmp ->
                    if (isDestroyed || screenTag != tag || index != i) return@load
                    spinner.visibility = View.GONE
                    if (bmp != null) image.setImageBitmap(bmp) else failText.visibility = View.VISIBLE
                }
            }
            // Warm the neighbours so left / right feel instant.
            photos.getOrNull(i + 1)?.let { n -> images.load(urlOf(n), reqW, reqH) { } }
            photos.getOrNull(i - 1)?.let { n -> images.load(urlOf(n), reqW, reqH) { } }
        }
        fun step(d: Int) {
            val target = index + d
            if (target in photos.indices) show(target)
        }
        clickable(prev) { step(-1) }
        clickable(next) { step(1) }
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                overlay.visibility = if (overlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val dx = e2.x - (e1?.x ?: e2.x)
                if (kotlin.math.abs(dx) < dp(60) || kotlin.math.abs(velocityX) < kotlin.math.abs(velocityY)) return false
                step(if (dx < 0) 1 else -1)
                return true
            }
        })
        image.setOnTouchListener { _, ev -> gestures.onTouchEvent(ev) }
        playerKeyHandler = handler@{ e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@handler false
            // With the back button focused, D-pad keys navigate normally; otherwise they page through photos.
            if (back.isFocused) return@handler false
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { step(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_NEXT -> { step(1); true }
                KeyEvent.KEYCODE_DPAD_UP -> { overlay.visibility = View.VISIBLE; back.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    overlay.visibility = if (overlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    true
                }
                else -> false
            }
        }
        show(index)
        backAction = onExit
        rootContainer.removeAllViews()
        rootContainer.addView(root)
        root.requestFocus()
    }

    private fun openJfBooks(view: JfItem) {
        openJfGrid(
            key = "books:${view.id}",
            title = view.name,
            shape = JfTileShape.POSTER,
            emptyText = "No books in this library.",
            fetch = { c, start, limit -> c.books(view.id, start, limit) },
            onBack = { jfGridCaches.clear(); renderShell() },
            reopen = { openJfBooks(view) }
        ) { item, _ -> if (item.isBook) jfOpenBook(item) else openJfItem(item) { openJfBooks(view) } }
    }

    /**
     * Downloads a book (GET /Items/{id}/Download) into the app cache with a cancellable progress dialog, then hands
     * it to a reader app (ACTION_VIEW through the FileProvider). A downloaded copy is reused for a week.
     */
    private fun jfOpenBook(book: JfItem) {
        val c = jellyfin ?: return
        val dir = File(cacheDir, JF_BOOK_DIR)
        val safeId = book.id.filter { it.isLetterOrDigit() }.ifEmpty { "book" }
        val existing = dir.listFiles()?.firstOrNull { it.name.startsWith("$safeId.") && it.isFile && it.length() > 0 && !it.name.endsWith(".part") }
        if (existing != null && System.currentTimeMillis() - existing.lastModified() < JF_BOOK_MAX_AGE_MS) {
            jfViewFile(existing, jfMimeFor(existing.extension, null), book.name)
            return
        }
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
            progressTintList = ColorStateList.valueOf(accentColor())
        }
        val label = text("Downloading from your Jellyfin server…", 14f, textColor(), tfRegular).apply { setPadding(0, 0, 0, dp(12)) }
        val box = vbox().apply { setPadding(dp(24), dp(12), dp(24), dp(4)); addView(label); addView(bar, lp(MATCH, WRAP)) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(book.name)
            .setView(box)
            .setNegativeButton("Cancel") { _, _ -> cancelled.set(true) }
            .setOnCancelListener { cancelled.set(true) }
            .show()
        runJf {
            // Old downloads: keep the cache small.
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > JF_BOOK_MAX_AGE_MS }?.forEach { it.delete() }
            var lastUiAt = 0L
            val r = runCatching {
                val tmp = File(dir, "$safeId.download")
                val dl = c.download(book.id, tmp) { done, total ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastUiAt > 200L) {
                        lastUiAt = now
                        mainHandler.post {
                            if (total > 0L) {
                                bar.isIndeterminate = false
                                bar.progress = (done * 100 / total).toInt()
                                label.text = "Downloading… ${formatBytes(done)} of ${formatBytes(total)}"
                            } else {
                                label.text = "Downloading… ${formatBytes(done)}"
                            }
                        }
                    }
                    !cancelled.get()
                }
                val ext = (dl.fileName?.substringAfterLast('.', "")?.takeIf { it.length in 2..5 }
                    ?: book.container.split(',').firstOrNull()?.trim()?.takeIf { it.length in 2..5 }
                    ?: jfExtensionForMime(dl.contentType)).lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "bin" }
                val dest = File(dir, "$safeId.$ext")
                if (dest.exists()) dest.delete()
                if (!dl.file.renameTo(dest)) throw JellyfinException("Couldn't save the book on this device")
                dest to jfMimeFor(ext, dl.contentType)
            }
            mainHandler.post {
                if (isDestroyed) return@post
                runCatching { dialog.dismiss() }
                if (cancelled.get()) return@post
                r.onSuccess { (file, mime) -> jfViewFile(file, mime, book.name) }
                    .onFailure { e -> Toast.makeText(this, "Couldn't open \"${book.name}\": ${jfError(e)}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    /** ACTION_VIEW for a cached file through the FileProvider; explains what to do when no app handles the type. */
    private fun jfViewFile(file: File, mime: String, name: String) {
        val uri = try {
            androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", file)
        } catch (e: IllegalArgumentException) {
            Toast.makeText(this, "Couldn't share the file with a reader app", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            val ext = file.extension.uppercase().ifEmpty { "this" }
            AlertDialog.Builder(this)
                .setTitle("No app can open $ext files")
                .setMessage("\"$name\" was downloaded, but nothing on this device opens $ext files ($mime). " +
                    "Install an e-book or document reader that supports $ext (for EPUB, e.g. an EPUB reader; for PDF, a PDF viewer), then try again.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun jfMimeFor(ext: String, serverType: String?): String {
        val fromServer = serverType?.substringBefore(';')?.trim()?.lowercase()
            ?.takeIf { it.isNotEmpty() && it != "application/octet-stream" && it != "binary/octet-stream" }
        return when (ext.lowercase()) {
            "epub" -> "application/epub+zip"
            "pdf" -> "application/pdf"
            "mobi" -> "application/x-mobipocket-ebook"
            "azw", "azw3" -> "application/vnd.amazon.ebook"
            "fb2" -> "application/x-fictionbook+xml"
            "cbz" -> "application/vnd.comicbook+zip"
            "cbr" -> "application/vnd.comicbook-rar"
            "cb7" -> "application/x-cb7"
            "djvu" -> "image/vnd.djvu"
            "txt" -> "text/plain"
            else -> fromServer ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase()) ?: "application/octet-stream"
        }
    }

    private fun jfExtensionForMime(mime: String?): String = when (mime?.substringBefore(';')?.trim()?.lowercase()) {
        "application/epub+zip" -> "epub"
        "application/pdf" -> "pdf"
        "application/x-mobipocket-ebook" -> "mobi"
        "application/vnd.comicbook+zip" -> "cbz"
        "application/vnd.comicbook-rar" -> "cbr"
        null, "" -> "bin"
        else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime.substringBefore(';').trim()) ?: "bin"
    }

    // endregion

    // region jellyfin search (Explore)

    /** "From your Jellyfin" results for [q] (debounced); rebuilds [container] when they arrive if [isCurrent]. */
    private fun buildJfSearchSection(container: LinearLayout, q: String, typeFilter: String, isCurrent: () -> Boolean) {
        container.removeAllViews()
        val c = jellyfin ?: return
        if (jfSearchClient !== c) {
            jfSearchCache.clear()
            jfSearchErrors.clear()
            jfSearchClient = c
        }
        val key = q.trim().lowercase()
        if (key.isEmpty()) return
        val cached = jfSearchCache[key]
        val err = jfSearchErrors[key]
        val title = sectionTitle("From your Jellyfin")
        when {
            cached != null -> {
                val shown = cached.filter {
                    when (typeFilter) {
                        "Movies" -> it.isMovie
                        "Series" -> it.isSeries || it.isEpisode
                        else -> true
                    }
                }
                if (shown.isEmpty()) return
                container.addView(title)
                container.addView(jfPosterRow(c, shown) { openJfItem(it) { renderShell() } })
            }
            err != null -> {
                container.addView(title)
                container.addView(text("Jellyfin search failed: $err", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
            }
            else -> {
                container.addView(title)
                container.addView(text("Searching your Jellyfin…", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(22), 0, dp(22), dp(8)) })
                if (key in jfSearchInFlight) return
                jfSearchRunnable?.let { mainHandler.removeCallbacks(it) }
                val r = Runnable {
                    jfSearchRunnable = null
                    jfSearchInFlight += key
                    runJf {
                        val res = runCatching { c.search(q.trim(), 30) }
                        mainHandler.post {
                            jfSearchInFlight -= key
                            if (isDestroyed || jellyfin !== c) return@post
                            res.onSuccess {
                                jfSearchErrors.remove(key)
                                jfSearchCache.remove(key)
                                jfSearchCache[key] = it
                                while (jfSearchCache.size > 30) jfSearchCache.remove(jfSearchCache.keys.first())
                            }.onFailure { jfSearchErrors[key] = jfError(it) }
                            if (isCurrent() && container.isAttachedToWindow) buildJfSearchSection(container, q, typeFilter, isCurrent)
                        }
                    }
                }
                jfSearchRunnable = r
                mainHandler.postDelayed(r, SEARCH_DEBOUNCE_MS)
            }
        }
    }

    // endregion

    // region jellyfin settings

    private fun jfField(hint: String, value: String, inputType: Int, ime: Int, onChange: (String) -> Unit): EditText = EditText(this).apply {
        this.hint = hint
        setText(value)
        setTextColor(textColor())
        setHintTextColor(mutedColor())
        textSize = 15.5f
        setSingleLine()
        this.inputType = inputType
        imeOptions = ime
        background = rounded(Color.TRANSPARENT, 18, blend(surfaceColor(), textColor(), 0.14f), 1)
        setPadding(dp(18), 0, dp(14), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
        })
    }

    private fun onJellyfinPage(): Boolean = screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_JELLYFIN

    private fun buildJellyfinPage(body: LinearLayout) {
        val c = jellyfin
        val s = c?.session
        val errorColor = Color.parseColor("#FF6B6B")
        val status = text("", 14f, mutedColor(), tfMedium).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            setLineSpacing(0f, 1.15f)
            visibility = View.GONE
        }
        fun setStatus(msg: String?, error: Boolean) {
            status.text = msg.orEmpty()
            status.setTextColor(if (error) errorColor else mutedColor())
            status.visibility = if (msg.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        if (c != null && s != null) {
            body.addView(groupLabel("Connected"))
            val testRow = row("Test connection", "Check that the server is reachable and the sign-in still works", R.drawable.ic_sync) {}
            body.addView(group(listOf(
                row(s.serverName.ifBlank { "Media server" }, s.server, R.drawable.ic_globe),
                row("Signed in as", s.userName.ifBlank { "Media server user" }, R.drawable.ic_person),
                testRow,
                row("Disconnect", "Sign out and forget this server on this device", R.drawable.ic_close) {
                    AlertDialog.Builder(this)
                        .setTitle("Disconnect from Jellyfin?")
                        .setMessage("CosmiStream signs out of ${s.serverName.ifBlank { s.server }} and forgets the sign-in on this device.")
                        .setPositiveButton("Disconnect") { _, _ ->
                            jfDisconnect()
                            Toast.makeText(this, "Disconnected from Jellyfin", Toast.LENGTH_SHORT).show()
                            renderShell()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            ), hasIcons = true))
            body.addView(status)
            if (jfAuthExpired) setStatus("The server rejected the saved sign-in (password changed or session revoked). Disconnect, then sign in again.", true)
            clickable(testRow) {
                setStatus("Testing…", false)
                runJf {
                    val r = runCatching {
                        val info = c.publicInfo(s.server)
                        val views = c.views()
                        "Connected to ${info.name}${if (info.version.isNotBlank()) " (Jellyfin ${info.version})" else ""} · ${views.size} librar${if (views.size == 1) "y" else "ies"}"
                    }
                    mainHandler.post {
                        if (isDestroyed || !onJellyfinPage() || !status.isAttachedToWindow) return@post
                        r.onSuccess { setStatus(it, false) }.onFailure { setStatus(jfError(it), true) }
                    }
                }
            }
            body.addView(text("Your Jellyfin rows appear on Home, and your libraries under Library. Playback progress is reported back to the server.",
                14f, mutedColor(), tfRegular).apply {
                setPadding(dp(24), dp(16), dp(24), 0)
                setLineSpacing(0f, 1.15f)
            })
            return
        }

        body.addView(groupLabel("Connect to your server"))
        val form = vbox().apply { setPadding(dp(18), dp(4), dp(18), 0) }
        val urlField = jfField("Server address (http://192.168.1.10:8096 or https://host/emby)", jfFormUrl,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_NEXT) { jfFormUrl = it }
        val userField = jfField("Username", jfFormUser,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_NEXT) { jfFormUser = it }
        val passField = jfField("Password", jfFormPassword,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE) { jfFormPassword = it }
        form.addView(urlField, lp(MATCH, dp(54)) { bottomMargin = dp(12) })
        form.addView(userField, lp(MATCH, dp(54)) { bottomMargin = dp(12) })
        form.addView(passField, lp(MATCH, dp(54)))
        body.addView(form)
        val buttons = hbox().apply { setPadding(dp(18), dp(16), dp(18), 0) }
        lateinit var connect: () -> Unit
        val connectPill = pill("Connect", primary = true) { connect() }
        val testPill = pill("Test connection", primary = false) {}
        buttons.addView(connectPill)
        buttons.addView(testPill, lp(WRAP, WRAP) { marginStart = dp(10) })
        body.addView(buttons)
        body.addView(status)
        body.addView(text("Works with Jellyfin, Emby and Silo. Use the address you open the server with in a browser (Emby may need /emby at the end). LAN servers over http:// work. " +
            "Your password is sent only to your server and isn't stored; CosmiStream keeps the access token on this device.",
            14f, mutedColor(), tfRegular).apply {
            setPadding(dp(24), dp(16), dp(24), 0)
            setLineSpacing(0f, 1.15f)
        })

        fun setBusy(busy: Boolean) {
            jfFormBusy = busy
            connectPill.alpha = if (busy) 0.5f else 1f
            testPill.alpha = if (busy) 0.5f else 1f
        }
        if (jfFormBusy) {
            setBusy(true)
            setStatus("Connecting…", false)
        }

        clickable(testPill) {
            if (jfFormBusy) return@clickable
            val server = jfFormUrl
            val request = ++jfFormRequest
            setBusy(true)
            setStatus("Testing…", false)
            val base = jfBaseClient()
            runJf {
                val r = runCatching { base.publicInfo(server) }
                mainHandler.post {
                    if (isDestroyed || request != jfFormRequest) return@post
                    jfFormBusy = false
                    if (!onJellyfinPage() || !status.isAttachedToWindow) return@post
                    setBusy(false)
                    r.onSuccess { info ->
                        setStatus("Found ${info.name}${if (info.version.isNotBlank()) " · ${info.brand} ${info.version}" else " · ${info.brand}"}. Enter your username and password to connect.", false)
                    }.onFailure { setStatus(jfError(it), true) }
                }
            }
        }

        connect = connect@{
            if (jfFormBusy) return@connect
            val server = jfFormUrl
            val user = jfFormUser.trim()
            val password = jfFormPassword
            if (user.isEmpty()) {
                setStatus("Enter your username.", true)
                userField.requestFocus()
                return@connect
            }
            val normalized = runCatching { JellyfinClient.normalizeServer(server) }.getOrNull()
            if (normalized != null && needsCleartextCredentialWarning(normalized)) {
                warnCleartextCredentials(normalized, "Jellyfin") { connect() }
                return@connect
            }
            val request = ++jfFormRequest
            setBusy(true)
            setStatus("Connecting…", false)
            val base = jfBaseClient()
            runJf {
                val r = runCatching {
                    val info = base.publicInfo(server)
                    base.authenticate(server, user, password, info.name)
                }
                mainHandler.post {
                    if (isDestroyed || request != jfFormRequest) return@post
                    jfFormBusy = false
                    r.onSuccess { session ->
                        jfFormPassword = ""
                        jfSaveSession(session)
                        Toast.makeText(this, "Connected to ${session.serverName.ifBlank { "Jellyfin" }} as ${session.userName}", Toast.LENGTH_SHORT).show()
                        if (onJellyfinPage()) renderShell()
                    }.onFailure { e ->
                        if (!onJellyfinPage() || !status.isAttachedToWindow) return@post
                        setBusy(false)
                        setStatus(jfError(e), true)
                        if (e is JellyfinException && e.unauthorized) passField.requestFocus()
                    }
                }
            }
        }
        passField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { connect(); true } else false
        }
    }

    // endregion

    // endregion

    // region settings

    // region notifications

    /** Details bell: follow / unfollow, or mute / unmute for series that are followed through the Library. */
    private fun refreshBell(slot: FrameLayout, item: ShowItem) {
        val hadFocus = slot.hasFocus()
        slot.removeAllViews()
        if (!item.hasImdbId || !item.typeKnown) return
        val libSeries = item.isSeries && item.id in libraryIds
        val muted = item.id in ReleaseNotifications.muted(this)
        val explicit = ReleaseNotifications.isExplicitlyFollowed(this, item.id)
        val following = if (libSeries) !muted else explicit
        val upcoming = !item.isSeries && ReleaseTexts.parseInstant(item.released)?.isAfter(java.time.Instant.now()) == true
        val label = when {
            libSeries && muted -> "Muted"
            following -> "Following"
            upcoming -> "Notify me"
            else -> "Follow"
        }
        val iconRes = when {
            libSeries && muted -> R.drawable.ic_notifications_off
            following -> R.drawable.ic_notifications_active
            else -> R.drawable.ic_notifications
        }
        val view = roundAction(iconRes, label, following) {
            when {
                libSeries -> {
                    ReleaseNotifications.setMuted(this, item.id, !muted)
                    if (muted) ensureNotificationsOn()
                    Toast.makeText(this, if (muted) "You'll be notified about new episodes of ${item.title}"
                        else "Muted ${item.title}. It stays in your Library.", Toast.LENGTH_SHORT).show()
                }
                explicit -> {
                    ReleaseNotifications.unfollow(this, item.id)
                    Toast.makeText(this, "Unfollowed ${item.title}", Toast.LENGTH_SHORT).show()
                }
                else -> {
                    ReleaseNotifications.follow(this, Follow(item.id, item.stremioType, item.title, item.poster))
                    ensureNotificationsOn()
                    Toast.makeText(this, when {
                        item.isSeries -> "You'll be notified about new episodes of ${item.title}"
                        upcoming -> "You'll be notified when ${item.title} comes out"
                        else -> "Following ${item.title}"
                    }, Toast.LENGTH_SHORT).show()
                }
            }
            refreshBell(slot, item)
        }
        slot.addView(view, FrameLayout.LayoutParams(MATCH, WRAP))
        if (hadFocus) (view as? ViewGroup)?.getChildAt(0)?.requestFocus()
    }

    /** Following something turns release notifications on (once) and asks for the Android 13+ permission. */
    private fun ensureNotificationsOn() {
        if (!ReleaseNotifications.isEnabled(this)) {
            ReleaseNotifications.setEnabled(this, true)
            Toast.makeText(this, "Release notifications turned on", Toast.LENGTH_SHORT).show()
        }
        requestNotifyPermission()
    }

    private fun requestNotifyPermission(onResult: (Boolean) -> Unit = {}) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            onNotifyPermission = onResult
            try {
                notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } catch (e: Exception) {
                onNotifyPermission = null
                onResult(false)
            }
            return
        }
        onResult(ReleaseNotifications.canPost(this))
    }

    private fun openNotificationSettings() {
        runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
        }.onFailure {
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        }
    }

    private fun notifySummary(): String = when (ReleaseNotifications.mode(this)) {
        ReleaseNotifications.Mode.OFF -> "Off"
        ReleaseNotifications.Mode.PUSH -> "Push via your notifier"
        ReleaseNotifications.Mode.LOCAL -> "On · checked on this device"
    }

    private fun distributorLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun onNotifyPage(): Boolean = screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_NOTIFY

    /** Re-renders the Notifications page content in place (status / mode / follows changed). */
    private fun refreshNotifyPage() {
        if (isDestroyed || !onNotifyPage()) return
        val section = notifySection?.takeIf { it.isAttachedToWindow } ?: return
        // Don't pull the form out from under someone typing; the status line catches up on the next change.
        if (section.findFocus() is EditText) return
        rebuildKeepingFocus(section) { buildNotifyContent(section) }
    }

    private fun buildNotifyPage(body: LinearLayout) {
        val section = vbox()
        notifySection = section
        buildNotifyContent(section)
        body.addView(section, lp(MATCH, WRAP))
    }

    private fun buildNotifyContent(body: LinearLayout) {
        body.removeAllViews()
        val ctx = this
        val enabled = ReleaseNotifications.isEnabled(ctx)
        val mode = ReleaseNotifications.mode(ctx)
        val errorColor = Color.parseColor("#FF6B6B")
        fun note(msg: String, color: Int = mutedColor()): TextView = text(msg, 14f, color, tfRegular).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            setLineSpacing(0f, 1.15f)
        }

        // Master switch, mode and test
        body.addView(groupLabel("Release alerts"))
        val masterSwitch = toggle(enabled) {}
        val rows = ArrayList<View>()
        rows += row("Release notifications", "New episodes of followed series, and followed movies when they come out", trailing = masterSwitch) {
            val v = !masterSwitch.isChecked
            masterSwitch.isChecked = v
            ReleaseNotifications.setEnabled(ctx, v)
            if (v) requestNotifyPermission()
            refreshNotifyPage()
        }
        if (enabled && !ReleaseNotifications.canPost(ctx)) {
            rows += row("Notifications are blocked", "Allow notifications for CosmiStream in Android settings", R.drawable.ic_info) {
                if (Build.VERSION.SDK_INT >= 33) requestNotifyPermission { granted -> if (!granted) openNotificationSettings() }
                else openNotificationSettings()
            }
        }
        val dist = ReleaseNotifications.distributor(ctx)
        val modeSub = when (mode) {
            ReleaseNotifications.Mode.OFF -> "Turn on release notifications to get alerts."
            ReleaseNotifications.Mode.PUSH -> "Your CosmiStream notifier pushes alerts through ${dist?.let { distributorLabel(it) } ?: "your distributor"}, usually within minutes of a release."
            ReleaseNotifications.Mode.LOCAL -> {
                val last = ReleaseNotifications.localLastRun(ctx)
                val lastText = if (last > 0) "Last check " + android.text.format.DateUtils.getRelativeTimeSpanString(last).toString().lowercase() +
                    (ReleaseNotifications.localLastResult(ctx)?.let { " · $it" } ?: "") else "First check within the hour"
                val why = if (ReleaseNotifications.isPushConfigured(ctx)) "Push isn't working yet, so" else "No notifier connected:"
                "$why CosmiStream checks Cinemeta itself about every 6 hours. $lastText."
            }
        }
        rows += row("Mode", modeSub, trailing = valueText(when (mode) {
            ReleaseNotifications.Mode.OFF -> "Off"
            ReleaseNotifications.Mode.PUSH -> "Push"
            ReleaseNotifications.Mode.LOCAL -> "Local"
        }))
        rows += row("Send test notification", if (mode == ReleaseNotifications.Mode.PUSH) "Sent by your notifier through UnifiedPush" else "Posted by this device",
            R.drawable.ic_notifications) {
            requestNotifyPermission { granted ->
                if (!granted) {
                    notifyFormStatus = "Allow notifications first (Android settings → Apps → CosmiStream → Notifications)." to true
                    refreshNotifyPage()
                    return@requestNotifyPermission
                }
                notifyFormStatus = "Sending…" to false
                refreshNotifyPage()
                ReleaseNotifications.sendTest(ctx) { err ->
                    if (isDestroyed) return@sendTest
                    notifyFormStatus = if (err == null) "Test sent. It should appear in a few seconds." to false else "Test failed: $err" to true
                    refreshNotifyPage()
                }
            }
        }
        if (mode == ReleaseNotifications.Mode.LOCAL) {
            rows += row("Check now", "Look for new episodes and releases right away", R.drawable.ic_sync) {
                ReleaseNotifications.checkNow(ctx)
                Toast.makeText(ctx, "Checking followed titles…", Toast.LENGTH_SHORT).show()
            }
        }
        body.addView(group(rows, hasIcons = true))

        // Followed titles
        val muted = ReleaseNotifications.muted(ctx)
        val library = ReleaseNotifications.librarySeries(ctx)
        val libIds = library.mapTo(HashSet()) { it.id }
        val explicit = ReleaseNotifications.explicitFollows(ctx).filter { it.id !in libIds }
        val active = library.count { it.id !in muted } + explicit.size
        body.addView(groupLabel("Followed titles ($active)"))
        if (library.isEmpty() && explicit.isEmpty()) {
            body.addView(note("Nothing followed yet. Series you add to your Library are followed automatically; use the bell on a details page to follow other series or upcoming movies."))
        } else {
            val followRows = ArrayList<View>()
            for (f in library) {
                val isMuted = f.id in muted
                val sw = toggle(!isMuted) {}
                followRows += row(f.title, if (isMuted) "From Library · muted" else "From Library · new episodes", trailing = sw) {
                    ReleaseNotifications.setMuted(ctx, f.id, !isMuted)
                    refreshNotifyPage()
                }
            }
            for (f in explicit) {
                val kind = if (f.type == "series") "Series · new episodes" else "Movie · release"
                followRows += row(f.title, kind, trailing = text("Unfollow", 14f, accentColor(), tfBold)) {
                    AlertDialog.Builder(ctx)
                        .setTitle(f.title)
                        .setMessage("Stop notifications for ${f.title}?")
                        .setPositiveButton("Unfollow") { _, _ ->
                            ReleaseNotifications.unfollow(ctx, f.id)
                            refreshNotifyPage()
                        }
                        .setNeutralButton("Open details") { _, _ -> openDetailsView(itemForId(f.id, f.type, f.title, f.poster)) }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            body.addView(group(followRows, hasIcons = false))
        }

        // Notifier (UnifiedPush)
        body.addView(groupLabel("Push notifier (UnifiedPush)"))
        val distributors = ReleaseNotifications.installedDistributors(ctx)
        val status = text("", 14f, mutedColor(), tfMedium).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            setLineSpacing(0f, 1.15f)
            visibility = View.GONE
        }
        fun setStatus(msg: String?, error: Boolean) {
            status.text = msg.orEmpty()
            status.setTextColor(if (error) errorColor else mutedColor())
            status.visibility = if (msg.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        val shown = notifyFormStatus ?: ReleaseNotifications.status(ctx)
        setStatus(shown?.first, shown?.second ?: false)

        if (ReleaseNotifications.isPushConfigured(ctx)) {
            val server = ReleaseNotifications.server(ctx)
            val last = ReleaseNotifications.lastSync(ctx)
            body.addView(group(listOf(
                row("Notifier", server + if (last > 0) "\nFollows sent " + android.text.format.DateUtils.getRelativeTimeSpanString(last).toString().lowercase() else "",
                    R.drawable.ic_globe),
                notifyDistributorRow(distributors, configured = true),
                row("Reconnect", "Fetch the server key again and re-register this device", R.drawable.ic_sync) {
                    notifyFormServer = server
                    notifyConnect(server, ReleaseNotifications.token(ctx))
                },
                row("Disconnect", "Remove this device from the notifier and use local checks", R.drawable.ic_close) {
                    AlertDialog.Builder(ctx)
                        .setTitle("Disconnect the notifier?")
                        .setMessage("CosmiStream removes this device from $server and goes back to checking for releases itself.")
                        .setPositiveButton("Disconnect") { _, _ ->
                            notifyFormServer = server
                            notifyFormStatus = null
                            ReleaseNotifications.disconnect(ctx)
                            refreshNotifyPage()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            ), hasIcons = true))
            body.addView(status)
            if (distributors.isEmpty()) body.addView(note(NO_DISTRIBUTOR_TEXT, errorColor))
            return
        }
        // Always show what UnifiedPush finds, so an installed distributor (Sunup, ntfy, …) is visibly recognised and registerable.
        val upRows = ArrayList<View>()
        upRows += notifyDistributorRow(distributors, configured = false)
        val activeEndpoint = ReleaseNotifications.endpoint(ctx)
        if (distributors.isNotEmpty()) {
            val chosenName = defaultDistributor(distributors)?.let { distributorLabel(it) } ?: "distributor"
            if (activeEndpoint != null && ReleaseNotifications.isDistributorRegistered(ctx)) {
                upRows += row("UnifiedPush endpoint", activeEndpoint, R.drawable.ic_link, trailing = valueText("Copy")) {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("UnifiedPush endpoint", activeEndpoint))
                    Toast.makeText(this, "Copied UnifiedPush endpoint", Toast.LENGTH_SHORT).show()
                }
                upRows += row("Unregister from $chosenName", "Remove CosmiStream from your UnifiedPush distributor", R.drawable.ic_close) {
                    notifyFormStatus = null
                    ReleaseNotifications.unregisterDistributor(this)
                    refreshNotifyPage()
                }
            } else {
                upRows += row("Register with $chosenName", "Register CosmiStream in $chosenName right away via UnifiedPush", R.drawable.ic_sync) {
                    notifyFormStatus = null
                    requestNotifyPermission()
                    ReleaseNotifications.linkAndRegister(this) { ok ->
                        if (!ok) {
                            val fallback = defaultDistributor(distributors)
                            if (fallback != null) ReleaseNotifications.register(this, fallback)
                        }
                        refreshNotifyPage()
                    }
                }
            }
        }
        body.addView(group(upRows, hasIcons = true))
        body.addView(note(NOTIFY_ROLES_TEXT))

        if (notifyFormServer.isEmpty()) notifyFormServer = ReleaseNotifications.server(ctx)
        val form = vbox().apply { setPadding(dp(18), dp(4), dp(18), 0) }
        val serverField = jfField("Notifier address (https://notify.example.com)", notifyFormServer,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_NEXT) { notifyFormServer = it }
        val tokenField = jfField("Access token", notifyFormToken,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE) { notifyFormToken = it }
        form.addView(serverField, lp(MATCH, dp(54)) { bottomMargin = dp(12) })
        form.addView(tokenField, lp(MATCH, dp(54)))
        body.addView(form)
        val buttons = hbox().apply { setPadding(dp(18), dp(16), dp(18), 0) }
        val connectPill = pill(if (notifyFormBusy) "Connecting…" else "Connect", primary = true) {
            notifyConnect(notifyFormServer, notifyFormToken)
        }
        if (notifyFormBusy) connectPill.alpha = 0.5f
        buttons.addView(connectPill)
        body.addView(buttons)
        tokenField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { notifyConnect(notifyFormServer, notifyFormToken); true } else false
        }
        body.addView(status)
        body.addView(note("Enter your notifier's address and access token, then CosmiStream registers with the distributor above. " +
            "The token stays on this device and isn't backed up."))
    }

    /** Connect: check the notifier and fetch its VAPID key, pick a distributor, register. Results land via the push service. */
    private fun notifyConnect(rawServer: String, rawToken: String) {
        if (notifyFormBusy) return
        val server = NotifierConfig.normalizeServer(rawServer)
        val token = rawToken.trim()
        if (server == null) {
            notifyFormStatus = "Enter the notifier's address, e.g. https://notify.example.com" to true
            refreshNotifyPage()
            return
        }
        if (token.isEmpty()) {
            notifyFormStatus = "Enter the notifier's access token" to true
            refreshNotifyPage()
            return
        }
        if (ReleaseNotifications.installedDistributors(this).isEmpty()) {
            notifyFormStatus = NO_DISTRIBUTOR_TEXT to true
            refreshNotifyPage()
            return
        }
        if (NotifierConfig.isInsecurePublicHttp(server)) {
            val host = runCatching { Uri.parse(server).host }.getOrNull().orEmpty()
            AlertDialog.Builder(this)
                .setTitle("Unencrypted notifier address")
                .setMessage(
                    "$server uses plain http:// to a server outside your local network ($host). Your access token " +
                        "and the titles you follow would travel unencrypted and could be read or changed on the way.\n\n" +
                        "Put the notifier behind HTTPS (e.g. a TLS reverse proxy) and use its https:// address."
                )
                .setPositiveButton("Connect anyway") { _, _ -> doNotifyConnect(server, token) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        doNotifyConnect(server, token)
    }

    private fun doNotifyConnect(server: String, token: String) {
        if (notifyFormBusy) return
        val request = ++notifyFormRequest
        notifyFormBusy = true
        notifyFormStatus = "Contacting the notifier…" to false
        notifySection?.let { s -> if (s.findFocus() is EditText) s.findFocus()?.clearFocus() }
        refreshNotifyPage()
        val app = applicationContext
        runNet {
            val r = runCatching { ReleaseNotifications.prepare(app, server, token) }
            mainHandler.post {
                if (isDestroyed || request != notifyFormRequest) return@post
                notifyFormBusy = false
                r.onSuccess {
                    notifyFormToken = ""
                    notifyFormStatus = null
                    pickDistributor(force = false) { pkg ->
                        ReleaseNotifications.register(this, pkg)
                        if (!ReleaseNotifications.isEnabled(this)) ReleaseNotifications.setEnabled(this, true)
                        requestNotifyPermission()
                        refreshNotifyPage()
                    }
                }.onFailure { e ->
                    notifyFormStatus = ReleaseNotifications.errorText(e) to true
                }
                refreshNotifyPage()
            }
        }
    }

    /** Uses the current / only distributor, or asks which one ([force] always asks when there are several). */
    private fun pickDistributor(force: Boolean, onPick: (String) -> Unit) {
        val all = ReleaseNotifications.installedDistributors(this)
        if (all.isEmpty()) return
        val current = ReleaseNotifications.distributor(this)
        if (all.size == 1) { onPick(all.first()); return }
        if (!force && current != null && current in all) { onPick(current); return }
        val labels = all.map { distributorLabel(it) }
        AlertDialog.Builder(this)
            .setTitle("Push distributor")
            .setSingleChoiceItems(labels.toTypedArray(), all.indexOf(current).coerceAtLeast(-1)) { d, which ->
                d.dismiss()
                onPick(all[which])
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** The distributor UnifiedPush would use: the one in use / saved, else the system default when there is one. */
    private fun defaultDistributor(all: List<String>): String? {
        ReleaseNotifications.distributor(this)?.takeIf { it in all }?.let { return it }
        val resolved = runCatching { org.unifiedpush.android.connector.UnifiedPush.resolveDefaultDistributor(this) }.getOrNull()
        return (resolved as? org.unifiedpush.android.connector.data.ResolvedDistributor.Found)?.packageName?.takeIf { it in all } ?: all.firstOrNull()
    }

    /** "Distributor" row: every detected distributor app by name, live registration status, and registering/switching on tap. */
    private fun notifyDistributorRow(distributors: List<String>, configured: Boolean): View {
        if (distributors.isEmpty()) {
            return row("Distributor", NO_DISTRIBUTOR_TEXT, R.drawable.ic_notifications, trailing = valueText("None")) {
                refreshNotifyPage()
                Toast.makeText(this, if (ReleaseNotifications.installedDistributors(this).isEmpty()) "Still no distributor found" else "Distributor found",
                    Toast.LENGTH_SHORT).show()
            }
        }
        val chosen = defaultDistributor(distributors)
        val registered = ReleaseNotifications.isDistributorRegistered(this)
        val lines = distributors.map { pkg ->
            val tag = when {
                pkg == chosen && registered -> " ✓ registered"
                distributors.size > 1 && pkg == chosen -> " ✓ selected"
                else -> " · detected"
            }
            distributorLabel(pkg) + tag
        }
        val hint = if (distributors.size > 1) "\nTap to choose and register a distributor"
        else if (registered) "\nTap to refresh registration with ${chosen?.let { distributorLabel(it) } ?: "distributor"}"
        else "\nTap to register CosmiStream with ${chosen?.let { distributorLabel(it) } ?: "distributor"}"
        return row("Distributor", lines.joinToString("\n") + hint, R.drawable.ic_notifications,
            trailing = valueText(chosen?.let { distributorLabel(it) } ?: "")) {
            notifyFormStatus = null
            if (distributors.size >= 2) {
                pickDistributor(force = true) { pkg ->
                    ReleaseNotifications.register(this, pkg)
                    refreshNotifyPage()
                }
            } else {
                val pkg = chosen ?: distributors.first()
                ReleaseNotifications.linkAndRegister(this) { ok ->
                    if (!ok) ReleaseNotifications.register(this, pkg)
                    refreshNotifyPage()
                }
            }
        }
    }

    // endregion

    private fun iconTile(res: Int, sizeDp: Int = 44): View = FrameLayout(this).apply {
        background = rounded(withAlpha(accentColor(), 40), (sizeDp * 0.32f).toInt())
        addView(icon(res, (sizeDp * 0.55f).toInt(), accentColor()),
            FrameLayout.LayoutParams(dp((sizeDp * 0.55f).toInt()), dp((sizeDp * 0.55f).toInt()), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** Sentence-case section heading above a grouped settings card (matches PC). */
    private fun groupLabel(label: String): View = text(AppI18n.t(label), 16f, textColor(), tfBold).apply {
        setPadding(dp(20), dp(18), dp(20), dp(8))
    }

    /** Uppercase muted navigation group caption for Settings (matches PC). */
    private fun settingsNavGroupLabel(label: String): View = text(AppI18n.t(label).uppercase(), 12f, mutedColor(), tfBold).apply {
        letterSpacing = 0.08f
        setPadding(dp(20), dp(16), dp(20), dp(6))
    }

    /** Grouped rounded settings card with subtle inset dividers between rows (matches PC). */
    private fun group(rows: List<View>, @Suppress("UNUSED_PARAMETER") hasIcons: Boolean): View {
        val card = vbox().apply {
            background = rounded(surfaceColor(), 20)
            setPadding(0, dp(4), 0, dp(4))
        }
        rows.forEachIndexed { idx, item ->
            if (idx > 0) {
                card.addView(
                    View(this).apply { setBackgroundColor(withAlpha(textColor(), 20)) },
                    lp(MATCH, dp(1)) { setMargins(dp(18), 0, dp(18), 0) }
                )
            }
            card.addView(item)
        }
        return card.apply { layoutParams = lp(MATCH, WRAP) { setMargins(dp(16), 0, dp(16), dp(8)) } }
    }

    /** Settings row inside a rounded card: optional leading icon, bold title + muted subtitle, optional trailing control. */
    private fun row(
        title: String,
        subtitle: String? = null,
        iconRes: Int? = null,
        trailing: View? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val r = hbox().apply {
            setPadding(dp(18), dp(13), dp(16), dp(13))
            minimumHeight = dp(if (subtitle != null) 64 else 52)
            if (onClick != null) background = interactiveBg(Color.TRANSPARENT, 16)
        }
        if (iconRes != null) r.addView(icon(iconRes, 22, blend(mutedColor(), textColor(), 0.35f)), lp(dp(22), dp(22)) { marginEnd = dp(16) })
        val col = vbox()
        col.addView(text(AppI18n.t(title), 15.5f, textColor(), tfBold))
        if (subtitle != null) col.addView(text(AppI18n.t(subtitle), 13f, mutedColor(), tfRegular).apply {
            setPadding(0, dp(3), 0, 0)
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
            .setTitle(AppI18n.t(title))
            .setSingleChoiceItems(options.map { AppI18n.t(it) }.toTypedArray(), options.indexOf(current).coerceAtLeast(0)) { d, which ->
                d.dismiss()
                onPick(which)
            }
            .show()
    }

    private data class SettingsNavItem(
        val page: String,
        val iconRes: Int,
        val keywords: String,
        val subtitle: () -> String? = { null }
    )

    private fun settingsGroups(): List<Pair<String, List<SettingsNavItem>>> = listOf(
        "Preferences" to listOf(
            SettingsNavItem(PAGE_INTERFACE, R.drawable.ic_settings, "navigation layout tv mobile startup profile remember") {
                when (prefs.getString("ui_mode", "auto")) {
                    "tv" -> "TV layout"
                    "mobile" -> "Mobile layout"
                    else -> "Auto layout"
                }
            },
            SettingsNavItem(PAGE_PLAYER, R.drawable.ic_play, "playback engine mpv vlc libvlc surround sound hardware accelerated decoding hwdec minimize skip intro recap credits next episode autoplay countdown hdr tone map upscaling glsl shaders nvidia nis artcnn sony reality creation xr clear image anime4k cas fsrcnnx") {
                val eng = when (prefs.getString("player_engine", "mpv")) { "vlc" -> "VLC"; "justplayer" -> "Just Player"; else -> "mpv" }
                val shader = MpvShaders.byId(prefs.getString("player_shader_preset", "off"))
                if (shader.isBypass) "Engine: $eng · skip segments & HDR" else "Engine: $eng · Shader: ${shader.title}"
            },
            SettingsNavItem(PAGE_STREAMING, R.drawable.ic_globe, "streaming server url online cache size torrent profile soft fast ultra custom transcode mediacodec") {
                val prof = prefs.getString("streaming_torrent_profile", "Default") ?: "Default"
                val cache = prefs.getString("streaming_cache_size", "10 GiB") ?: "10 GiB"
                "$prof · $cache"
            },
            SettingsNavItem(PAGE_SUBTITLES, R.drawable.ic_globe, "subtitles languages online opensubtitles") {
                OnlineSubtitles.preferred(prefs).take(2).joinToString(", ") { SubtitlesCore.languageName(it) }.ifBlank { "Online subtitles" }
            },
            SettingsNavItem(PAGE_METADATA, R.drawable.ic_movie, "providers tmdb language artwork overrides") {
                "Language, TMDB key and overrides"
            },
            SettingsNavItem(PAGE_SYNC, R.drawable.ic_star, "ratings mdblist imdb enrichment scores") {
                "MDBList and ratings"
            }
        ),
        "Integrations" to listOf(
            SettingsNavItem(PAGE_SOURCES, R.drawable.ic_link, "sources addons add-ons stremio web live tv") {
                val n = customAddonUrls.size
                if (n > 0) "$n custom add-on(s), web sources and Live TV" else "Add-ons, web sources and Live TV"
            },
            SettingsNavItem(PAGE_JELLYFIN, R.drawable.ic_tv, "media server libraries sign in jellyfin emby silo") {
                jellyfin?.session?.let { s -> "${s.serverName.ifBlank { s.server }} · ${s.userName}" } ?: "Connect your media server"
            },
            SettingsNavItem(PAGE_TRACKERS, R.drawable.ic_sync, "trackers configure trakt scrobble history watchlist up next sync alternatives foss simkl mdblist letterboxd mediatracker ryot yamtrack watcharr webhook self-hosted") {
                val names = ArrayList<String>()
                if (traktSignedIn()) names += "Trakt" + (Trakt.username(this)?.let { " ($it)" } ?: "")
                names += Trackers.connectedNames(this)
                if (names.isNotEmpty()) names.joinToString(", ") else "Trakt, FOSS & cloud trackers, Letterboxd, webhooks"
            },
            SettingsNavItem(PAGE_YOUTUBE, R.drawable.ic_play, "yt-dlp sponsorblock quality episodes subscriptions") {
                "${prefs.getInt(PREF_YT_MAX_HEIGHT, 1080)}p · episodes and SponsorBlock"
            },
            SettingsNavItem(PAGE_WATCH_TOGETHER, R.drawable.ic_group, "syncplay room friends watch together") {
                watchTogetherSummary()
            }
        ),
        "This device" to listOf(
            SettingsNavItem(PAGE_DOWNLOADS, R.drawable.ic_download, "folder torrents seeding wifi local files") {
                downloadsSummary()
            },
            SettingsNavItem(PAGE_NOTIFY, R.drawable.ic_notifications, "alerts release notifier unifiedpush push") {
                notifySummary()
            },
            SettingsNavItem(PAGE_ABOUT, R.drawable.ic_info, "version updates check backup restore export import data clear library") {
                if (latestVersion != null) "v$latestVersion available · Backup & Restore" else "v$CURRENT_VERSION · Updates & Backup"
            }
        ),
        "Account" to listOf(
            SettingsNavItem(PAGE_PROFILE, R.drawable.ic_person, "profiles avatar photo name switch add edit") {
                "${profiles.size} profile(s) on this device"
            }
        ),
        "CosmiStream" to listOf(
            SettingsNavItem(PAGE_THEME, R.drawable.ic_palette, "look feel dark oled light palette custom colors") {
                activeTheme.name
            },
            SettingsNavItem(PAGE_MARKETPLACE, R.drawable.ic_extension, "community addons add-ons install stremio catalog browse") {
                "Browse & install community add-ons"
            },
            SettingsNavItem(PAGE_CLOUDSTREAM, R.drawable.ic_extension, "cloudstream cs3 plugins extensions repository repo providers") {
                val n = app.cosmistream.android.cs.CsRepos.loadInstalled(this).size
                if (n == 0) "Add repositories & install .cs3 plugins" else "$n plugin(s) installed"
            }
        )
    )

    private fun settingsSectionSubtitle(page: String): String = when (page) {
        PAGE_INTERFACE -> "Layout and startup preferences saved on this device"
        PAGE_PLAYER -> "Playback, skip segments, Up Next, HDR pipeline and GLSL upscaling shaders"
        PAGE_STREAMING -> "Local streaming server, torrent cache, peer profile and transcode options"
        PAGE_SUBTITLES -> "Preferred languages and online subtitle add-ons"
        PAGE_METADATA -> "Metadata language, TMDB key and per-title overrides"
        PAGE_SYNC -> "External ratings and catalog enrichment"
        PAGE_SOURCES -> "Stremio add-ons, web sources and Live TV"
        PAGE_JELLYFIN -> "Browse and play media from your own Jellyfin, Emby or Silo server"
        PAGE_TRACKERS -> "Trakt, FOSS self-hosted & cloud watch trackers, Letterboxd and webhooks"
        PAGE_YOUTUBE -> "Verified channel episodes, quality and YouTube page"
        PAGE_WATCH_TOGETHER -> "Synchronized playback over the Syncplay protocol"
        PAGE_DOWNLOADS -> "Offline downloads, Wi-Fi policy and local files"
        PAGE_NOTIFY -> "Release alerts and self-hosted UnifiedPush notifier"
        PAGE_ABOUT -> "App version, updates, backups and local data"
        PAGE_PROFILE -> "Profiles on this device"
        PAGE_THEME -> "Built-in dark, OLED and light themes plus custom palettes"
        PAGE_MARKETPLACE -> "Community add-ons from stremio-addons.net and Stremio's official collection"
        PAGE_CLOUDSTREAM -> "CloudStream repositories and .cs3 plugins, run on this device"
        else -> ""
    }

    private fun isWideSettingsLayout(): Boolean =
        isAndroidTv() || (contentWidthPx() / resources.displayMetrics.density) >= 640f

    private fun openSettings(page: String) {
        settingsPage = page
        renderShell()
    }

    /** PC-style two-pane split Settings for Android TV, tablets and landscape screens. */
    private fun buildWideSettingsSplit(): View {
        val activePage = settingsPage ?: PAGE_INTERFACE
        settingsPage = activePage
        val tv = isAndroidTv()
        val split = hbox().apply {
            gravity = Gravity.TOP
            setPadding(if (tv) dp(12) else dp(16), topInset + dp(10), if (tv) dp(24) else dp(16), 0)
        }

        val leftScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val leftBody = vbox().apply {
            setPadding(0, 0, dp(12), dp(28) + bottomInset)
        }
        populateSettingsNavPane(leftBody, activePage = activePage, twoPane = true)
        leftScroll.addView(leftBody)

        val rightScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        activeShellScroll = rightScroll
        val rightBody = vbox().apply {
            setPadding(dp(8), 0, dp(8), dp(if (tv) 36 else 104) + bottomInset)
        }
        // PC-style page title + subtitle
        val header = vbox().apply { setPadding(dp(20), dp(8), dp(20), dp(10)) }
        header.addView(text(AppI18n.t(activePage), 28f, textColor(), tfBlack))
        val sub = settingsSectionSubtitle(activePage)
        if (sub.isNotEmpty()) {
            header.addView(text(AppI18n.t(sub), 13.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(4), 0, 0) })
        }
        rightBody.addView(header, lp(MATCH, WRAP))
        buildSettingsSectionContent(rightBody, activePage)
        rightScroll.addView(rightBody)

        val navWidth = dp(if (tv) 270 else 285)
        split.addView(leftScroll, lp(navWidth, MATCH))
        split.addView(
            View(this).apply { setBackgroundColor(withAlpha(textColor(), 18)) },
            lp(dp(1), MATCH) { setMargins(dp(4), dp(8), dp(8), dp(16)) }
        )
        split.addView(rightScroll, lp(0, MATCH) { weight = 1f })
        return split
    }

    private fun buildSettings(body: LinearLayout) {
        when (settingsPage) {
            null -> buildSettingsRoot(body)
            else -> {
                val page = settingsPage!!
                pageHeader(body, page, showBack = true) { settingsPage = null; renderShell() }
                val sub = settingsSectionSubtitle(page)
                if (sub.isNotEmpty()) {
                    body.addView(text(AppI18n.t(sub), 13.5f, mutedColor(), tfRegular).apply {
                        setPadding(dp(20), 0, dp(20), dp(6))
                    })
                }
                buildSettingsSectionContent(body, page)
            }
        }
    }

    private fun buildSettingsSectionContent(body: LinearLayout, page: String) {
        when (page) {
            PAGE_INTERFACE -> buildInterfacePage(body)
            PAGE_PROFILE -> buildAccountPage(body)
            PAGE_THEME -> buildAppearancePage(body)
            PAGE_SOURCES -> buildContentPage(body)
            PAGE_METADATA -> buildMetadataPage(body)
            PAGE_PLAYER -> buildPlaybackPage(body)
            PAGE_STREAMING -> buildStreamingPage(body)
            PAGE_SUBTITLES -> buildSubtitleSettings(body)
            PAGE_WATCH_TOGETHER -> buildWatchTogetherSettingsPage(body)
            PAGE_SYNC -> buildSyncRatingsPage(body)
            PAGE_TRACKERS -> buildTrackersPage(body)
            PAGE_YOUTUBE -> buildYouTubeSettingsPage(body)
            PAGE_ABOUT -> buildAboutPage(body)
            PAGE_JELLYFIN -> buildJellyfinPage(body)
            PAGE_NOTIFY -> buildNotifyPage(body)
            PAGE_DOWNLOADS -> buildDownloadsSettingsPage(body)
            PAGE_MARKETPLACE -> buildMarketplacePage(body)
            PAGE_CLOUDSTREAM -> buildCloudStreamPage(body)
            else -> buildInterfacePage(body)
        }
    }

    private fun buildSettingsRoot(body: LinearLayout) {
        pageHeader(body, "Settings", showBack = false)
        populateSettingsNavPane(body, activePage = null, twoPane = false)
    }

    /** Shared PC-style Settings navigation column: profile header, search pill, 5 groups, version footer. */
    private fun populateSettingsNavPane(container: LinearLayout, activePage: String?, twoPane: Boolean) {
        val hMargin = dp(if (twoPane) 6 else 16)

        // Profile summary header (avatar + name + profile count + chevron -> Manage Profiles)
        val profileCard = hbox().apply {
            background = interactiveBg(if (twoPane) Color.TRANSPARENT else surfaceColor(), 20)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        profileCard.addView(avatar(activeProfile, 46, ring = false))
        val info = vbox().apply { setPadding(dp(12), 0, dp(8), 0) }
        info.addView(text(activeProfile, 16f, textColor(), tfBold).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        val pCount = profiles.size
        info.addView(text(
            "Local profile · $pCount ${if (pCount == 1) "profile" else "profiles"}",
            12.5f, mutedColor(), tfRegular
        ).apply { setPadding(0, dp(2), 0, 0) })
        profileCard.addView(info, lp(0, WRAP) { weight = 1f })
        profileCard.addView(icon(R.drawable.ic_chevron_right, 20, mutedColor()))
        clickable(profileCard) { openSettings(PAGE_PROFILE) }
        container.addView(profileCard, lp(MATCH, WRAP) { setMargins(hMargin, dp(2), hMargin, dp(10)) })

        // Search settings pill (filters sections and keywords live without losing focus)
        val navList = vbox()
        val searchPill = hbox().apply {
            background = rounded(surfaceColor(), 999)
            setPadding(dp(14), 0, dp(10), 0)
        }
        searchPill.addView(icon(R.drawable.ic_search, 18, mutedColor()), lp(dp(18), dp(18)) { marginEnd = dp(10) })
        val searchInput = EditText(this).apply {
            hint = AppI18n.t("Search settings")
            setText(settingsSearchQuery)
            setSelection(settingsSearchQuery.length)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 14.5f
            setSingleLine()
            background = null
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
        }
        searchPill.addView(searchInput, lp(0, dp(44)) { weight = 1f })
        val clearSearchBtn = icon(R.drawable.ic_close, 18, mutedColor()).apply {
            visibility = if (settingsSearchQuery.isNotEmpty()) View.VISIBLE else View.GONE
            setPadding(dp(4), dp(4), dp(4), dp(4))
            clickable(this) { searchInput.setText("") }
        }
        searchPill.addView(clearSearchBtn)
        container.addView(searchPill, lp(MATCH, dp(44)) { setMargins(hMargin, 0, hMargin, dp(10)) })

        fun matchingPages(q: String): List<String> {
            val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val out = mutableListOf<String>()
            for ((groupName, items) in settingsGroups()) {
                for (it in items) {
                    val hay = "${it.page} ${AppI18n.t(it.page)} $groupName ${AppI18n.t(groupName)} ${it.keywords}".lowercase()
                    if (words.all { w -> w in hay }) out += it.page
                }
            }
            return out
        }

        fun refillNav() {
            navList.removeAllViews()
            val hits = matchingPages(settingsSearchQuery).toSet()
            for ((groupName, items) in settingsGroups()) {
                val shown = items.filter { it.page in hits }
                if (shown.isEmpty()) continue
                navList.addView(settingsNavGroupLabel(groupName).apply {
                    if (twoPane) setPadding(dp(14), dp(14), dp(12), dp(6))
                })
                if (twoPane) {
                    for (item in shown) {
                        val selected = item.page == activePage
                        val navRow = hbox().apply {
                            background = interactiveBg(if (selected) surfaceColor() else Color.TRANSPARENT, 999)
                            setPadding(dp(14), dp(10), dp(14), dp(10))
                        }
                        navRow.addView(
                            icon(item.iconRes, 19, if (selected) accentColor() else mutedColor()),
                            lp(dp(20), dp(20)) { marginEnd = dp(12) }
                        )
                        navRow.addView(
                            text(AppI18n.t(item.page), 14.5f, if (selected) textColor() else mutedColor(), if (selected) tfBold else tfRegular).apply {
                                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                            },
                            lp(0, WRAP) { weight = 1f }
                        )
                        clickable(navRow) { openSettings(item.page) }
                        navList.addView(navRow, lp(MATCH, WRAP) { setMargins(dp(4), dp(1), dp(4), dp(1)) })
                    }
                } else {
                    val rows = shown.map { item ->
                        row(item.page, item.subtitle(), item.iconRes, trailing = chevron()) {
                            openSettings(item.page)
                        }
                    }
                    navList.addView(group(rows, hasIcons = true))
                }
            }
            if (hits.isEmpty()) {
                navList.addView(text("No settings match \"${settingsSearchQuery.trim()}\"", 13.5f, mutedColor(), tfRegular).apply {
                    setPadding(dp(20), dp(16), dp(20), dp(16))
                })
            }
        }

        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                settingsSearchQuery = s?.toString().orEmpty()
                clearSearchBtn.visibility = if (settingsSearchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                refillNav()
            }
        })
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                matchingPages(settingsSearchQuery).firstOrNull()?.let { openSettings(it) }
                true
            } else false
        }

        refillNav()
        container.addView(navList, lp(MATCH, WRAP))

        container.addView(text(
            "CosmiStream v$CURRENT_VERSION · ${if (isAndroidTv()) "Android TV" else "Android"}",
            12f, mutedColor(), tfRegular
        ).apply {
            gravity = if (twoPane) Gravity.START else Gravity.CENTER
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }, lp(MATCH, WRAP))
    }

    private fun buildInterfacePage(body: LinearLayout) {
        body.addView(groupLabel("Layout"))
        val curMode = prefs.getString("ui_mode", "auto") ?: "auto"
        val modeOptions = listOf("Auto", "TV", "Mobile")
        val modeLabel = when (curMode) {
            "tv" -> "TV"
            "mobile" -> "Mobile"
            else -> "Auto"
        }
        val modeCard = vbox().apply {
            background = rounded(surfaceColor(), 20)
            setPadding(dp(18), dp(14), dp(18), dp(16))
        }
        modeCard.addView(text("Interface layout", 15.5f, textColor(), tfBold))
        modeCard.addView(text(
            if (isAndroidTv()) "10-foot Android TV rail with overscan margins and D-pad focus zoom"
            else "Compact mobile navigation bar (Auto switches to TV rail on Android TV)",
            12.5f, mutedColor(), tfRegular
        ).apply { setPadding(0, dp(3), 0, dp(12)) })
        modeCard.addView(segmented(modeOptions, modeLabel) { picked ->
            val v = when (picked) {
                "TV" -> "tv"
                "Mobile" -> "mobile"
                else -> "auto"
            }
            prefs.edit().putString("ui_mode", v).apply()
            renderShell()
        })
        body.addView(modeCard, lp(MATCH, WRAP) { setMargins(dp(16), 0, dp(16), dp(8)) })

        body.addView(groupLabel("Language"))
        val deviceLocale = AppI18n.deviceLocale(this)
        val savedAppLang = prefs.getString(AppI18n.PREF_APP_LANGUAGE, AppI18n.AUTO) ?: AppI18n.AUTO
        val langLabel = AppI18n.displayLabel(savedAppLang, deviceLocale)
        body.addView(group(listOf(
            row("App language", "Automatically follows your device's language", trailing = valueText(langLabel)) {
                val detected = AppI18n.languageByCode(AppI18n.resolveLanguageCode(deviceLocale))
                val codes = listOf(AppI18n.AUTO) + AppI18n.SUPPORTED.map { it.code }
                val labels = listOf("${AppI18n.t("System default")} (${detected.nativeName})") + AppI18n.SUPPORTED.map { it.nativeName }
                val curIdx = codes.indexOf(savedAppLang.lowercase()).coerceAtLeast(0)
                AlertDialog.Builder(this)
                    .setTitle(AppI18n.t("App language"))
                    .setSingleChoiceItems(labels.toTypedArray(), curIdx) { d, which ->
                        d.dismiss()
                        val pickedCode = codes[which]
                        prefs.edit().putString(AppI18n.PREF_APP_LANGUAGE, pickedCode).apply()
                        AppI18n.applyPref(pickedCode, AppI18n.deviceLocale(this))
                        renderShell()
                    }
                    .show()
            }
        ), hasIcons = false))

        body.addView(groupLabel("Startup"))
        body.addView(group(listOf(
            toggleRow("Remember last profile", "Open straight into the last selected profile", "remember_profile", false)
        ), hasIcons = false))

        body.addView(groupLabel("Privacy"))
        body.addView(group(listOf(
            row("Clear search history", "Remove local search queries from this session", trailing = pill("Clear", primary = false) {
                searchQuery = ""
                Toast.makeText(this, "Search history cleared", Toast.LENGTH_SHORT).show()
            })
        ), hasIcons = false))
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
            row("Switch profile", "Pick another profile on this device", R.drawable.ic_person, trailing = chevron()) {
                renderProfileGate(fromShell = true)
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
        body.addView(groupLabel("Theme presets"))
        val sidePad = dp(16)
        val gap = dp(12)
        val availW = if (isWideSettingsLayout()) (contentWidthPx() - dp(320)).coerceAtLeast(dp(300)) else contentWidthPx()
        val cols = if (availW / resources.displayMetrics.density > 560) 4 else 2
        val cellW = (availW - sidePad * 2 - gap * (cols - 1)) / cols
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
            row("Create custom theme", "Theme Studio: live preview, starter palettes, contrast check & JSON import",
                R.drawable.ic_add, trailing = chevron()) { openThemeStudio(null) }
        ) + if (customThemes.isNotEmpty()) listOf(
            row("Edit custom theme", "Open a custom theme in the Theme Studio", R.drawable.ic_edit, trailing = chevron()) {
                val active = customThemes.firstOrNull { it.id == activeTheme.id }
                if (customThemes.size == 1) openThemeStudio(customThemes.first())
                else choose("Edit custom theme", customThemes.map { it.name }, active?.name ?: "") { idx ->
                    customThemes.getOrNull(idx)?.let { openThemeStudio(it) }
                }
            },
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
        body.addView(group(listOf(
            row("Browse Marketplace", "Install Stremio & Kodi add-ons from official & community catalogs",
                R.drawable.ic_extension, trailing = chevron()) { openSettings(PAGE_MARKETPLACE) },
            row("Upload Kodi ZIP add-on", "Import a local Kodi add-on or Kodi repository .zip file",
                R.drawable.ic_add, trailing = chevron()) { pickAndUploadKodiZip() },
            row("CloudStream plugins", "Add CloudStream repositories and install .cs3 plugins; their streams play on Details",
                R.drawable.ic_extension, trailing = chevron()) { openSettings(PAGE_CLOUDSTREAM) }
        ), hasIcons = true))
        val inputRow = hbox().apply { setPadding(dp(16), dp(6), dp(16), dp(12)) }
        val urlField = EditText(this).apply {
            hint = "Paste https:// or stremio:// add-on link…"
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 15f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(surfaceColor(), 18, blend(surfaceColor(), textColor(), 0.14f), 1)
            setPadding(dp(16), 0, dp(14), 0)
        }
        inputRow.addView(urlField, lp(0, dp(52)) { weight = 1f })
        inputRow.addView(pill("Add", primary = true) {
            val normalized = AddonMarketplace.normalizeManifestUrl(urlField.text.toString())
            if (normalized == null) {
                Toast.makeText(this, "Enter a valid https:// or stremio:// add-on URL", Toast.LENGTH_LONG).show()
            } else {
                installCustomAddon(normalized)
            }
        }, lp(WRAP, dp(52)) { marginStart = dp(10) })
        body.addView(inputRow)
        val addonCol = vbox().apply { setPadding(dp(16), 0, dp(16), 0) }
        for (addon in builtInAddons) addonCol.addView(addonCard(addon))
        for (url in customAddonUrls.sorted()) {
            val host = runCatching { Uri.parse(url).host }.getOrNull() ?: url
            addonCol.addView(addonCard(AddonRow("custom:$url", host, url, "custom", listOf("Custom"), false), customUrl = url))
        }
        val kodiZips = KodiZipAddons.loadInstalled(this)
        if (kodiZips.isNotEmpty()) {
            body.addView(addonCol)
            body.addView(groupLabel("Uploaded Kodi ZIP Add-ons"))
            body.addView(group(kodiZips.map { kz ->
                val tag = if (kz.isRepository) "KODI REPO" else "KODI ZIP"
                val sub = listOfNotNull(
                    tag,
                    kz.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                    kz.provider.takeIf { it.isNotEmpty() },
                    kz.id
                ).joinToString(" · ")
                val openKodi: () -> Unit = {
                    if (kz.isRepository) openKodiRepoBrowser(kz) { renderShell() }
                    else openKodiPluginBrowser(kz) { renderShell() }
                }
                val actions = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
                val browseBtn = text("Browse", 12.5f, onAccentColor(), tfBold).apply {
                    background = interactiveBg(accentColor(), 999)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    clickable(this) { openKodi() }
                }
                val rmBtn = text("Remove", 12.5f, Color.parseColor("#FF6B6B"), tfBold).apply {
                    background = interactiveBg(withAlpha(Color.parseColor("#FF6B6B"), 28), 999)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    clickable(this) {
                        AlertDialog.Builder(this@CosmiStreamActivity)
                            .setTitle("Remove ${kz.name}?")
                            .setMessage("Deletes this $tag archive (${kz.id}) from CosmiStream.")
                            .setPositiveButton("Remove") { _, _ ->
                                KodiZipAddons.remove(this@CosmiStreamActivity, kz.id)
                                if (kz.isRepository) loadMarketplaceAsync(refresh = true)
                                renderShell()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
                actions.addView(browseBtn, lp(WRAP, WRAP) { marginEnd = dp(6) })
                actions.addView(rmBtn, lp(WRAP, WRAP))
                row(kz.name, sub, R.drawable.ic_tv, trailing = actions) { openKodi() }
            }, hasIcons = true))
        } else {
            body.addView(addonCol)
        }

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

    // region CloudStream plugins
    private var csCatalog: List<app.cosmistream.android.cs.CsRepos.Plugin>? = null
    private var csCatalogLoading = false
    private var csCatalogError: String? = null
    private val csBusy = HashSet<String>()

    private fun refreshCloudStreamPage() {
        if (screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_CLOUDSTREAM) renderShell()
    }

    private fun loadCloudStreamCatalog() {
        if (csCatalogLoading) return
        csCatalogLoading = true
        csCatalogError = null
        val ctx = applicationContext
        runNet {
            val res = runCatching { app.cosmistream.android.cs.CsRepos.fetchCatalog(ctx) }
            mainHandler.post {
                if (isDestroyed) return@post
                csCatalogLoading = false
                res.onSuccess { csCatalog = it }.onFailure { csCatalogError = it.message ?: it.toString() }
                refreshCloudStreamPage()
            }
        }
    }

    /** True when [url] is plain http:// to a public (non-LAN) host whose warning wasn't acknowledged yet. */
    private fun needsCleartextCredentialWarning(url: String): Boolean {
        if (!NotifierConfig.isInsecurePublicHttp(url)) return false
        val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty().lowercase(Locale.ROOT)
        return !prefs.getBoolean("$PREF_CLEARTEXT_CRED_ACK:$host", false)
    }

    /** Warns (once per host) that [service] credentials would cross the internet unencrypted; [onOk] continues. */
    private fun warnCleartextCredentials(url: String, service: String, onOk: () -> Unit) {
        val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty().lowercase(Locale.ROOT)
        AlertDialog.Builder(this)
            .setTitle("Unencrypted connection")
            .setMessage(
                "$host is not on your local network, but the address uses plain http://. Your $service username, " +
                    "password and access token would be sent unencrypted and could be read by anyone on the way.\n\n" +
                    "Use the server's https:// address if it has one."
            )
            .setPositiveButton("Continue anyway") { _, _ ->
                prefs.edit().putBoolean("$PREF_CLEARTEXT_CRED_ACK:$host", true).apply()
                onOk()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * One-time notice before the first CloudStream repository / Kodi ZIP add-on: they are third-party code.
     * Runs [onOk] right away once acknowledged.
     */
    private fun withAddonTrustAck(onOk: () -> Unit) {
        if (prefs.getBoolean(PREF_ADDON_TRUST_ACK, false)) {
            onOk()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Add-ons run code")
            .setMessage(
                "CloudStream plugins and Kodi add-ons are programs written by third parties. They run inside " +
                    "CosmiStream and can access your accounts, your network and what you watch. CosmiStream does not review them.\n\n" +
                    "Only add repositories and add-ons from sources you trust."
            )
            .setPositiveButton("I understand") { _, _ ->
                prefs.edit().putBoolean(PREF_ADDON_TRUST_ACK, true).apply()
                onOk()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addCloudStreamRepo(raw: String) {
        withAddonTrustAck { doAddCloudStreamRepo(raw) }
    }

    private fun doAddCloudStreamRepo(raw: String) {
        val ctx = applicationContext
        toast("Adding CloudStream repository…")
        runNet {
            val res = runCatching { app.cosmistream.android.cs.CsRepos.addRepository(ctx, raw) }
            mainHandler.post {
                if (isDestroyed) return@post
                res.onSuccess { r ->
                    toast("Added ${r.name}")
                    csCatalog = null
                    loadCloudStreamCatalog()
                }.onFailure { toast("Couldn't add repository: ${it.message}") }
                refreshCloudStreamPage()
            }
        }
    }

    private fun installCloudStreamPlugin(
        p: app.cosmistream.android.cs.CsRepos.Plugin,
        install: Boolean,
        onStateChanged: ((busy: Boolean, installed: Boolean) -> Unit)? = null
    ) {
        if (install && !prefs.getBoolean(PREF_ADDON_TRUST_ACK, false)) {
            withAddonTrustAck { installCloudStreamPlugin(p, install, onStateChanged) }
            return
        }
        if (!csBusy.add(p.internalName)) return
        val ctx = applicationContext
        if (onStateChanged != null) onStateChanged(true, !install) else refreshCloudStreamPage()
        runNet {
            val res = runCatching {
                if (install) app.cosmistream.android.cs.CsRepos.install(ctx, p)
                else app.cosmistream.android.cs.CsRepos.uninstall(ctx, p.internalName)
            }
            mainHandler.post {
                if (isDestroyed) return@post
                csBusy.remove(p.internalName)
                val nowInstalled = res.isSuccess && install || (res.isFailure && !install)
                res.onSuccess {
                    toast(if (install) "Installed ${p.name}" else "Removed ${p.name}")
                }.onFailure { toast("${p.name}: ${it.message}") }
                if (onStateChanged != null) onStateChanged(false, nowInstalled) else refreshCloudStreamPage()
            }
        }
    }

    private fun buildCloudStreamPage(body: LinearLayout) {
        val repos = app.cosmistream.android.cs.CsRepos.loadRepos(this)
        body.addView(groupLabel("Repositories"))
        val inputRow = hbox().apply { setPadding(dp(16), dp(6), dp(16), dp(12)) }
        val urlField = EditText(this).apply {
            hint = "Paste repo.json, plugins.json or cloudstreamrepo:// link…"
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 15f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(surfaceColor(), 18, blend(surfaceColor(), textColor(), 0.14f), 1)
            setPadding(dp(16), 0, dp(14), 0)
        }
        inputRow.addView(urlField, lp(0, dp(52)) { weight = 1f })
        inputRow.addView(pill("Add", primary = true) {
            val raw = urlField.text.toString().trim()
            if (raw.isEmpty()) toast("Paste a CloudStream repository link first") else addCloudStreamRepo(raw)
        }, lp(WRAP, dp(52)) { marginStart = dp(10) })
        body.addView(inputRow)
        if (repos.isNotEmpty()) {
            body.addView(group(repos.map { r ->
                row(r.name, r.url, R.drawable.ic_globe, trailing = text("Remove", 12.5f, Color.parseColor("#FF6B6B"), tfBold).apply {
                    background = interactiveBg(withAlpha(Color.parseColor("#FF6B6B"), 28), 999)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                }) {
                    AlertDialog.Builder(this)
                        .setTitle("Remove ${r.name}?")
                        .setMessage("Installed plugins stay installed.")
                        .setPositiveButton("Remove") { _, _ ->
                            runCatching { app.cosmistream.android.cs.CsRepos.removeRepo(this, r.url) }
                            csCatalog = null
                            loadCloudStreamCatalog()
                            renderShell()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }, hasIcons = true))
        }

        body.addView(groupLabel("Network"))
        body.addView(group(listOf(
            toggleRow("Split TLS hello for CloudStream sites",
                "Gets past ISP hostname (SNI) blocking that resets connections to some streaming sites",
                PREF_CS_SNI_SPLIT, true) { on -> app.cosmistream.android.cs.CsSniBypass.setEnabled(on) }
        ), hasIcons = false))

        body.addView(groupLabel("Plugins"))
        val catalog = csCatalog
        if (catalog == null && !csCatalogLoading && csCatalogError == null) loadCloudStreamCatalog()
        val installed = app.cosmistream.android.cs.CsRepos.loadInstalled(this)
        val installedNames = installed.map { it.internalName.lowercase(Locale.ROOT) }.toHashSet()
        val shown = catalog ?: installed
        fun note(msg: String) {
            body.addView(text(msg, 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(18), dp(4), dp(16), dp(10)) })
        }
        when {
            csCatalogLoading && shown.isEmpty() -> note("Loading plugins from your repositories…")
            csCatalogError != null && shown.isEmpty() -> note("Couldn't load plugins: $csCatalogError")
            shown.isEmpty() && repos.isEmpty() -> note("Add a CloudStream repository above to see its plugins. Installed plugins " +
                "search for the title you open and list their streams on the Details screen, like Torrentio.")
            shown.isEmpty() -> note("These repositories list no plugins.")
        }
        if (csCatalogLoading && shown.isNotEmpty()) note("Refreshing…")
        val sorted = shown.sortedBy { it.name.lowercase(Locale.ROOT) }
        if (sorted.isNotEmpty()) {
            body.addView(group(sorted.map { p ->
                var rowBusy = p.internalName in csBusy
                var rowInst = p.internalName.lowercase(Locale.ROOT) in installedNames
                val sub = listOfNotNull(
                    p.language.takeIf { it.isNotEmpty() }?.uppercase(),
                    p.tvTypes.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    "v${p.version}",
                    p.repoName.takeIf { it.isNotEmpty() },
                    if (p.status == 0) "offline" else null
                ).joinToString(" · ")
                val badge = text("", 12.5f, accentColor(), tfBold).apply {
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                }
                fun applyBadge() {
                    val c = if (rowInst) Color.parseColor("#FF6B6B") else accentColor()
                    badge.text = when {
                        rowBusy -> "…"
                        rowInst -> "Remove"
                        else -> "Install"
                    }
                    badge.setTextColor(c)
                    badge.background = interactiveBg(withAlpha(c, 28), 999)
                }
                applyBadge()
                row(p.name, sub, R.drawable.ic_extension, trailing = badge) {
                    if (!rowBusy) {
                        installCloudStreamPlugin(p, !rowInst) { busyNow, instNow ->
                            rowBusy = busyNow
                            rowInst = instNow
                            if (badge.isAttachedToWindow) applyBadge() else refreshCloudStreamPage()
                        }
                    }
                }
            }, hasIcons = true))
        }
    }
    // endregion

    private fun buildYouTubeSettingsPage(body: LinearLayout) {
        body.addView(groupLabel("Official free sources"))
        val ytHeights = listOf(2160, 1440, 1080, 720, 480)
        val curHeight = prefs.getInt(PREF_YT_MAX_HEIGHT, 1080)
        body.addView(group(listOf(
            toggleRow("YouTube episodes on Details", "Full episodes / films the rights holder uploads to a verified channel", PREF_YT_EPISODES, true),
            row("YouTube quality", "Highest resolution to play", R.drawable.ic_movie, trailing = valueText("${curHeight}p")) {
                choose("YouTube quality", ytHeights.map { "${it}p" }, "${curHeight}p") { i ->
                    prefs.edit().putInt(PREF_YT_MAX_HEIGHT, ytHeights[i]).apply()
                    rerender()
                }
            },
            row("YouTube page & SponsorBlock", "Subscriptions, SponsorBlock, Return YouTube Dislike and yt-dlp downloads", R.drawable.ic_play, trailing = chevron()) {
                startActivity(Intent(this, YouTubeActivity::class.java).putExtra(YouTubeActivity.EXTRA_PAGE, YouTubeActivity.PAGE_SETTINGS))
            }
        ), hasIcons = true))
    }

    private fun pickAndUploadKodiZip() {
        withAddonTrustAck { doPickAndUploadKodiZip() }
    }

    private fun doPickAndUploadKodiZip() {
        openDocument(
            arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"),
            title = AppI18n.t("Upload Kodi ZIP add-on")
        ) { uri ->
            runNet {
                val res = runCatching {
                    KodiZipAddons.importZip(this) { contentResolver.openInputStream(uri) }
                }
                mainHandler.post {
                    if (isDestroyed || isFinishing) return@post
                    res.onSuccess { kz ->
                        if (kz.isRepository) {
                            toast("Uploaded Kodi repo \"${kz.name}\" · opening…")
                            loadMarketplaceAsync(refresh = true)
                            openKodiRepoBrowser(kz) { renderShell() }
                        } else {
                            toast("Uploaded Kodi add-on \"${kz.name}\"" + if (kz.version.isNotEmpty()) " v${kz.version}" else "")
                            openKodiPluginBrowser(kz) { renderShell() }
                        }
                    }.onFailure { err ->
                        toast("Couldn't import Kodi ZIP: ${err.message}")
                    }
                }
            }
        }
    }

    private fun loadingState(message: String): View = hbox().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(18))
        addView(ProgressBar(this@CosmiStreamActivity).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(accentColor())
        }, lp(dp(22), dp(22)) { marginEnd = dp(12) })
        addView(text(message, 14f, mutedColor(), tfMedium))
    }

    /** In-app Kodi Repository Browser: lists add-ons in a Kodi repo ZIP and installs/browses them inside CosmiStream. */
    private fun openKodiRepoBrowser(repo: KodiZipAddon, onExit: () -> Unit) {
        var allAddons: List<KodiRuntime.RepoAddon>? = null
        var loadError: String? = null
        var isLoading = false
        var filterQuery = ""
        var showAllLibs = false
        var installingId: String? = null
        var statusMsg: String? = null
        val tag = "kodi-repo-${repo.id}"
        val tv = isAndroidTv()

        lateinit var renderList: () -> Unit
        lateinit var fetchRepo: () -> Unit
        var statusView: TextView? = null
        var modeBtn: TextView? = null
        var listHost: LinearLayout? = null

        fun render() {
            resetTransientState()
            screenTag = tag
            rerender = { render() }
            backAction = { onExit() }
            applySystemBarAppearance(lightContent = !isLight(bgColor()))

            val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
            val scroll = ScrollView(this)
            val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(28)) }

            pageHeader(body, repo.name, showBack = true) { onExit() }
            body.addView(text(
                listOfNotNull(
                    repo.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                    repo.provider.takeIf { it.isNotEmpty() },
                    "Kodi Repository"
                ).joinToString(" · "),
                13f, mutedColor(), tfRegular
            ).apply { setPadding(dp(20), 0, dp(20), dp(10)) })

            val controls = hbox().apply { setPadding(dp(16), 0, dp(16), dp(8)); gravity = Gravity.CENTER_VERTICAL }
            val filterInput = EditText(this).apply {
                hint = "Filter add-ons…"
                setText(filterQuery)
                setSelection(text.length)
                setTextColor(textColor())
                setHintTextColor(mutedColor())
                textSize = 14.5f
                setSingleLine()
                background = rounded(surfaceColor(), 999, outlineColor(), 1)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        val q = s?.toString().orEmpty()
                        if (q != filterQuery) {
                            filterQuery = q
                            renderList()
                        }
                    }
                })
            }
            controls.addView(filterInput, lp(0, dp(44)) { weight = 1f; marginEnd = dp(8) })
            val mb = pill(if (showAllLibs) "All" else "Plugins", primary = false) {
                showAllLibs = !showAllLibs
                modeBtn?.text = if (showAllLibs) "All" else "Plugins"
                renderList()
            }
            modeBtn = mb
            controls.addView(mb, lp(WRAP, dp(44)) { marginEnd = dp(6) })
            controls.addView(pill("Refresh", primary = false) {
                allAddons = null; loadError = null; isLoading = false; renderList(); fetchRepo()
            }, lp(WRAP, dp(44)))
            body.addView(controls)

            val sv = text("", 13.5f, accentColor(), tfBold).apply {
                setPadding(dp(20), dp(4), dp(20), dp(8))
                visibility = View.GONE
            }
            statusView = sv
            body.addView(sv)

            val host = vbox()
            listHost = host
            body.addView(host)

            scroll.addView(body)
            root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
            rootContainer.removeAllViews()
            rootContainer.addView(root)

            renderList()
            if (allAddons == null && loadError == null && !isLoading) fetchRepo()
        }

        fetchRepo = {
            if (!isLoading) {
                isLoading = true
                runNet {
                    try {
                        val list = KodiRuntime.fetchRepoAddons(repo)
                        mainHandler.post {
                            if (isDestroyed || isFinishing) return@post
                            isLoading = false
                            allAddons = list
                            if (screenTag == tag) renderList()
                        }
                    } catch (ex: Exception) {
                        mainHandler.post {
                            if (isDestroyed || isFinishing) return@post
                            isLoading = false
                            loadError = ex.message ?: "Failed to load repository"
                            if (screenTag == tag) renderList()
                        }
                    }
                }
            }
        }

        renderList = {
            val sv = statusView
            if (sv != null) {
                val msg = statusMsg
                sv.text = msg.orEmpty()
                sv.visibility = if (msg.isNullOrBlank()) View.GONE else View.VISIBLE
            }
            val host = listHost
            if (host != null) {
                host.removeAllViews()
                val loaded = allAddons
                when {
                    loadError != null -> {
                        host.addView(text("Couldn't load repository: $loadError", 14f, Color.parseColor("#FF6B6B"), tfMedium).apply {
                            setPadding(dp(20), dp(16), dp(20), dp(12))
                        })
                    }
                    loaded == null -> {
                        host.addView(loadingState("Loading ${repo.name}…"))
                    }
                    else -> {
                        val installedMap = KodiZipAddons.loadInstalled(this).associateBy { it.id.lowercase(Locale.ROOT) }
                        val q = filterQuery.trim().lowercase(Locale.ROOT)
                        val shown = loaded.filter { ra ->
                            (showAllLibs || ra.isUserFacing) &&
                                (q.isEmpty() || q in ra.name.lowercase(Locale.ROOT) || q in ra.id.lowercase(Locale.ROOT) || q in ra.description.lowercase(Locale.ROOT))
                        }
                        host.addView(text("${shown.size} add-on(s)", 12.5f, mutedColor(), tfMedium).apply {
                            setPadding(dp(20), dp(4), dp(20), dp(6))
                        })
                        if (shown.isEmpty()) {
                            host.addView(text("No add-ons matched your filter.", 14f, mutedColor(), tfRegular).apply {
                                setPadding(dp(20), dp(16), dp(20), dp(16))
                            })
                        } else {
                            val listCol = vbox().apply { setPadding(dp(16), 0, dp(16), 0) }
                            for (ra in shown.take(120)) {
                                val installed = installedMap[ra.id.lowercase(Locale.ROOT)]
                                val busy = installingId.equals(ra.id, ignoreCase = true)
                                val card = hbox().apply {
                                    background = interactiveBg(surfaceColor(), 18)
                                    setPadding(dp(14), dp(12), dp(14), dp(12))
                                    gravity = Gravity.CENTER_VERTICAL
                                }
                                val thumb = ImageView(this).apply {
                                    scaleType = ImageView.ScaleType.CENTER_CROP
                                    background = rounded(raisedColor(), 12)
                                    clipToOutline = true
                                    setImageResource(R.drawable.ic_tv)
                                    imageTintList = ColorStateList.valueOf(mutedColor())
                                }
                                if (ra.iconUrl.startsWith("http")) {
                                    images.load(ra.iconUrl, dp(52), dp(52)) { bmp ->
                                        if (bmp != null) {
                                            thumb.imageTintList = null
                                            thumb.setImageBitmap(bmp)
                                        }
                                    }
                                }
                                card.addView(thumb, lp(dp(52), dp(52)) { marginEnd = dp(12) })

                                val col = vbox()
                                col.addView(text(ra.name, 15f, textColor(), tfBold).apply {
                                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                                })
                                val meta = listOfNotNull(
                                    ra.version.takeIf { it.isNotEmpty() }?.let { "v$it" },
                                    if (ra.isVideo) "VIDEO" else ra.provides.firstOrNull()?.uppercase(Locale.ROOT),
                                    ra.provider.takeIf { it.isNotEmpty() }
                                ).joinToString(" · ")
                                if (meta.isNotEmpty()) {
                                    col.addView(text(meta, 12f, mutedColor(), tfMedium).apply { setPadding(0, dp(2), 0, 0) })
                                }
                                if (ra.description.isNotEmpty()) {
                                    col.addView(text(ra.description, 12.5f, mutedColor(), tfRegular).apply {
                                        maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0)
                                    })
                                }
                                card.addView(col, lp(0, WRAP) { weight = 1f; marginEnd = dp(10) })

                                val actionLabel = when {
                                    busy -> "Installing…"
                                    installed != null -> "Browse"
                                    else -> "Install"
                                }
                                val btn = text(actionLabel, 13f, if (busy) mutedColor() else onAccentColor(), tfBold).apply {
                                    background = interactiveBg(if (busy) raisedColor() else accentColor(), 999)
                                    setPadding(dp(14), dp(8), dp(14), dp(8))
                                }
                                val onTap: () -> Unit = tap@{
                                    if (installingId != null) return@tap
                                    if (installed != null) {
                                        openKodiPluginBrowser(installed) { render() }
                                        return@tap
                                    }
                                    withAddonTrustAck {
                                    installingId = ra.id
                                    statusMsg = "Installing ${ra.name}…"
                                    renderList()
                                    val catalogSnapshot = loaded.toList()
                                    runNet {
                                        try {
                                            val kz = KodiRuntime.installFromRepo(applicationContext, ra, catalogSnapshot) { st ->
                                                mainHandler.post {
                                                    if (isDestroyed || isFinishing) return@post
                                                    statusMsg = st
                                                    if (screenTag == tag) renderList()
                                                }
                                            }
                                            mainHandler.post {
                                                if (isDestroyed || isFinishing) return@post
                                                installingId = null
                                                statusMsg = null
                                                toast("Installed ${kz.name}")
                                                if (screenTag == tag) openKodiPluginBrowser(kz) { render() }
                                            }
                                        } catch (ex: Exception) {
                                            mainHandler.post {
                                                if (isDestroyed || isFinishing) return@post
                                                installingId = null
                                                statusMsg = null
                                                toast("Install failed: ${ex.message ?: "error"}")
                                                if (screenTag == tag) renderList()
                                            }
                                        }
                                    }
                                    }
                                }
                                clickable(card) { onTap() }
                                if (tv) {
                                    btn.isFocusable = false
                                    btn.isClickable = false
                                } else {
                                    clickable(btn) { onTap() }
                                }
                                card.addView(btn, lp(WRAP, WRAP))
                                listCol.addView(card, lp(MATCH, WRAP) { bottomMargin = dp(8) })
                            }
                            host.addView(listCol)
                        }
                    }
                }
            }
        }

        render()
    }

    /** In-app Kodi Video/Audio Plugin Browser (runs Python 3 via bundled libpython.so + Kodi API shim). */
    private fun openKodiPluginBrowser(addon: KodiZipAddon, onExit: () -> Unit) {
        data class Frame(val label: String, val url: String, val searchQuery: String? = null, val selectIndex: Int? = null)
        val stack = ArrayDeque<Frame>()
        stack.addLast(Frame(addon.name, "plugin://${addon.id}/"))
        var currentItems: List<KodiRuntime.PluginItem>? = null
        var statusMessage: String? = "Preparing ${addon.name}…"
        var errorMessage: String? = null
        var filterQuery = ""
        var runToken = 0
        var extracted = false
        val tag = "kodi-plugin-${addon.id}"

        lateinit var loadCurrent: () -> Unit
        lateinit var renderList: () -> Unit
        var crumbsView: TextView? = null
        var filterField: EditText? = null
        var listHost: LinearLayout? = null

        fun goBack() {
            if (stack.size > 1) {
                stack.removeLast()
                filterQuery = ""
                filterField?.setText("")
                loadCurrent()
            } else {
                onExit()
            }
        }

        fun render() {
            resetTransientState()
            screenTag = tag
            rerender = { render() }
            backAction = { goBack() }
            applySystemBarAppearance(lightContent = !isLight(bgColor()))

            val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
            val scroll = ScrollView(this)
            val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(28)) }

            val titleLine = addon.name + if (addon.version.isNotEmpty()) "  v${addon.version}" else ""
            pageHeader(body, titleLine, showBack = true) { goBack() }
            val cv = text(stack.joinToString("  ›  ") { it.label }, 12.5f, mutedColor(), tfMedium).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.START
                setPadding(dp(20), 0, dp(20), dp(10))
            }
            crumbsView = cv
            body.addView(cv)

            val controls = hbox().apply { setPadding(dp(16), 0, dp(16), dp(10)); gravity = Gravity.CENTER_VERTICAL }
            val filterInput = EditText(this).apply {
                hint = "Filter items…"
                setText(filterQuery)
                setSelection(text.length)
                setTextColor(textColor())
                setHintTextColor(mutedColor())
                textSize = 14.5f
                setSingleLine()
                background = rounded(surfaceColor(), 999, outlineColor(), 1)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        val q = s?.toString().orEmpty()
                        if (q != filterQuery) {
                            filterQuery = q
                            renderList()
                        }
                    }
                })
            }
            filterField = filterInput
            controls.addView(filterInput, lp(0, dp(44)) { weight = 1f; marginEnd = dp(8) })
            controls.addView(pill("Refresh", primary = false) { loadCurrent() }, lp(WRAP, dp(44)))
            body.addView(controls)

            val host = vbox()
            listHost = host
            body.addView(host)

            scroll.addView(body)
            root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
            rootContainer.removeAllViews()
            rootContainer.addView(root)
            renderList()
        }

        renderList = {
            crumbsView?.text = stack.joinToString("  ›  ") { it.label }
            val host = listHost
            if (host != null) {
                host.removeAllViews()
                val items = currentItems
                when {
                    errorMessage != null -> {
                        host.addView(text(errorMessage!!, 14f, Color.parseColor("#FF6B6B"), tfMedium).apply {
                            setPadding(dp(20), dp(16), dp(20), dp(10))
                        })
                        host.addView(pill("Retry", primary = true) { loadCurrent() }.apply {
                            layoutParams = lp(WRAP, WRAP) { setMargins(dp(20), dp(4), dp(20), dp(16)) }
                        })
                    }
                    items == null -> {
                        host.addView(loadingState(statusMessage ?: "Loading ${addon.name}…"))
                    }
                    items.isEmpty() -> {
                        host.addView(text("This folder returned no items.", 14.5f, mutedColor(), tfRegular).apply {
                            setPadding(dp(20), dp(18), dp(20), dp(16))
                        })
                    }
                    else -> {
                        val q = filterQuery.trim().lowercase(Locale.ROOT)
                        val shown = if (q.isEmpty()) items else items.filter {
                            q in it.label.lowercase(Locale.ROOT) || q in it.plot.lowercase(Locale.ROOT)
                        }
                        val listCol = vbox().apply { setPadding(dp(16), 0, dp(16), 0) }
                        val thumbPx = dp(56)
                        for (pi in shown) {
                            val card = hbox().apply {
                                background = interactiveBg(surfaceColor(), 18)
                                setPadding(dp(12), dp(11), dp(14), dp(11))
                                gravity = Gravity.CENTER_VERTICAL
                            }
                            val thumb = ImageView(this).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                background = rounded(raisedColor(), 12)
                                clipToOutline = true
                                setImageResource(if (pi.folder && !pi.playable) R.drawable.ic_library else R.drawable.ic_play)
                                imageTintList = ColorStateList.valueOf(mutedColor())
                            }
                            if (pi.thumb.startsWith("http")) {
                                images.load(pi.thumb, thumbPx, thumbPx) { bmp ->
                                    if (bmp != null) {
                                        thumb.imageTintList = null
                                        thumb.setImageBitmap(bmp)
                                    }
                                }
                            } else if (pi.thumb.isNotEmpty()) {
                                val thumbPath = pi.thumb
                                runCatching {
                                    imageExecutor.execute {
                                        val f = File(thumbPath)
                                        if (!f.isFile) return@execute
                                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                        BitmapFactory.decodeFile(thumbPath, bounds)
                                        var sample = 1
                                        while (bounds.outWidth / (sample * 2) >= thumbPx && bounds.outHeight / (sample * 2) >= thumbPx) sample *= 2
                                        val bmp = runCatching {
                                            BitmapFactory.decodeFile(thumbPath, BitmapFactory.Options().apply { inSampleSize = sample })
                                        }.getOrNull() ?: return@execute
                                        mainHandler.post {
                                            if (isDestroyed || !thumb.isAttachedToWindow) return@post
                                            thumb.imageTintList = null
                                            thumb.setImageBitmap(bmp)
                                        }
                                    }
                                }
                            }
                            card.addView(thumb, lp(thumbPx, thumbPx) { marginEnd = dp(12) })

                            val col = vbox()
                            col.addView(text(pi.label, 15f, textColor(), tfBold).apply {
                                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                            })
                            val sub = listOfNotNull(
                                pi.year.takeIf { it.isNotEmpty() },
                                pi.label2.takeIf { it.isNotEmpty() },
                                pi.plot.takeIf { it.isNotEmpty() }
                            ).joinToString(" · ")
                            if (sub.isNotEmpty()) {
                                col.addView(text(sub, 12.5f, mutedColor(), tfRegular).apply {
                                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0)
                                })
                            }
                            card.addView(col, lp(0, WRAP) { weight = 1f; marginEnd = dp(10) })

                            val isPlayAction = pi.isDirectStream || (!pi.folder && pi.playable)
                            val badge = text(if (isPlayAction) "Play" else "Open", 12.5f, if (isPlayAction) onAccentColor() else textColor(), tfBold).apply {
                                background = rounded(if (isPlayAction) accentColor() else raisedColor(), 999)
                                setPadding(dp(12), dp(6), dp(12), dp(6))
                            }
                            card.addView(badge, lp(WRAP, WRAP))
                            clickable(card) {
                                if (pi.isDirectStream && !pi.folder) {
                                    val target = KodiRuntime.toStreamTarget(pi, pi.label)
                                    openPlayer(target.label, addon.name, target.url, null, extras = target.extras) { render() }
                                } else {
                                    stack.addLast(Frame(pi.label, KodiRuntime.normalizePluginUrl(pi.url, addon.id)))
                                    filterQuery = ""
                                    filterField?.setText("")
                                    loadCurrent()
                                }
                            }
                            listCol.addView(card, lp(MATCH, WRAP) { bottomMargin = dp(8) })
                        }
                        host.addView(listCol)
                    }
                }
            }
        }

        loadCurrent = {
            val tok = ++runToken
            val frame = stack.last()
            currentItems = null
            errorMessage = null
            statusMessage = if (!extracted) "Preparing ${addon.name} & dependencies…" else "Loading ${frame.label}…"
            if (screenTag == tag && listHost != null) renderList() else render()
            runNet {
                try {
                    if (!extracted) {
                        KodiRuntime.ensureExtracted(applicationContext, addon) { st ->
                            mainHandler.post {
                                if (isDestroyed || isFinishing) return@post
                                if (tok == runToken && screenTag == tag) {
                                    statusMessage = st
                                    renderList()
                                }
                            }
                        }
                        extracted = true
                    }
                    val res = KodiRuntime.runPlugin(
                        applicationContext, addon.id, frame.url, frame.searchQuery, frame.selectIndex
                    )
                    mainHandler.post {
                        if (isDestroyed || isFinishing || tok != runToken || screenTag != tag) return@post
                        for (n in res.notices.take(2)) toast(n)
                        when {
                            res.resolved != null && res.resolved.url.isNotBlank() -> {
                                if (stack.size > 1) stack.removeLast()
                                val target = KodiRuntime.toStreamTarget(res.resolved, res.resolved.label.ifBlank { frame.label })
                                openPlayer(target.label, addon.name, target.url, null, extras = target.extras) {
                                    if (currentItems == null) loadCurrent() else render()
                                }
                            }
                            res.inputHeading.isNotEmpty() -> {
                                val input = EditText(this@CosmiStreamActivity).apply {
                                    setText(res.inputDefault)
                                    setSelection(text.length)
                                    setPadding(dp(18), dp(14), dp(18), dp(14))
                                    setSingleLine()
                                }
                                AlertDialog.Builder(this@CosmiStreamActivity)
                                    .setTitle(res.inputHeading)
                                    .setView(input)
                                    .setPositiveButton("Search") { _, _ ->
                                        val q = input.text.toString().trim()
                                        if (q.isEmpty()) goBack()
                                        else {
                                            val cur = stack.removeLast()
                                            stack.addLast(cur.copy(label = "${cur.label}: $q", searchQuery = q))
                                            loadCurrent()
                                        }
                                    }
                                    .setNegativeButton("Cancel") { _, _ -> goBack() }
                                    .setOnCancelListener { goBack() }
                                    .show()
                            }
                            res.selectOptions.isNotEmpty() -> {
                                AlertDialog.Builder(this@CosmiStreamActivity)
                                    .setTitle(res.selectHeading.ifBlank { "Choose option" })
                                    .setItems(res.selectOptions.toTypedArray()) { _, which ->
                                        val cur = stack.removeLast()
                                        stack.addLast(cur.copy(selectIndex = which))
                                        loadCurrent()
                                    }
                                    .setNegativeButton("Cancel") { _, _ -> goBack() }
                                    .setOnCancelListener { goBack() }
                                    .show()
                            }
                            res.redirectUrl.isNotBlank() && res.redirectUrl != frame.url -> {
                                val red = KodiRuntime.normalizePluginUrl(res.redirectUrl, addon.id)
                                if (red.startsWith("http://") || red.startsWith("https://")) {
                                    if (stack.size > 1) stack.removeLast()
                                    val target = KodiRuntime.toStreamTarget(KodiRuntime.PluginItem(label = frame.label, url = red, playable = true), frame.label)
                                    openPlayer(target.label, addon.name, target.url, null, extras = target.extras) { render() }
                                } else {
                                    val cur = stack.removeLast()
                                    stack.addLast(cur.copy(url = red))
                                    loadCurrent()
                                }
                            }
                            res.error.isNotBlank() && res.items.isEmpty() -> {
                                errorMessage = res.error
                                renderList()
                            }
                            else -> {
                                currentItems = res.items
                                renderList()
                            }
                        }
                    }
                } catch (ex: Exception) {
                    mainHandler.post {
                        if (isDestroyed || isFinishing || tok != runToken || screenTag != tag) return@post
                        errorMessage = ex.message ?: "Couldn't run ${addon.name}"
                        renderList()
                    }
                }
            }
        }

        render()
        loadCurrent()
    }

    /** Resolves a discovered Kodi stream (with optional quality/server picker dialog) and launches the player. */
    private fun resolveAndPlayKodiItem(
        addonId: String,
        addonName: String,
        pluginItem: KodiRuntime.PluginItem,
        title: String,
        subtitle: String,
        playItem: ShowItem?,
        /** Called on the main thread when no playable stream came out of the add-on (stream fallback). */
        onFailed: () -> Unit = {},
        onExit: () -> Unit
    ) {
        val startTag = screenTag
        toast("Resolving stream from $addonName…")
        runCatching {
            kodiResolveExecutor.execute {
                try {
                    val target = KodiRuntime.resolveToPlayable(applicationContext, addonId, addonName, pluginItem) { heading, options ->
                        val latch = java.util.concurrent.CountDownLatch(1)
                        var chosen: Int? = null
                        mainHandler.post {
                            if (isFinishing || isDestroyed || screenTag != startTag) {
                                latch.countDown()
                                return@post
                            }
                            try {
                                val dlg = AlertDialog.Builder(this@CosmiStreamActivity)
                                    .setTitle(heading)
                                    .setItems(options.toTypedArray()) { _, which ->
                                        chosen = which
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .create()
                                dlg.setOnDismissListener { latch.countDown() }
                                dlg.show()
                            } catch (_: Throwable) {
                                latch.countDown()
                            }
                        }
                        runCatching { latch.await(120, TimeUnit.SECONDS) }
                        chosen
                    }
                    mainHandler.post {
                        if (isFinishing || isDestroyed || screenTag != startTag) return@post
                        if (target != null) {
                            openPlayer(title, subtitle, target.url, playItem, extras = target.extras, onExit = onExit)
                        } else {
                            onFailed()
                        }
                    }
                } catch (ex: Exception) {
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        toast("Couldn't resolve stream: ${ex.message ?: "error"}")
                        onFailed()
                    }
                }
            }
        }
    }

    private fun installCustomAddon(manifestUrl: String, displayName: String? = null) {
        val added = customAddonUrls.add(manifestUrl)
        prefs.edit().putStringSet("custom_addon_urls", customAddonUrls.toSet()).apply()
        rememberAddonName(manifestUrl, displayName)
        streamCache.clear()
        loadAddonHomeCatalogs()
        val label = displayName?.takeIf { it.isNotBlank() } ?: runCatching { Uri.parse(manifestUrl).host }.getOrNull() ?: "Add-on"
        Toast.makeText(
            this,
            if (added) "Installed $label" else "$label is already installed",
            Toast.LENGTH_SHORT
        ).show()
        if (screenTag == TAG_SHELL && activeTab == Tab.SETTINGS) renderShell()
    }

    /** Community Add-on Marketplace (matches PC Settings -> Marketplace). */
    private fun buildMarketplacePage(body: LinearLayout) {
        if (marketEntries == null && !marketLoading && marketError == null) {
            loadMarketplaceAsync(refresh = false)
        }
        val hMargin = dp(16)

        // Controls row: search input + Refresh button
        val topBar = hbox().apply { setPadding(hMargin, dp(4), hMargin, dp(8)) }
        val searchBox = hbox().apply {
            background = rounded(surfaceColor(), 999)
            setPadding(dp(14), 0, dp(10), 0)
        }
        searchBox.addView(icon(R.drawable.ic_search, 18, mutedColor()), lp(dp(18), dp(18)) { marginEnd = dp(8) })
        val resultsHost = vbox()
        val searchInput = EditText(this).apply {
            hint = AppI18n.t("Search add-ons…")
            setText(marketQuery)
            setSelection(marketQuery.length)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 14.5f
            setSingleLine()
            background = null
            inputType = InputType.TYPE_CLASS_TEXT
        }
        searchBox.addView(searchInput, lp(0, dp(44)) { weight = 1f })
        topBar.addView(searchBox, lp(0, dp(44)) { weight = 1f })
        topBar.addView(pill("Upload ZIP", primary = true) { pickAndUploadKodiZip() },
            lp(WRAP, dp(44)) { marginStart = dp(8) })
        topBar.addView(pill("Refresh", primary = false) { loadMarketplaceAsync(refresh = true) },
            lp(WRAP, dp(44)) { marginStart = dp(8) })
        body.addView(topBar)

        // Type / resource filter chips
        val filterScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val filterRow = hbox().apply { setPadding(hMargin, 0, hMargin, dp(10)) }
        val filterTypes = listOf("All", "Kodi", "Stream", "Catalog", "Subtitles", "Movie", "Series", "TV", "Anime")
        for (ft in filterTypes) {
            val active = ft == marketTypeFilter
            val chip = text(ft, 13f, if (active) onAccentColor() else textColor(), tfBold).apply {
                background = interactiveBg(if (active) accentColor() else surfaceColor(), 999)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                clickable(this) {
                    marketTypeFilter = ft
                    marketLimit = 40
                    renderShell()
                }
            }
            filterRow.addView(chip, lp(WRAP, WRAP) { marginEnd = dp(8) })
        }
        filterScroll.addView(filterRow)
        body.addView(filterScroll, lp(MATCH, WRAP))

        fun refillResults() {
            resultsHost.removeAllViews()
            val entries = marketEntries
            when {
                marketLoading && entries == null -> {
                    resultsHost.addView(text("Loading add-on catalog…", 14.5f, mutedColor(), tfRegular).apply {
                        setPadding(dp(20), dp(24), dp(20), dp(24))
                    })
                    return
                }
                marketError != null && entries == null -> {
                    resultsHost.addView(text("Couldn't load Marketplace: $marketError", 14f, mutedColor(), tfRegular).apply {
                        setPadding(dp(20), dp(18), dp(20), dp(10))
                    })
                    resultsHost.addView(pill("Try again", primary = true) { loadMarketplaceAsync(refresh = true) },
                        lp(WRAP, WRAP) { setMargins(dp(20), 0, dp(20), dp(16)) })
                    return
                }
                entries == null -> return
            }

            val q = marketQuery.trim().lowercase()
            val tf = marketTypeFilter.lowercase()
            val filtered = entries.filter { e ->
                val matchesType = tf == "all" ||
                    (tf == "kodi" && e.kodi) ||
                    e.types.any { it.equals(tf, ignoreCase = true) } ||
                    e.resources.any { it.equals(tf, ignoreCase = true) }
                val matchesQuery = q.isEmpty() ||
                    e.name.lowercase().contains(q) ||
                    e.description.lowercase().contains(q) ||
                    e.id.lowercase().contains(q)
                matchesType && matchesQuery
            }

            resultsHost.addView(text(
                "${filtered.size} add-on(s)" + if (marketLoading) " · Refreshing…" else "",
                12.5f, mutedColor(), tfMedium
            ).apply { setPadding(dp(20), 0, dp(20), dp(8)) })

            val shown = filtered.take(marketLimit)
            val col = vbox().apply { setPadding(hMargin, 0, hMargin, 0) }
            for (e in shown) {
                col.addView(marketplaceCard(e))
            }
            resultsHost.addView(col)

            if (filtered.size > shown.size) {
                resultsHost.addView(pill("Load more (${filtered.size - shown.size} remaining)", primary = false) {
                    marketLimit += 40
                    refillResults()
                }, lp(WRAP, WRAP) { gravity = Gravity.CENTER_HORIZONTAL; setMargins(0, dp(4), 0, dp(16)) })
            }
        }

        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                marketQuery = s?.toString().orEmpty()
                marketLimit = 40
                refillResults()
            }
        })

        refillResults()
        body.addView(resultsHost, lp(MATCH, WRAP))
    }

    private fun marketplaceCard(entry: AddonMarketplace.Entry): View {
        val normUrl = AddonMarketplace.normalizeManifestUrl(entry.transportUrl) ?: entry.transportUrl
        val installed = normUrl in customAddonUrls || entry.transportUrl in customAddonUrls
        val card = vbox().apply {
            background = rounded(surfaceColor(), 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val top = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        val logoBox = FrameLayout(this).apply {
            background = rounded(withAlpha(accentColor(), 36), 12)
        }
        val fallbackIcon = icon(R.drawable.ic_extension, 24, accentColor())
        logoBox.addView(fallbackIcon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        entry.logo?.let { logoUrl ->
            val img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            logoBox.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
            images.load(logoUrl, dp(44), dp(44)) { bmp ->
                if (bmp != null) {
                    img.setImageBitmap(bmp)
                    fallbackIcon.visibility = View.GONE
                }
            }
        }
        top.addView(logoBox, lp(dp(44), dp(44)))

        val titleCol = vbox().apply { setPadding(dp(12), 0, dp(6), 0) }
        val headRow = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        headRow.addView(text(entry.name, 15.5f, textColor(), tfBold).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, lp(0, WRAP) { weight = 1f })
        if (entry.version.isNotEmpty()) {
            headRow.addView(text("v${entry.version}", 12f, mutedColor(), tfMedium).apply {
                setPadding(dp(8), 0, 0, 0)
            })
        }
        titleCol.addView(headRow)

        val badges = hbox().apply { setPadding(0, dp(4), 0, 0) }
        val tagList = buildList {
            if (entry.kodi) add("KODI")
            if (entry.official) add("OFFICIAL")
            entry.resources.filterNot { it.equals("kodi", true) }.take(2).forEach { add(it.uppercase()) }
            entry.types.filterNot { it.equals("kodi", true) }.take(2).forEach { add(it.uppercase()) }
        }.distinct().take(4)
        tagList.forEachIndexed { idx, tag ->
            badges.addView(text(tag, 10.5f, if (tag == "OFFICIAL" || tag == "KODI") accentColor() else mutedColor(), tfBold).apply {
                background = rounded(withAlpha(textColor(), 14), 6)
                setPadding(dp(6), dp(2), dp(6), dp(2))
            }, lp(WRAP, WRAP) { if (idx > 0) marginStart = dp(5) })
        }
        titleCol.addView(badges)
        top.addView(titleCol, lp(0, WRAP) { weight = 1f })
        card.addView(top)

        if (entry.description.isNotEmpty()) {
            card.addView(text(entry.description, 13f, mutedColor(), tfRegular).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(8), 0, 0)
                setLineSpacing(0f, 1.15f)
            })
        }

        val actions = hbox().apply { setPadding(0, dp(10), 0, 0) }
        if (entry.kodi) {
            val installedKodi = KodiZipAddons.loadInstalled(this).firstOrNull { it.id.equals(entry.id, ignoreCase = true) }
            if (installedKodi != null) {
                val browseBtn = text("Browse", 13.5f, onAccentColor(), tfBold).apply {
                    background = interactiveBg(accentColor(), 999)
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    clickable(this) {
                        if (installedKodi.isRepository) openKodiRepoBrowser(installedKodi) { renderShell() }
                        else openKodiPluginBrowser(installedKodi) { renderShell() }
                    }
                }
                actions.addView(browseBtn, lp(WRAP, WRAP) { marginEnd = dp(8) })
            } else if (entry.transportUrl.endsWith(".zip", ignoreCase = true)) {
                val installBtn = text("+ Install", 13.5f, onAccentColor(), tfBold).apply {
                    background = interactiveBg(accentColor(), 999)
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    clickable(this) {
                        withAddonTrustAck {
                        text = "Installing…"
                        isEnabled = false
                        runNet {
                            try {
                                val kz = KodiRuntime.installFromZipUrl(applicationContext, entry.transportUrl, entry.id) { st ->
                                    mainHandler.post { text = st }
                                }
                                mainHandler.post {
                                    toast("Installed ${kz.name}")
                                    if (kz.isRepository) openKodiRepoBrowser(kz) { renderShell() }
                                    else openKodiPluginBrowser(kz) { renderShell() }
                                }
                            } catch (ex: Exception) {
                                mainHandler.post {
                                    toast("Install failed: ${ex.message ?: "error"}")
                                    renderShell()
                                }
                            }
                        }
                        }
                    }
                }
                actions.addView(installBtn, lp(WRAP, WRAP) { marginEnd = dp(8) })
            }
            val openBtn = text("Kodi.tv", 13.5f, textColor(), tfBold).apply {
                background = interactiveBg(Color.TRANSPARENT, 999, outlineColor())
                setPadding(dp(14), dp(8), dp(14), dp(8))
                clickable(this) { openUrl(entry.configureUrl()) }
            }
            actions.addView(openBtn)
            card.addView(actions)
            return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(10) } }
        }
        if (!entry.configurationRequired || installed) {
            val btnLabel = if (installed) "Uninstall" else "+ Install"
            val btn = text(btnLabel, 13.5f, if (installed) textColor() else onAccentColor(), tfBold).apply {
                background = interactiveBg(if (installed) blend(surfaceColor(), textColor(), 0.14f) else accentColor(), 999)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                clickable(this) {
                    if (installed) {
                        customAddonUrls.remove(normUrl)
                        customAddonUrls.remove(entry.transportUrl)
                        prefs.edit().putStringSet("custom_addon_urls", customAddonUrls.toSet()).apply()
                        streamCache.clear()
                        loadAddonHomeCatalogs()
                        Toast.makeText(this@CosmiStreamActivity, "Removed ${entry.name}", Toast.LENGTH_SHORT).show()
                        renderShell()
                    } else {
                        installCustomAddon(normUrl, entry.name)
                    }
                }
            }
            actions.addView(btn, lp(WRAP, WRAP) { marginEnd = dp(8) })
        }
        if (entry.configurable) {
            val cfgLabel = if (entry.configurationRequired && !installed) "Configure & Install" else "Configure"
            val cfgBtn = text(cfgLabel, 13.5f, if (entry.configurationRequired && !installed) onAccentColor() else textColor(), tfBold).apply {
                background = interactiveBg(
                    if (entry.configurationRequired && !installed) accentColor() else Color.TRANSPARENT,
                    999,
                    if (entry.configurationRequired && !installed) null else outlineColor()
                )
                setPadding(dp(14), dp(8), dp(14), dp(8))
                clickable(this) { openUrl(entry.configureUrl()) }
            }
            actions.addView(cfgBtn)
        }
        card.addView(actions)
        return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(10) } }
    }

    private fun loadMarketplaceAsync(refresh: Boolean) {
        if (marketLoading) return
        marketLoading = true
        marketError = null
        if (screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_MARKETPLACE) {
            renderShell()
        }
        netExecutor.execute {
            val res = runCatching { AddonMarketplace.load(this, refresh) }
            mainHandler.post {
                if (isDestroyed) return@post
                marketLoading = false
                res.onSuccess { list ->
                    marketEntries = list
                    marketError = null
                }.onFailure { err ->
                    marketError = err.message ?: "Network error"
                }
                if (screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_MARKETPLACE) {
                    renderShell()
                }
            }
        }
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
        // Movie / series provider pickers were removed: the choice was never used to fetch metadata (Cinemeta / TMDB
        // enrichment run regardless), it only relabelled the Details button.
        body.addView(groupLabel("Presentation"))
        val langs = AppI18n.METADATA_LANGUAGE_TAGS
        val defaultMetaLang = AppI18n.defaultMetadataLanguage(AppI18n.deviceLocale(this))
        val curLang = prefs.getString("meta_language", defaultMetaLang) ?: defaultMetaLang
        body.addView(group(listOf(
            row("Language", "Titles, synopses and artwork", trailing = valueText(curLang)) {
                choose("Metadata language", langs, curLang) { prefs.edit().putString("meta_language", langs[it]).apply(); renderShell() }
            },
            row("TMDB API Key (Optional)", "Enrich cast, portraits, trailers & localized bios with TMDB",
                trailing = valueText(if (prefs.getString("meta_tmdb_api_key", "").isNullOrBlank()) "Not set" else "Configured")) {
                val input = EditText(this).apply {
                    hint = "TMDB API Key or Read Access Token"
                    setText(prefs.getString("meta_tmdb_api_key", ""))
                    isSingleLine = true
                }
                AlertDialog.Builder(this)
                    .setTitle("TMDB API Key")
                    .setView(input)
                    .setPositiveButton("Save") { _, _ ->
                        prefs.edit().putString("meta_tmdb_api_key", input.text.toString().trim()).apply()
                        renderShell()
                    }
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

    private fun buildPlaybackPage(body: LinearLayout) {
        val engineVals = listOf("mpv", "vlc", "justplayer")
        val engineLabels = listOf("Built-in (mpv)", "Built-in (VLC)", "Just Player (external)")
        val curEngine = prefs.getString("player_engine", "mpv") ?: "mpv"
        val curEngineLabel = engineLabels[engineVals.indexOf(curEngine).coerceAtLeast(0)]

        body.addView(groupLabel("Playback"))
        body.addView(group(listOf(
            row(
                "Player engine",
                "libmpv (with automatic VLC fallback), libVLC, or Just Player: good for Dolby Vision on compatible devices (Profile 7 plays as 8.1 without the enhancement layer; depends on the device)",
                trailing = valueText(curEngineLabel)
            ) {
                choose("Player engine", engineLabels, curEngineLabel) {
                    prefs.edit().putString("player_engine", engineVals[it]).apply()
                    renderShell()
                }
            },
            run {
                // Default: the in-app ExoPlayer engine (the one Just Player is built on), no question.
                val dvVals = listOf("exo", "ask", "builtin", "justplayer")
                val dvLabels = listOf("In-app Dolby Vision engine (ExoPlayer)", "Ask each time", "Built-in player", "Just Player (external)")
                val curDv = dvLabels[dvVals.indexOf(prefs.getString("dv_player", "exo") ?: "exo").coerceAtLeast(0)]
                row(
                    "Dolby Vision & HDR10+ player",
                    "For streams named DV / Dolby Vision / HDR10+: ask, play them here with the Dolby Vision engine (ExoPlayer, this device's Dolby Vision / HDR decoders), keep the engine above, or open them in Just Player",
                    trailing = valueText(curDv)
                ) {
                    choose("Dolby Vision & HDR10+ player", dvLabels, curDv) {
                        prefs.edit().putString("dv_player", dvVals[it]).apply()
                        renderShell()
                    }
                }
            },
            toggleRow(
                "Surround sound",
                "Pass through multi-channel audio (5.1 / 7.1) instead of downmixing to stereo",
                "player_surround_sound",
                true
            ),
            toggleRow(
                "Hardware-accelerated decoding",
                "Use GPU video decoding (MediaCodec) via libmpv or libVLC",
                "player_hwdec",
                true
            ),
            toggleRow(
                "Pause playback when minimized",
                "Automatically pause video when CosmiStream goes to the background",
                "player_pause_minimize",
                true
            ),
            toggleRow(
                "Picture-in-Picture on Home",
                "Keep playing in a floating window when you leave the app during playback",
                "player_auto_pip",
                true
            )
        ), hasIcons = false))

        val modes = listOf("PROMPT", "AUTO_SKIP", "OFF")
        val modeLabels = listOf("Show button", "Skip automatically", "Off")
        fun skipLabel(key: String): String {
            val cur = prefs.getString(key, "PROMPT") ?: "PROMPT"
            return modeLabels[modes.indexOf(cur).coerceAtLeast(0)]
        }
        body.addView(groupLabel("Skip Segments"))
        body.addView(group(listOf(
            row("Skip Intro", "Behavior when entering an episode intro", trailing = valueText(skipLabel("skip_intro"))) {
                choose("Skip Intro", modeLabels, skipLabel("skip_intro")) {
                    prefs.edit().putString("skip_intro", modes[it]).apply(); renderShell()
                }
            },
            row("Skip Recap", "Behavior when entering a previously-on recap", trailing = valueText(skipLabel("skip_recap"))) {
                choose("Skip Recap", modeLabels, skipLabel("skip_recap")) {
                    prefs.edit().putString("skip_recap", modes[it]).apply(); renderShell()
                }
            },
            row("Skip Credits", "Behavior when end credits begin", trailing = valueText(skipLabel("skip_credits"))) {
                choose("Skip Credits", modeLabels, skipLabel("skip_credits")) {
                    prefs.edit().putString("skip_credits", modes[it]).apply(); renderShell()
                }
            }
        ), hasIcons = false))

        val countdownVals = listOf(5, 10, 15, 20)
        val countdownLabels = countdownVals.map { "$it s" }
        val curCountdown = prefs.getInt("next_countdown", 10)
        val curCountdownLabel = "${curCountdown} s"
        body.addView(groupLabel("Next Episode"))
        body.addView(group(listOf(
            toggleRow("Auto-play Next Episode", "Show the Up Next countdown when credits start", "next_autoplay", true),
            row("Up Next Countdown", "Seconds before automatically playing the next episode", trailing = valueText(curCountdownLabel)) {
                choose("Up Next Countdown", countdownLabels, curCountdownLabel) {
                    prefs.edit().putInt("next_countdown", countdownVals[it]).apply(); renderShell()
                }
            }
        ), hasIcons = false))

        val hdrPolicies = listOf("AUTO", "PASSTHROUGH", "TONE_MAP", "FORCE_SDR")
        val curHdr = prefs.getString("hdr_policy", "AUTO") ?: "AUTO"
        val emerald = Color.parseColor("#34D399")
        val activeBadge = text("Active", 12f, emerald, tfBold).apply {
            background = rounded(withAlpha(emerald, 36), 999)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        body.addView(groupLabel("Video & HDR Pipeline"))
        body.addView(group(listOf(
            row("HDR Negotiation Policy", "Native HDR10/DV/HLG output, HDR10 fallback, or SDR tone mapping", trailing = valueText(curHdr)) {
                choose("HDR Negotiation Policy", hdrPolicies, curHdr) {
                    prefs.edit().putString("hdr_policy", hdrPolicies[it]).apply(); renderShell()
                }
            },
            row("Android Backend", "libmpv with OpenGL ES, MediaCodec hwdec & GLSL shaders", trailing = activeBadge)
        ), hasIcons = false))

        // Upscaling & GLSL Shaders (matches PC Desktop presets)
        body.addView(groupLabel("UPSCALING & GLSL SHADERS"))
        val activeShaderId = prefs.getString("player_shader_preset", "off") ?: "off"
        val twoCol = isWideSettingsLayout()
        for (grp in MpvShaders.GROUPS) {
            body.addView(text(grp, 11.5f, mutedColor(), tfBold).apply {
                letterSpacing = 0.08f
                setPadding(dp(20), dp(12), dp(20), dp(6))
            })
            val presets = MpvShaders.PRESETS.filter { it.group == grp }
            if (twoCol) {
                var i = 0
                while (i < presets.size) {
                    val rowBox = hbox().apply { gravity = Gravity.TOP }
                    rowBox.addView(buildShaderPresetCard(presets[i], presets[i].id == activeShaderId), lp(0, WRAP) {
                        weight = 1f; marginEnd = dp(6)
                    })
                    if (i + 1 < presets.size) {
                        rowBox.addView(buildShaderPresetCard(presets[i + 1], presets[i + 1].id == activeShaderId), lp(0, WRAP) {
                            weight = 1f; marginStart = dp(6)
                        })
                    } else {
                        rowBox.addView(View(this), lp(0, 1) { weight = 1f; marginStart = dp(6) })
                    }
                    body.addView(rowBox, lp(MATCH, WRAP) { setMargins(dp(16), 0, dp(16), dp(10)) })
                    i += 2
                }
            } else {
                for (preset in presets) {
                    body.addView(
                        buildShaderPresetCard(preset, preset.id == activeShaderId),
                        lp(MATCH, WRAP) { setMargins(dp(16), 0, dp(16), dp(10)) }
                    )
                }
            }
        }
    }

    private fun buildShaderPresetCard(preset: MpvShaders.Preset, active: Boolean): View {
        val downloaded = MpvShaders.isDownloaded(this, preset)
        val emerald = Color.parseColor("#34D399")
        val fill = if (active) withAlpha(accentColor(), 30) else surfaceColor()
        val stroke = if (active) accentColor() else withAlpha(textColor(), 24)
        val card = vbox().apply {
            background = interactiveBg(fill, 16, stroke)
            setPadding(dp(15), dp(13), dp(15), dp(13))
        }
        val top = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(text(preset.title, 14.5f, textColor(), tfBold), lp(0, WRAP) { weight = 1f; marginEnd = dp(8) })

        val badgeLabel = when {
            preset.isBypass -> "Bypass"
            active -> "Active"
            downloaded -> "Ready"
            else -> "Download"
        }
        val badgeFg = when {
            preset.isBypass -> emerald
            active -> accentColor()
            downloaded -> emerald
            else -> mutedColor()
        }
        val badgeBg = when {
            preset.isBypass -> withAlpha(emerald, 36)
            active -> withAlpha(accentColor(), 46)
            downloaded -> withAlpha(emerald, 32)
            else -> raisedColor()
        }
        val badge = text(badgeLabel, 11.5f, badgeFg, tfBold).apply {
            background = rounded(badgeBg, 999)
            setPadding(dp(9), dp(3), dp(9), dp(3))
        }
        top.addView(badge, lp(WRAP, WRAP))
        card.addView(top, lp(MATCH, WRAP))
        card.addView(text(preset.description, 12.5f, mutedColor(), tfRegular).apply {
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.15f)
        })

        clickable(card) {
            if (preset.isBypass || MpvShaders.isDownloaded(this, preset)) {
                prefs.edit().putString("player_shader_preset", preset.id).apply()
                Toast.makeText(this, "Shader preset: ${preset.title}", Toast.LENGTH_SHORT).show()
                renderShell()
                return@clickable
            }
            badge.text = "Downloading…"
            badge.setTextColor(accentColor())
            badge.background = rounded(withAlpha(accentColor(), 40), 999)
            runNet {
                try {
                    MpvShaders.downloadPreset(this, preset)
                    mainHandler.post {
                        prefs.edit().putString("player_shader_preset", preset.id).apply()
                        Toast.makeText(this, "Downloaded & activated ${preset.title}", Toast.LENGTH_SHORT).show()
                        if (screenTag == TAG_SHELL && settingsPage == PAGE_PLAYER) renderShell()
                    }
                } catch (ex: Exception) {
                    mainHandler.post {
                        Toast.makeText(this, "Shader download failed: ${ex.message ?: "error"}", Toast.LENGTH_LONG).show()
                        if (screenTag == TAG_SHELL && settingsPage == PAGE_PLAYER) renderShell()
                    }
                }
            }
        }
        return card
    }

    private fun buildStreamingPage(body: LinearLayout) {
        body.addView(groupLabel("Streaming server"))
        val rawUrls = prefs.getString("streaming_server_urls", "http://127.0.0.1:11470/") ?: "http://127.0.0.1:11470/"
        val urls = rawUrls.split("|").map { it.trim() }.filter { it.isNotEmpty() }.distinct().toMutableList()
        if (urls.isEmpty()) urls.add("http://127.0.0.1:11470/")
        var activeUrl = prefs.getString("streaming_active_server", urls.first()) ?: urls.first()
        if (activeUrl !in urls) activeUrl = urls.first()

        val emerald = Color.parseColor("#34D399")
        val danger = Color.parseColor("#F87171")
        val srvCard = vbox().apply {
            background = rounded(surfaceColor(), 20)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val hdr = hbox().apply { setPadding(dp(6), 0, dp(6), dp(8)) }
        hdr.addView(text("URL", 12.5f, mutedColor(), tfBold), lp(0, WRAP) { weight = 1f })
        hdr.addView(text("Status", 12.5f, mutedColor(), tfBold))
        srvCard.addView(hdr, lp(MATCH, WRAP))

        val probes = mutableListOf<() -> Unit>()
        for (u in urls) {
            val sel = u == activeUrl
            val rowBox = hbox().apply {
                background = interactiveBg(raisedColor(), 999, if (sel) accentColor() else null)
                setPadding(dp(14), dp(11), dp(14), dp(11))
                gravity = Gravity.CENTER_VERTICAL
            }
            val urlTxt = text((if (sel) "◉  " else "○  ") + u, 13.5f, if (sel) textColor() else mutedColor(), if (sel) tfBold else tfRegular).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val stTxt = text("●  Checking…", 12.5f, mutedColor(), tfBold)
            rowBox.addView(urlTxt, lp(0, WRAP) { weight = 1f; marginEnd = dp(8) })
            rowBox.addView(stTxt, lp(WRAP, WRAP))

            val probe: () -> Unit = {
                stTxt.text = "●  Checking…"
                stTxt.setTextColor(mutedColor())
                runNet {
                    val ok = probeStreamingServer(u)
                    val builtInReady = u.startsWith("http://127.0.0.1:")
                    mainHandler.post {
                        if (ok) {
                            stTxt.text = "●  Online"
                            stTxt.setTextColor(emerald)
                        } else if (builtInReady) {
                            stTxt.text = "●  Online (Built-in)"
                            stTxt.setTextColor(emerald)
                        } else {
                            stTxt.text = "●  Offline"
                            stTxt.setTextColor(danger)
                        }
                    }
                }
            }
            probes.add(probe)
            probe()

            clickable(rowBox) {
                prefs.edit().putString("streaming_active_server", u).apply()
                renderShell()
            }
            srvCard.addView(rowBox, lp(MATCH, WRAP) { bottomMargin = dp(8) })
        }

        val btnBar = hbox().apply { setPadding(0, dp(4), 0, 0) }
        btnBar.addView(pill("+ Add URL", primary = true) {
            val input = EditText(this).apply {
                setText("http://")
                setSelection(text.length)
                hint = "http://127.0.0.1:11470/"
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
                setPadding(dp(18), dp(14), dp(18), dp(14))
            }
            AlertDialog.Builder(this)
                .setTitle("Add streaming server URL")
                .setView(input)
                .setPositiveButton("Add") { _, _ ->
                    var clean = input.text.toString().trim()
                    if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
                        Toast.makeText(this, "Server URL must start with http:// or https://", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    if (!clean.endsWith("/")) clean += "/"
                    if (clean !in urls) urls.add(clean)
                    prefs.edit()
                        .putString("streaming_server_urls", urls.joinToString("|"))
                        .putString("streaming_active_server", clean)
                        .apply()
                    renderShell()
                }
                .setNegativeButton("Cancel", null)
                .show()
        })
        btnBar.addView(View(this), lp(0, 1) { weight = 1f })
        btnBar.addView(pill("Reload", primary = false) {
            probes.forEach { it() }
            Toast.makeText(this, "Re-checked streaming server status", Toast.LENGTH_SHORT).show()
        })
        srvCard.addView(btnBar, lp(MATCH, WRAP))
        body.addView(srvCard, lp(MATCH, WRAP) { setMargins(dp(16), 0, dp(16), dp(10)) })

        body.addView(groupLabel("Server options"))
        val cacheOpts = listOf("No caching", "2 GiB", "5 GiB", "10 GiB", "20 GiB", "Unlimited")
        val curCache = prefs.getString("streaming_cache_size", "10 GiB") ?: "10 GiB"

        val profileOpts = listOf("Default", "Soft", "Fast", "Ultra Fast", "Custom")
        val curProfile = prefs.getString("streaming_torrent_profile", "Default") ?: "Default"

        val connOpts = listOf("100", "150", "250", "400", "600")
        val curConns = prefs.getString("streaming_custom_connections", "250") ?: "250"

        val transcodeOpts = listOf("Disabled", "Software (CPU)", "Hardware (MediaCodec)")
        val curTranscode = prefs.getString("streaming_transcode_profile", "Disabled") ?: "Disabled"

        val optionRows = mutableListOf<View>(
            row("Cache size", "Maximum disk budget for torrent streaming cache and mpv read-ahead buffer", trailing = valueText(curCache)) {
                choose("Cache size", cacheOpts, curCache) {
                    prefs.edit().putString("streaming_cache_size", cacheOpts[it]).apply()
                    applyTorrentProfileFromPrefs()
                    renderShell()
                }
            },
            row("Torrent profile", "libtorrent peer connection limits, swarm connect boost and timeouts", trailing = valueText(curProfile)) {
                choose("Torrent profile", profileOpts, curProfile) {
                    prefs.edit().putString("streaming_torrent_profile", profileOpts[it]).apply()
                    applyTorrentProfileFromPrefs()
                    renderShell()
                }
            }
        )
        if (curProfile.equals("Custom", ignoreCase = true)) {
            optionRows.add(
                row("Custom max connections", "Maximum simultaneous peer connections for Custom torrent profile", trailing = valueText(curConns)) {
                    choose("Custom max connections", connOpts, curConns) {
                        prefs.edit().putString("streaming_custom_connections", connOpts[it]).apply()
                        applyTorrentProfileFromPrefs()
                        renderShell()
                    }
                }
            )
        }
        optionRows.add(
            toggleRow(
                "Open router ports",
                "Let torrents ask your router to forward a port (UPnP / NAT-PMP). Can find more peers, but exposes this device to incoming connections",
                PREF_TORRENT_OPEN_PORTS, false
            ) { applyTorrentProfileFromPrefs() }
        )
        optionRows.add(
            toggleRow(
                "Public torrent-index search",
                "Also search Bitsearch and BT4G for torrents of the title (shown as their own sources). Off by default.",
                PREF_TORRENT_SEARCH, false
            )
        )
        optionRows.add(
            toggleRow(
                "Prepare torrents on hover / focus",
                "Fetch a torrent's info (a few KB from its peers) when you focus it, so playback starts at once. Peers see your IP then.",
                PREF_TORRENT_PREFETCH, true
            )
        )
        optionRows.add(
            row("Transcode profile", "Decode / hardware pipeline override for incompatible or high-bitrate streams", trailing = valueText(curTranscode)) {
                choose("Transcode profile", transcodeOpts, curTranscode) {
                    prefs.edit().putString("streaming_transcode_profile", transcodeOpts[it]).apply(); renderShell()
                }
            }
        )
        body.addView(group(optionRows, hasIcons = false))
    }

    private fun applyTorrentProfileFromPrefs() {
        val profile = prefs.getString("streaming_torrent_profile", "Default") ?: "Default"
        val customConns = prefs.getString("streaming_custom_connections", "250")?.toIntOrNull() ?: 250
        TorrentStreamer.configure(profile, customConns, prefs.getBoolean(PREF_TORRENT_OPEN_PORTS, false))
    }

    private fun probeStreamingServer(urlStr: String): Boolean {
        return try {
            val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 2_000
                readTimeout = 2_000
                requestMethod = "GET"
                instanceFollowRedirects = true
            }
            try {
                conn.responseCode in 200..499
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun buildSyncRatingsPage(body: LinearLayout) {
        body.addView(groupLabel("Sync"))
        val connectedTrackers = buildList {
            if (traktSignedIn()) add("Trakt" + (Trakt.username(this@CosmiStreamActivity)?.let { " ($it)" } ?: ""))
            addAll(Trackers.connectedNames(this@CosmiStreamActivity))
        }
        body.addView(group(listOf(
            row(
                "Trackers",
                connectedTrackers.takeIf { it.isNotEmpty() }?.joinToString(", ")
                    ?: "Trakt, MediaTracker, Ryot, Yamtrack, Watcharr (FOSS), Letterboxd, Simkl, MDBList & Webhooks",
                R.drawable.ic_sync,
                trailing = chevron()
            ) { openSettings(PAGE_TRACKERS) }
        ), hasIcons = true))
        body.addView(groupLabel("Ratings"))
        body.addView(group(listOf(
            toggleRow("MDBList ratings", "Use your MDBList key for Rotten Tomatoes scores (falls back to public lookup)", "meta_mdblist", true)
        ), hasIcons = false))
    }

    private fun buildAboutPage(body: LinearLayout) {
        body.addView(groupLabel("Version & Updates"))
        body.addView(group(listOf(
            row("Installed", "CosmiStream for Android", trailing = valueText("v$CURRENT_VERSION")),
            row("Latest", if (latestVersion != null) "A newer release is available" else "Checked against CodeFloe releases",
                trailing = valueText(latestVersion?.let { "v$it" } ?: "Up to date")),
            toggleRow("Check on startup", "Look for new releases when the app launches", "update_auto", true)
        ), hasIcons = false))
        body.addView(text(if (latestVersion != null) "Install v$latestVersion" else "Check for Updates", 16f, onAccentColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 999)
            clickable(this) {
                val ver = latestVersion
                val url = latestApkUrl
                if (ver != null && url != null) startAndroidUpdate(ver, url)
                else if (ver != null) openUrl(latestReleaseUrl)
                else checkForUpdates(interactive = true)
            }
        }, lp(MATCH, dp(52)) { setMargins(dp(16), dp(8), dp(16), dp(4)) })
        body.addView(text("Downloads the matching APK for this device over HTTPS and launches Android's installer automatically.", 13f, mutedColor(), tfRegular).apply {
            setPadding(dp(20), dp(6), dp(20), dp(6))
            setLineSpacing(0f, 1.15f)
        })

        body.addView(groupLabel("Project"))
        body.addView(group(listOf(
            row("Source Code", "Libre software (GPLv3+), developed on CodeFloe", R.drawable.ic_globe,
                trailing = valueText("Open on CodeFloe")) {
                openUrl("https://codefloe.com/BarisBayraktar/CosmiStream")
            },
            row("Feedback", "Bugs, ideas and questions", R.drawable.ic_open_in_new,
                trailing = valueText("Report an Issue")) {
                Thread {
                    val url = bugReportUrl()
                    runOnUiThread { openUrl(url) }
                }.start()
            },
            row("Copy device info", "App version, Android version, device and player, to paste into a report", R.drawable.ic_info) {
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("CosmiStream device info", bugReportInfo()))
                Toast.makeText(this, AppI18n.t("Device info copied"), Toast.LENGTH_SHORT).show()
            }
        ), hasIcons = true))

        body.addView(groupLabel("Backup & Restore"))
        val backups = BackupManager.listAutoBackups(this)
        val lastAt = prefs.getLong("backup_last_at", 0L)
        val lastLabel = if (lastAt > 0L) {
            java.text.SimpleDateFormat("MMM d, yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(lastAt))
        } else {
            "Never"
        }
        val curFreq = prefs.getString("backup_freq", "daily") ?: "daily"
        val freqLabel = when (curFreq) {
            "weekly" -> "Weekly"
            "startup" -> "On startup"
            else -> "Daily"
        }
        body.addView(group(listOf(
            toggleRow("Auto-backup", "Keep last ${BackupManager.MAX_AUTO_BACKUPS} snapshots automatically · Last: $lastLabel", "backup_auto", true),
            row("Auto-backup schedule", "How often automatic local backups run", trailing = valueText(freqLabel)) {
                val opts = listOf("Daily", "Weekly", "On startup")
                choose("Auto-backup schedule", opts, freqLabel) { idx ->
                    val v = when (idx) {
                        1 -> "weekly"
                        2 -> "startup"
                        else -> "daily"
                    }
                    prefs.edit().putString("backup_freq", v).apply()
                    renderShell()
                }
            },
            row("Backup now", "Export profiles, library, themes, add-ons and settings to JSON", R.drawable.ic_download) {
                exportAndroidBackup()
            },
            row("Restore from file", "Import a backup from Android, Android TV or Desktop", R.drawable.ic_sync) {
                openDocument(arrayOf("application/json", "*/*")) { uri -> restoreBackupFromUri(uri) }
            },
            row(
                "Restore auto-backup",
                if (backups.isEmpty()) "No local backup snapshots yet" else "${backups.size} snapshot(s) available on this device",
                R.drawable.ic_library
            ) {
                if (backups.isEmpty()) {
                    Toast.makeText(this, "No backup snapshots yet — tap Backup now to create one.", Toast.LENGTH_SHORT).show()
                } else {
                    choose("Restore snapshot", backups.map { it.label }, "") { idx ->
                        restoreBackupFromFile(backups[idx].file)
                    }
                }
            }
        ), hasIcons = true))
        body.addView(groupLabel("Local Data"))
        body.addView(group(listOf(
            row("Clear library", "Remove all ${libraryIds.size} saved titles for this device") {
                AlertDialog.Builder(this)
                    .setTitle("Clear library?")
                    .setMessage("This removes every saved title. It can't be undone.")
                    .setPositiveButton("Clear") { _, _ ->
                        libraryIds.clear()
                        saveLibrary()
                        ReleaseNotifications.followsChanged(this)
                        renderShell()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        ), hasIcons = false))
    }

    // region theme studio

    // Slot order: 0 background, 1 sidebar, 2 card surface, 3 text, 4 muted text, 5 primary accent, 6 secondary accent.
    private val studioRoleNames = listOf(
        "Background", "Sidebar", "Card Surface", "Text Color", "Muted text", "Primary Accent", "Secondary Accent"
    )
    private val studioRoleHints = listOf(
        "Main app canvas backdrop",
        "Navigation rail & side drawers",
        "Cards, settings rows & popups",
        "Primary headings & body typography",
        "Captions, metadata & secondary labels",
        "Primary buttons, active badges & glow",
        "Secondary tags, gradients & highlights"
    )
    private val studioQuickSwatches = listOf(
        listOf("#080A12", "#000000", "#111827", "#140D1B", "#0B1914", "#F4F1EA"),
        listOf("#0D101B", "#08080A", "#182032", "#1C1326", "#0F221C", "#EAE5DA"),
        listOf("#161B2B", "#141418", "#1F293D", "#271B36", "#152E26", "#FFFFFF"),
        listOf("#F8FAFC", "#F2EAD3", "#E2E8F0", "#FFFFFF", "#1E293B", "#18181B"),
        listOf("#8C94A8", "#94A3B8", "#92A0BD", "#A9A6BF", "#64748B", "#5A657D"),
        listOf("#F5C518", "#F43F5E", "#38BDF8", "#34D399", "#A855F7", "#FB923C"),
        listOf("#6366F1", "#EC4899", "#14B8A6", "#F59E0B", "#8B5CF6", "#06B6D4")
    )
    /** Desktop Theme Studio starter palettes: name, background, sidebar, surface, accent, secondary accent, text. */
    private val studioStarters = listOf(
        listOf("Midnight Gold", "#090C16", "#0E1322", "#161D31", "#F5C518", "#6366F1", "#F8FAFC"),
        listOf("Sakura Dusk", "#160D1A", "#1F1324", "#2B1B32", "#F472B6", "#C084FC", "#FDF2F8"),
        listOf("Emerald Forest", "#081512", "#0D201B", "#142E27", "#34D399", "#2DD4BF", "#ECFDF5"),
        listOf("Crimson Noir", "#12090B", "#1B0E11", "#28151A", "#F43F5E", "#FB923C", "#FFF1F2"),
        listOf("Nordic Ice", "#F3F6FA", "#E8EEF5", "#FFFFFF", "#2563EB", "#0EA5E9", "#0F172A"),
        listOf("OLED Pure", "#000000", "#08080A", "#141418", "#F5C518", "#38BDF8", "#FFFFFF")
    )
    private val studioColors = IntArray(7)
    private var studioName = ""
    /** Id of the custom theme being edited, or null when creating a new one. */
    private var studioEditingId: String? = null

    private fun sidebarColor() = Color.parseColor(activeTheme.sidebarHex)

    private fun hexOf(c: Int): String = String.format(Locale.ROOT, "#%06X", c and 0xFFFFFF)

    private fun parseHexOrNull(raw: String?): Int? {
        val t = raw?.trim()?.removePrefix("#") ?: return null
        if (!Regex("^[0-9A-Fa-f]{6}$").matches(t)) return null
        return Color.parseColor("#$t")
    }

    private fun relLuminance(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
    }

    /** WCAG 2.x contrast ratio between two colours (1..21). */
    private fun contrastRatio(a: Int, b: Int): Double {
        val l1 = relLuminance(a)
        val l2 = relLuminance(b)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    private fun loadStudioFrom(t: AppTheme) {
        studioColors[0] = Color.parseColor(t.backgroundHex)
        studioColors[1] = Color.parseColor(t.sidebarHex)
        studioColors[2] = Color.parseColor(t.surfaceHex)
        studioColors[3] = Color.parseColor(t.textHex)
        studioColors[4] = Color.parseColor(t.mutedTextHex)
        studioColors[5] = Color.parseColor(t.accentHex)
        studioColors[6] = Color.parseColor(t.secondaryAccentHex)
    }

    /** Opens the full-page Theme Studio, prefilled with [edit] (a custom theme) or the active theme for a new one. */
    private fun openThemeStudio(edit: AppTheme?) {
        studioEditingId = edit?.id
        studioName = edit?.name ?: AppI18n.t("My Cosmic Theme")
        loadStudioFrom(edit ?: activeTheme)
        renderThemeStudio()
    }

    private fun studioTheme(): AppTheme {
        val name = studioName.trim().ifEmpty { AppI18n.t("My Cosmic Theme") }
        val slug = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val id = studioEditingId ?: ("custom-" + slug.ifEmpty { System.currentTimeMillis().toString() })
        return AppTheme(
            id = id,
            name = name,
            backgroundHex = hexOf(studioColors[0]),
            sidebarHex = hexOf(studioColors[1]),
            surfaceHex = hexOf(studioColors[2]),
            accentHex = hexOf(studioColors[5]),
            secondaryAccentHex = hexOf(studioColors[6]),
            textHex = hexOf(studioColors[3]),
            mutedTextHex = hexOf(studioColors[4]),
            builtIn = false
        )
    }

    private fun renderThemeStudio() {
        resetTransientState()
        rerender = { renderThemeStudio() }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        val exit: () -> Unit = { openSettings(PAGE_THEME) }

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(32)) }
        pageHeader(body, "Theme Studio", showBack = true) { exit() }
        body.addView(text("Craft a custom CosmiStream palette with live preview and contrast verification", 13.5f, mutedColor()).apply {
            setPadding(dp(24), 0, dp(24), dp(4))
            setLineSpacing(0f, 1.1f)
        })

        val previewHolder = FrameLayout(this)
        val contrastBadge = text("", 12.5f, textColor(), tfBold)
        val slotSwatches = arrayOfNulls<View>(7)
        val slotHex = arrayOfNulls<TextView>(7)

        fun refreshPreview() {
            previewHolder.removeAllViews()
            previewHolder.addView(buildStudioPreview(), FrameLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        fun refresh() {
            refreshPreview()
            val ratio = contrastRatio(studioColors[0], studioColors[3])
            val grade = if (ratio >= 7.0) "AAA" else if (ratio >= 4.5) "AA" else AppI18n.t("Low")
            contrastBadge.text = String.format(Locale.ROOT, AppI18n.t("Contrast %.1f:1 · %s"), ratio, grade)
            contrastBadge.setTextColor(Color.parseColor(if (ratio >= 7.0) "#34D399" else if (ratio >= 4.5) "#F5C518" else "#EF5350"))
            for (i in 0 until 7) {
                slotSwatches[i]?.background = rounded(studioColors[i], 12, withAlpha(textColor(), 90), 1)
                slotHex[i]?.text = hexOf(studioColors[i])
            }
        }

        // Theme name
        val nameField = EditText(this).apply {
            setText(studioName)
            setSelection(studioName.length)
            hint = AppI18n.t("Theme name (e.g. Sunset Gold)")
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 17f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            filters = arrayOf(android.text.InputFilter.LengthFilter(40))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), rounded(Color.TRANSPARENT, 8, accentColor(), 2))
                addState(intArrayOf(), rounded(Color.TRANSPARENT, 8, outlineColor(), 1))
            }
            setPadding(dp(16), 0, dp(16), 0)
        }

        // Live preview card
        val previewCard = vbox().apply {
            background = rounded(surfaceColor(), 20)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val prevHead = hbox().apply { setPadding(dp(2), 0, dp(2), dp(10)) }
        prevHead.addView(text("Live Preview", 15f, textColor(), tfBold), lp(0, WRAP) { weight = 1f })
        prevHead.addView(contrastBadge)
        previewCard.addView(prevHead, lp(MATCH, WRAP))
        previewCard.addView(previewHolder, lp(MATCH, WRAP))
        val prevFoot = hbox().apply { setPadding(0, dp(12), 0, 0) }
        prevFoot.addView(pill("Auto-Fix Text Contrast", primary = false) {
            studioColors[3] = Color.parseColor(if (isLight(studioColors[0])) "#0F172A" else "#F8FAFC")
            if (contrastRatio(studioColors[0], studioColors[4]) < 3.0) studioColors[4] = blend(studioColors[0], studioColors[3], 0.62f)
            refresh()
        }.apply { textSize = 13.5f }, lp(0, WRAP) { weight = 1f })
        prevFoot.addView(pill("Randomize", primary = false) {
            randomizeStudio()
            refresh()
        }.apply { textSize = 13.5f }, lp(WRAP, WRAP) { marginStart = dp(8) })
        previewCard.addView(prevFoot, lp(MATCH, WRAP))

        // Starter palettes (horizontal, D-pad focusable chips)
        val presetsScroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val presetRow = hbox().apply { setPadding(dp(16), dp(2), dp(16), dp(6)) }
        for (sp in studioStarters) {
            val chip = hbox().apply {
                background = interactiveBg(surfaceColor(), 999, withAlpha(textColor(), 30))
                setPadding(dp(10), dp(9), dp(16), dp(9))
                contentDescription = sp[0]
            }
            val dots = FrameLayout(this)
            dots.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(sp[1]))
                    setStroke(dp(1), withAlpha(textColor(), 70))
                }
            }, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER_VERTICAL))
            dots.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(sp[4]))
                }
            }, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER_VERTICAL).apply { leftMargin = dp(11) })
            chip.addView(dots, lp(dp(26), dp(20)))
            chip.addView(text(sp[0], 13.5f, textColor(), tfBold), lp(WRAP, WRAP) { marginStart = dp(8) })
            clickable(chip) {
                studioColors[0] = Color.parseColor(sp[1])
                studioColors[1] = Color.parseColor(sp[2])
                studioColors[2] = Color.parseColor(sp[3])
                studioColors[5] = Color.parseColor(sp[4])
                studioColors[6] = Color.parseColor(sp[5])
                studioColors[3] = Color.parseColor(sp[6])
                studioColors[4] = blend(studioColors[0], studioColors[3], 0.62f)
                if (studioEditingId == null) nameField.setText(sp[0] + " Custom")
                refresh()
            }
            presetRow.addView(chip, lp(WRAP, WRAP) { marginEnd = dp(8) })
        }
        presetsScroller.addView(presetRow)

        // Colour slots
        val slotRows = (0 until 7).map { i ->
            val r = hbox().apply {
                setPadding(dp(16), dp(12), dp(16), dp(12))
                minimumHeight = dp(64)
                background = interactiveBg(Color.TRANSPARENT, 16)
                contentDescription = AppI18n.t(studioRoleNames[i])
            }
            val sw = View(this)
            slotSwatches[i] = sw
            r.addView(sw, lp(dp(38), dp(38)) { marginEnd = dp(14) })
            val col = vbox()
            col.addView(text(studioRoleNames[i], 15f, textColor(), tfBold))
            col.addView(text(studioRoleHints[i], 12.5f, mutedColor()).apply {
                setPadding(0, dp(3), 0, 0)
                setLineSpacing(0f, 1.1f)
            })
            r.addView(col, lp(0, WRAP) { weight = 1f })
            val hx = text("", 13.5f, textColor(), Typeface.create(Typeface.MONOSPACE, Typeface.BOLD))
            slotHex[i] = hx
            r.addView(hx, lp(WRAP, WRAP) { marginStart = dp(10) })
            clickable(r) {
                showColorPicker(studioRoleNames[i], studioColors[i], studioQuickSwatches[i]) { c ->
                    studioColors[i] = c
                    refresh()
                }
            }
            r
        }

        // Layout: two columns on TV / tablets, one column on phones.
        val leftCol = vbox()
        val rightCol = vbox()
        leftCol.addView(previewCard, lp(MATCH, WRAP) { setMargins(dp(16), dp(8), dp(16), dp(4)) })
        leftCol.addView(groupLabel("Starter Palettes"))
        leftCol.addView(presetsScroller, lp(MATCH, WRAP))
        rightCol.addView(groupLabel("Theme Name"))
        rightCol.addView(nameField, lp(MATCH, dp(56)) { setMargins(dp(20), 0, dp(20), dp(4)) })
        rightCol.addView(groupLabel("Colours"))
        rightCol.addView(group(slotRows, hasIcons = true))
        if (isWideSettingsLayout()) {
            val cols = hbox().apply { gravity = Gravity.TOP; setPadding(dp(8), 0, dp(8), 0) }
            cols.addView(leftCol, lp(0, WRAP) { weight = 1f })
            cols.addView(rightCol, lp(0, WRAP) { weight = 1.2f })
            body.addView(cols, lp(MATCH, WRAP))
        } else {
            body.addView(leftCol, lp(MATCH, WRAP))
            body.addView(rightCol, lp(MATCH, WRAP))
        }

        // Actions
        val actionsScroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val actions = hbox().apply { setPadding(dp(16), dp(16), dp(16), 0) }
        actions.addView(pill("Import JSON", primary = false) { showStudioImport() })
        actions.addView(pill("Export JSON", primary = false) { showStudioExport() }, lp(WRAP, WRAP) { marginStart = dp(8) })
        actions.addView(pill("Reset to Active", primary = false) {
            loadStudioFrom(activeTheme)
            refresh()
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        actionsScroller.addView(actions)
        body.addView(actionsScroller, lp(MATCH, WRAP))

        val save = text("Save & Apply Theme", 16f, onAccentColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(accentColor(), 999)
            clickable(this) { saveThemeStudio() }
        }
        body.addView(save, lp(MATCH, dp(52)) { setMargins(dp(20), dp(20), dp(20), 0) })
        body.addView(text("Cancel", 15f, textColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = interactiveBg(Color.TRANSPARENT, 999)
            clickable(this) { exit() }
        }, lp(MATCH, dp(48)) { setMargins(dp(20), dp(8), dp(20), 0) })

        nameField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                studioName = s?.toString().orEmpty()
                refreshPreview()
            }
        })
        refresh()

        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        backAction = { exit() }
        rootContainer.removeAllViews()
        rootContainer.addView(root)
        if (isAndroidTv()) slotRows.firstOrNull()?.post { slotRows.first().requestFocus() }
    }

    /** Miniature app mock painted with the studio colours: sidebar rail, title card with poster, accent button and tag. */
    private fun buildStudioPreview(): View {
        val bg = studioColors[0]
        val side = studioColors[1]
        val surf = studioColors[2]
        val txt = studioColors[3]
        val muted = studioColors[4]
        val acc = studioColors[5]
        val acc2 = studioColors[6]
        val onAcc = if (isLight(acc)) Color.parseColor("#0B132B") else Color.WHITE
        val frame = hbox().apply {
            gravity = Gravity.TOP
            background = rounded(bg, 18, withAlpha(txt, 34), 1)
            clipToOutline = true
        }
        val rail = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(side)
            setPadding(0, dp(14), 0, dp(14))
        }
        rail.addView(View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(acc) }
        }, lp(dp(22), dp(22)))
        for (i in 0 until 4) {
            rail.addView(View(this).apply { background = rounded(if (i == 0) acc else withAlpha(txt, 110), 4) },
                lp(dp(24), dp(7)) { topMargin = dp(if (i == 0) 20 else 14) })
        }
        frame.addView(rail, lp(dp(54), MATCH))

        val main = vbox().apply { setPadding(dp(14), dp(12), dp(14), dp(14)) }
        val head = hbox()
        head.addView(TextView(this).apply {
            text = studioName.trim().ifEmpty { AppI18n.t("My Cosmic Theme") }
            textSize = 14f
            setTextColor(txt)
            typeface = tfBold
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, lp(0, WRAP) { weight = 1f })
        head.addView(text("4K HDR", 10.5f, acc2, tfBold).apply {
            background = rounded(withAlpha(acc2, 55), 999)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        main.addView(head, lp(MATCH, WRAP))

        val card = vbox().apply {
            background = rounded(surf, 14, withAlpha(txt, 24), 1)
            setPadding(dp(10), dp(10), dp(10), dp(12))
        }
        val poster = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(blend(surf, acc, 0.55f), blend(surf, acc2, 0.45f), blend(bg, surf, 0.5f))
            ).apply { cornerRadius = dpf(10f) }
        }
        poster.addView(icon(R.drawable.ic_play, 30, withAlpha(Color.WHITE, 210)),
            FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        card.addView(poster, lp(MATCH, dp(92)))
        card.addView(text("Dune: Part Three", 16f, txt, tfBold).apply { setPadding(0, dp(10), 0, 0) })
        card.addView(text("2026  •  Sci-Fi  •  IMDb 7.9", 11.5f, muted).apply { setPadding(0, dp(5), 0, 0) })
        card.addView(text("Political plots and a galaxy-wide journey.", 12.5f, muted).apply {
            setPadding(0, dp(4), 0, 0)
            setLineSpacing(0f, 1.1f)
        })
        val btns = hbox().apply { setPadding(0, dp(10), 0, 0) }
        btns.addView(text("▶  Play", 12.5f, onAcc, tfBold).apply {
            background = rounded(acc, 999)
            setPadding(dp(14), dp(7), dp(14), dp(7))
        })
        btns.addView(text("+ Library", 12.5f, txt, tfBold).apply {
            background = rounded(withAlpha(txt, 26), 999)
            setPadding(dp(12), dp(7), dp(12), dp(7))
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        btns.addView(text("Sci-Fi", 11.5f, acc2, tfBold).apply {
            background = rounded(withAlpha(acc2, 45), 999, withAlpha(acc2, 150), 1)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        card.addView(btns)
        main.addView(card, lp(MATCH, WRAP) { topMargin = dp(10) })
        frame.addView(main, lp(0, WRAP) { weight = 1f })
        return frame
    }

    private fun randomizeStudio() {
        val r = java.util.Random()
        val hue = r.nextFloat() * 360f
        fun hsv(h: Float, s: Float, v: Float): Int = Color.HSVToColor(floatArrayOf(h % 360f, s, v))
        if (r.nextInt(5) == 0) {
            studioColors[0] = hsv(hue, 0.08f, 0.96f)
            studioColors[1] = hsv(hue, 0.12f, 0.91f)
            studioColors[2] = Color.WHITE
            studioColors[5] = hsv(hue, 0.78f, 0.78f)
            studioColors[6] = hsv(hue + 50f, 0.70f, 0.75f)
            studioColors[3] = Color.parseColor("#0F172A")
        } else {
            studioColors[0] = hsv(hue, 0.36f, 0.09f)
            studioColors[1] = hsv(hue, 0.34f, 0.13f)
            studioColors[2] = hsv(hue, 0.30f, 0.18f)
            studioColors[5] = hsv(hue + 43f, 0.78f, 0.94f)
            studioColors[6] = hsv(hue + 198f, 0.70f, 0.88f)
            studioColors[3] = Color.parseColor("#F8FAFC")
        }
        studioColors[4] = blend(studioColors[0], studioColors[3], 0.62f)
    }

    private fun saveThemeStudio() {
        if (studioName.trim().isEmpty()) {
            Toast.makeText(this, AppI18n.t("Please enter a theme name."), Toast.LENGTH_SHORT).show()
            return
        }
        val custom = runCatching { studioTheme() }.getOrElse { err ->
            Toast.makeText(this, err.message ?: AppI18n.t("Invalid hex color"), Toast.LENGTH_LONG).show()
            return
        }
        customThemes.removeAll { it.id == custom.id }
        customThemes.add(custom)
        saveCustomThemes()
        activeTheme = custom
        prefs.edit().putString("theme_id", custom.id).apply()
        openSettings(PAGE_THEME)
    }

    /**
     * Loads desktop-compatible theme JSON (backgroundHex, sidebarHex, surfaceHex, accentHex, secondaryAccentHex,
     * textHex, mutedTextHex, name) into the studio. Missing optional keys get the same defaults as the desktop import.
     */
    private fun applyStudioJson(raw: String): Boolean {
        val result = runCatching {
            val o = JSONObject(raw.trim())
            fun opt(key: String): Int? {
                val v = o.optString(key, "").trim()
                if (v.isEmpty() || v == "null") return null
                return parseHexOrNull(v) ?: throw IllegalArgumentException(AppI18n.t("Invalid hex color") + ": $v (#RRGGBB)")
            }
            val name = o.optString("name", "").trim()
            val bg = opt("backgroundHex")
            val surf = opt("surfaceHex")
            val acc = opt("accentHex")
            if (name.isEmpty() || name == "null" || bg == null || surf == null || acc == null) {
                throw IllegalArgumentException(AppI18n.t("JSON must include name, backgroundHex, surfaceHex, and accentHex."))
            }
            val txt = opt("textHex") ?: Color.parseColor("#F5F7FC")
            studioColors[0] = bg
            studioColors[1] = opt("sidebarHex") ?: blend(bg, surf, 0.45f)
            studioColors[2] = surf
            studioColors[3] = txt
            studioColors[4] = opt("mutedTextHex") ?: blend(bg, txt, 0.62f)
            studioColors[5] = acc
            studioColors[6] = opt("secondaryAccentHex") ?: highlightColor()
            studioName = name
        }
        result.exceptionOrNull()?.let { err ->
            Toast.makeText(this, AppI18n.t("Invalid theme JSON") + ": " + (err.message ?: ""), Toast.LENGTH_LONG).show()
        }
        return result.isSuccess
    }

    private fun showStudioImport() {
        choose("Import JSON", listOf("Paste JSON", "Choose JSON file"), "") { which ->
            if (which == 0) {
                showStudioPasteDialog()
            } else {
                openDocument(arrayOf("application/json", "text/plain", "*/*"), title = AppI18n.t("Choose JSON file"),
                    extraExtensions = setOf("json")) { uri ->
                    val raw = runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                    if (raw == null) {
                        Toast.makeText(this, AppI18n.t("Could not read file"), Toast.LENGTH_LONG).show()
                    } else if (applyStudioJson(raw)) {
                        Toast.makeText(this, AppI18n.t("Theme imported — review and save"), Toast.LENGTH_SHORT).show()
                        renderThemeStudio()
                    }
                }
            }
        }
    }

    private fun showStudioPasteDialog() {
        val input = EditText(this).apply {
            hint = AppI18n.t("Paste theme JSON here")
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            typeface = Typeface.MONOSPACE
            textSize = 13f
            minLines = 6
            maxLines = 12
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, FrameLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle(AppI18n.t("Paste Theme JSON to Import"))
            .setView(wrap)
            .setPositiveButton(AppI18n.t("Import")) { _, _ ->
                if (applyStudioJson(input.text.toString())) {
                    Toast.makeText(this, AppI18n.t("Theme imported — review and save"), Toast.LENGTH_SHORT).show()
                    renderThemeStudio()
                }
            }
            .setNegativeButton(AppI18n.t("Cancel"), null)
            .show()
    }

    private fun showStudioExport() {
        val json = runCatching { AppTheme.toJson(studioTheme()) }.getOrElse { err ->
            Toast.makeText(this, err.message ?: AppI18n.t("Invalid hex color"), Toast.LENGTH_LONG).show()
            return
        }
        val view = TextView(this).apply {
            text = json
            setTextColor(textColor())
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            setTextIsSelectable(true)
            setPadding(dp(22), dp(10), dp(22), dp(4))
        }
        AlertDialog.Builder(this)
            .setTitle(AppI18n.t("Export JSON"))
            .setView(ScrollView(this).apply { addView(view) })
            .setPositiveButton(AppI18n.t("Share")) { _, _ ->
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_SUBJECT, studioName.trim().ifEmpty { "CosmiStream theme" } + ".json")
                    putExtra(Intent.EXTRA_TEXT, json)
                }
                runCatching { startActivity(Intent.createChooser(share, AppI18n.t("Export JSON"))) }
                    .onFailure { Toast.makeText(this, AppI18n.t("No app can share this"), Toast.LENGTH_SHORT).show() }
            }
            .setNeutralButton(AppI18n.t("Copy")) { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("CosmiStream theme", json))
                Toast.makeText(this, AppI18n.t("Copied"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(AppI18n.t("Close"), null)
            .show()
    }

    /**
     * Colour picker dialog: live swatch, hue / saturation / brightness sliders (D-pad left/right adjusts the focused
     * slider), #RRGGBB hex input and optional quick swatches.
     */
    private fun showColorPicker(title: String, initial: Int, quick: List<String>, onPick: (Int) -> Unit) {
        val hsv = FloatArray(3)
        Color.colorToHSV(initial, hsv)
        var current = initial or -0x1000000
        var syncing = false
        val content = vbox().apply { setPadding(dp(22), dp(10), dp(22), dp(4)) }
        val preview = View(this)
        content.addView(preview, lp(MATCH, dp(52)))
        val hexIn = EditText(this).apply {
            setSingleLine()
            hint = "#RRGGBB"
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(android.text.InputFilter.LengthFilter(7))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val labels = listOf("Hue", "Saturation", "Brightness")
        val maxes = intArrayOf(360, 100, 100)
        val bars = arrayOfNulls<SeekBar>(3)
        val values = arrayOfNulls<TextView>(3)
        fun syncUi(updateHex: Boolean) {
            syncing = true
            preview.background = rounded(current, 14, withAlpha(textColor(), 90), 1)
            val prog = intArrayOf(Math.round(hsv[0]), Math.round(hsv[1] * 100f), Math.round(hsv[2] * 100f))
            for (i in 0 until 3) {
                bars[i]?.progress = prog[i]
                values[i]?.text = if (i == 0) "${prog[i]}°" else "${prog[i]}%"
            }
            if (updateHex) {
                hexIn.setText(hexOf(current))
                hexIn.setSelection(hexIn.text.length)
            }
            syncing = false
        }
        for (i in 0 until 3) {
            val head = hbox().apply { setPadding(0, dp(14), 0, dp(2)) }
            head.addView(text(labels[i], 13.5f, textColor(), tfBold), lp(0, WRAP) { weight = 1f })
            val v = text("", 13f, mutedColor(), tfMedium)
            values[i] = v
            head.addView(v)
            content.addView(head, lp(MATCH, WRAP))
            val bar = SeekBar(this).apply {
                max = maxes[i]
                isFocusable = true
                keyProgressIncrement = if (i == 0) 5 else 2
                progressTintList = ColorStateList.valueOf(accentColor())
                thumbTintList = ColorStateList.valueOf(accentColor())
                contentDescription = AppI18n.t(labels[i])
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (syncing) return
                        if (i == 0) hsv[0] = progress.toFloat().coerceAtMost(359.9f) else hsv[i] = progress / 100f
                        current = Color.HSVToColor(hsv)
                        syncUi(updateHex = true)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
            }
            bars[i] = bar
            content.addView(bar, lp(MATCH, dp(40)))
        }
        content.addView(text("Hex colour", 13.5f, textColor(), tfBold).apply { setPadding(0, dp(14), 0, 0) })
        content.addView(hexIn, lp(MATCH, WRAP))
        hexIn.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (syncing) return
                val c = parseHexOrNull(s?.toString()) ?: return
                current = c
                Color.colorToHSV(c, hsv)
                syncUi(updateHex = false)
            }
        })
        if (quick.isNotEmpty()) {
            content.addView(text("Quick picks", 13.5f, textColor(), tfBold).apply { setPadding(0, dp(14), 0, dp(8)) })
            val qRow = hbox()
            for (h in quick) {
                val qc = Color.parseColor(h)
                val dot = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(qc)
                        setStroke(dp(1), withAlpha(textColor(), 90))
                    }
                    foreground = focusRingForeground(999)
                    contentDescription = h
                }
                clickable(dot) {
                    current = qc
                    Color.colorToHSV(qc, hsv)
                    syncUi(updateHex = true)
                }
                qRow.addView(dot, lp(dp(34), dp(34)) { marginEnd = dp(10) })
            }
            content.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(qRow)
            }, lp(MATCH, WRAP))
        }
        syncUi(updateHex = true)
        AlertDialog.Builder(this)
            .setTitle(AppI18n.t(title))
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(AppI18n.t("Apply")) { _, _ ->
                val typed = parseHexOrNull(hexIn.text.toString())
                onPick(typed ?: current)
            }
            .setNegativeButton(AppI18n.t("Cancel"), null)
            .show()
        bars[0]?.post { bars[0]?.requestFocus() }
    }

    // endregion

    private fun pill(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        text(AppI18n.t(label), 15f, if (primary) onAccentColor() else textColor(), tfBold).apply {
            gravity = Gravity.CENTER
            background = if (primary) interactiveBg(accentColor(), 999) else interactiveBg(surfaceColor(), 999)
            setPadding(dp(20), dp(11), dp(20), dp(11))
            clickable(this, onClick)
        }

    // endregion

    // region player

    // region official sources (android-sources): YouTube episodes on Details, Live TV country / category browser, Pluto TV

    /** Official-source lookups (YouTube search / resolve, iptv-org, Pluto TV); kept off the add-on stream executor. */
    private val officialExecutor = Executors.newFixedThreadPool(2)

    private fun runOfficial(task: () -> Unit) {
        try {
            officialExecutor.execute(task)
        } catch (e: RejectedExecutionException) {
            // Activity destroyed.
        }
    }

    /**
     * Adds "YouTube · <channel> ✓" stream rows to [container] for the movie / selected episode when its rights holder
     * publishes it on a verified YouTube channel. [isCurrent] says whether the Details screen still shows this list.
     */
    private fun addOfficialYouTubeRows(container: LinearLayout, item: ShowItem, sel: Pair<Int, Int>?, video: CinemetaVideo?,
                                       isCurrent: () -> Boolean, onUpdated: ((Boolean) -> Unit)? = null, onBack: () -> Unit) {
        if (!prefs.getBoolean(PREF_YT_EPISODES, true)) return
        if (item.isSample || !item.typeKnown || (item.isSeries && sel == null)) return
        val box = vbox().apply { tag = "YouTube" }
        container.addView(box)
        box.addView(text("Looking for official uploads on YouTube…", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(2), dp(4), 0, dp(8)) })
        val episodes = item.videos.map { it.season to it.episode }
        val epCode = if (item.isSeries && sel != null) episodeCode(sel.first, sel.second) else null
        val playItem = withNextEpisode(item.copy(epCode = epCode, epTitle = video?.title, nextEpCode = null, nextEpTitle = null), sel)
        val subtitle = listOfNotNull(shortEp(epCode), "YouTube").joinToString(" · ")
        runOfficial {
            val result = runCatching {
                val orig = if (item.hasImdbId) runCatching { OfficialTitles.lookup(item.id, USER_AGENT) }.getOrNull() else null
                val titles = listOfNotNull(orig?.title, item.title).distinctBy { YouTubeEpisodes.normalize(it) }
                val abs = sel?.let { YouTubeEpisodes.absoluteNumber(episodes, it.first, it.second) }
                YouTubeEpisodes.find(YouTubeEpisodes.Query(titles, !item.isSeries, sel?.first, sel?.second, abs, item.year, orig?.isTurkish))
            }
            mainHandler.post {
                if (isDestroyed || !isCurrent()) return@post
                box.removeAllViews()
                var hasMatches = false
                result.onSuccess { matches ->
                    hasMatches = matches.isNotEmpty()
                    for (m in matches) {
                        val v = m.item
                        val dur = if (v.durationSec > 0) formatClock(v.durationSec * 1000) else ""
                        box.addView(streamCard("YouTube", dur, "YouTube · ${v.uploader} ✓", v.title,
                            onDownload = { YtDownloadDialog.show(this, item.title, listOfNotNull(shortEp(epCode), v.uploader).joinToString(" · "), "YouTube", v.url) }) {
                            playOfficialYouTube(v, item.title, subtitle, playItem, onBack)
                        })
                    }
                }.onFailure {
                    box.addView(text("YouTube: " + YouTube.friendly(it.cause ?: it), 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(2), dp(4), 0, dp(8)) })
                }
                onUpdated?.invoke(hasMatches)
            }
        }
    }

    private fun formatClock(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        else String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60)
    }

    /** Resolves [v]'s streams (DASH video ≤ the preferred height + audio, captions) and plays them in the embedded player. */
    private fun playOfficialYouTube(v: YtItem, title: String, subtitle: String, playItem: ShowItem, onBack: () -> Unit) {
        Toast.makeText(this, "Opening ${v.uploader} on YouTube…", Toast.LENGTH_SHORT).show()
        val serial = detailsSerial
        runOfficial {
            val result = runCatching { YouTube.video(v.url) }
            mainHandler.post {
                if (isDestroyed || serial != detailsSerial) return@post
                result.onSuccess { info ->
                    // googlevideo URLs go through the loopback chunk proxy (YtStreamProxy).
                    val q = info.defaultQuality(prefs.getInt(PREF_YT_MAX_HEIGHT, 1080))?.let { YtStreamProxy.playable(it, LocalMedia.server) }
                    if (q == null) {
                        Toast.makeText(this, "No playable stream", Toast.LENGTH_LONG).show()
                        return@onSuccess
                    }
                    val langs = listOf(java.util.Locale.getDefault().language, "en").distinct()
                    openPlayer(title, subtitle, q.url, playItem, extras = StreamExtras.forYouTube(q, info.subtitles, langs)) { onBack() }
                }.onFailure {
                    Toast.makeText(this, "YouTube: " + YouTube.friendly(it.cause ?: it), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // Live TV: iptv-org countries / categories, favourites, Pluto TV.

    private var iptvCountries: List<IptvCountry> = emptyList()
    private var iptvCategories: List<IptvCategory> = emptyList()
    private val iptvPlaylistCache = HashMap<String, Pair<Long, List<IptvChannel>>>()
    private var plutoSession: PlutoSession? = null
    private var plutoData: Triple<List<PlutoChannel>, List<PlutoCategory>, Map<String, List<PlutoProgram>>>? = null
    private var plutoLoadedAt = 0L

    private fun deviceCountry(): String =
        (resources.configuration.locales.get(0)?.country?.takeIf { it.length == 2 } ?: java.util.Locale.getDefault().country).uppercase()

    /** "Browse" rows on the Live TV screen. */
    private fun liveBrowseRows(onBack: () -> Unit): View {
        val code = prefs.getString(PREF_IPTV_COUNTRY, null) ?: deviceCountry()
        val country = iptvCountries.firstOrNull { it.code == code }
        val favs = iptvFavourites().size
        return group(listOf(
            row("Channels by country", country?.let { "${it.flag} ${it.name} · all countries (iptv-org)" } ?: "All countries (iptv-org)", R.drawable.ic_globe, trailing = chevron()) {
                renderIptvCountries(onBack)
            },
            row("Channels by category", "News, movies, kids, music, sports…", R.drawable.ic_explore, trailing = chevron()) { renderIptvCategories(onBack) },
            row("Pluto TV", "Free, ad-supported channels where Pluto TV is available", R.drawable.ic_tv, trailing = chevron()) { renderPlutoTv(onBack) },
            row("Favourite channels", if (favs > 0) "$favs channels" else "Star channels to keep them here", R.drawable.ic_star, trailing = chevron()) {
                renderIptvChannelList("Favourite channels", null, onBack)
            }
        ), hasIcons = true)
    }

    private fun liveScreen(title: String, onBack: () -> Unit, build: (LinearLayout) -> Unit) {
        resetTransientState()
        screenTag = "live:$title"
        applySystemBarAppearance(lightContent = !isLight(bgColor()))
        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this)
        val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(24)) }
        pageHeader(body, title, showBack = true) { onBack() }
        build(body)
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        backAction = { onBack() }
        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun searchField(hint: String, onChange: (String) -> Unit): EditText = EditText(this).apply {
        this.hint = hint
        setTextColor(textColor())
        setHintTextColor(mutedColor())
        textSize = 15f
        setSingleLine()
        imeOptions = EditorInfo.IME_ACTION_DONE
        val fill = if (activeTheme.id == "red-giant") Color.parseColor("#240B11") else Color.TRANSPARENT
        val stroke = if (activeTheme.id == "red-giant") withAlpha(accentColor(), 110) else outlineColor()
        background = rounded(fill, 8, stroke, 1)
        setPadding(dp(14), 0, dp(14), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
        })
    }

    private fun loadIptvIndex(onDone: (String?) -> Unit) {
        if (iptvCountries.isNotEmpty() && iptvCategories.isNotEmpty()) { onDone(null); return }
        runOfficial {
            val c = runCatching { IptvOrg.parseCountries(httpGet(IptvOrg.COUNTRIES_URL)) }
            val k = runCatching { IptvOrg.parseCategories(httpGet(IptvOrg.CATEGORIES_URL)) }
            mainHandler.post {
                if (isDestroyed) return@post
                c.getOrNull()?.let { iptvCountries = it }
                k.getOrNull()?.let { iptvCategories = it }
                onDone((c.exceptionOrNull() ?: k.exceptionOrNull())?.let { friendlyError(it) })
            }
        }
    }

    private fun renderIptvCountries(onBack: () -> Unit) {
        val tag = "live:countries#${++detailsSerial}"
        rerender = { renderIptvCountries(onBack) }
        liveScreen("Countries", { renderLiveTv(onBack) }) { body ->
            screenTag = tag
            val list = vbox()
            var query = ""
            fun fill() {
                list.removeAllViews()
                if (iptvCountries.isEmpty()) {
                    list.addView(text("Loading countries…", 14f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(8), dp(24), 0) })
                    return
                }
                val mine = prefs.getString(PREF_IPTV_COUNTRY, null) ?: deviceCountry()
                val q = YouTubeEpisodes.normalize(query)
                val shown = iptvCountries.filter { q.isEmpty() || YouTubeEpisodes.normalize(it.name).contains(q) || it.code.equals(query.trim(), true) }
                    .sortedByDescending { it.code == mine }
                list.addView(group(shown.map { c ->
                    row("${c.flag}  ${c.name}", if (c.code == mine) "Your country" else c.code, trailing = chevron()) {
                        prefs.edit().putString(PREF_IPTV_COUNTRY, c.code).apply()
                        renderIptvChannelList("${c.flag} ${c.name}", IptvOrg.countryPlaylist(c.code)) { renderIptvCountries(onBack) }
                    }
                }, hasIcons = false))
            }
            body.addView(searchField("Search countries") { query = it; fill() }, lp(MATCH, dp(52)) { setMargins(dp(20), 0, dp(20), dp(12)) })
            body.addView(list)
            fill()
            loadIptvIndex { err ->
                if (screenTag != tag) return@loadIptvIndex
                if (err != null && iptvCountries.isEmpty()) {
                    list.removeAllViews()
                    list.addView(text("Couldn't load the country list: $err", 14f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(8), dp(24), 0) })
                } else fill()
            }
        }
    }

    private fun renderIptvCategories(onBack: () -> Unit) {
        val tag = "live:categories#${++detailsSerial}"
        rerender = { renderIptvCategories(onBack) }
        liveScreen("Categories", { renderLiveTv(onBack) }) { body ->
            screenTag = tag
            val list = vbox()
            fun fill(err: String?) {
                list.removeAllViews()
                when {
                    iptvCategories.isNotEmpty() -> list.addView(group(iptvCategories.map { c ->
                        row(c.name, null, trailing = chevron()) {
                            renderIptvChannelList(c.name, IptvOrg.categoryPlaylist(c.id)) { renderIptvCategories(onBack) }
                        }
                    }, hasIcons = false))
                    err != null -> list.addView(text("Couldn't load categories: $err", 14f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(8), dp(24), 0) })
                    else -> list.addView(text("Loading categories…", 14f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(8), dp(24), 0) })
                }
            }
            body.addView(list)
            fill(null)
            loadIptvIndex { err -> if (screenTag == tag) fill(err) }
        }
    }

    private fun iptvFavourites(): List<IptvChannel> = runCatching {
        val arr = org.json.JSONArray(prefs.getString(PREF_IPTV_FAVOURITES, "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            fun s(k: String) = o.optString(k).takeIf { it.isNotEmpty() }
            IptvChannel(o.optString("name"), o.optString("group"), s("url") ?: return@mapNotNull null, s("logo"), s("tvgId"), s("ua"), s("ref"))
        }
    }.getOrDefault(emptyList())

    private fun setIptvFavourite(ch: IptvChannel, on: Boolean) {
        val list = iptvFavourites().filterNot { it.key == ch.key } + (if (on) listOf(ch) else emptyList())
        val arr = org.json.JSONArray()
        for (c in list) arr.put(JSONObject().put("name", c.name).put("group", c.group).put("url", c.url).put("logo", c.logo ?: "")
            .put("tvgId", c.tvgId ?: "").put("ua", c.userAgent ?: "").put("ref", c.referrer ?: ""))
        prefs.edit().putString(PREF_IPTV_FAVOURITES, arr.toString()).apply()
    }

    /** Channel row with logo, resolution / group line and a favourite star (separate D-pad stop on the right). */
    private fun channelRow(name: String, sub: String, logo: String?, favourite: Boolean?, onFavourite: ((Boolean) -> Unit)?, onClick: () -> Unit): View {
        val wrap = hbox().apply { setPadding(dp(20), 0, dp(12), 0) }
        val r = hbox().apply {
            background = interactiveBg(Color.TRANSPARENT, 12)
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        val logoView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = rounded(raisedColor(), 8)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        r.addView(logoView, lp(dp(56), dp(40)) { marginEnd = dp(14) })
        if (logo != null) images.load(logo, dp(56), dp(40)) { bmp -> if (bmp != null && logoView.isAttachedToWindow) logoView.setImageBitmap(bmp) }
        else logoView.setImageResource(R.drawable.ic_tv)
        val col = vbox()
        col.addView(text(name, 16f, textColor(), tfMedium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        if (sub.isNotBlank()) col.addView(text(sub, 13f, mutedColor(), tfRegular).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0) })
        r.addView(col, lp(0, WRAP) { weight = 1f })
        clickable(r, onClick)
        wrap.addView(r, lp(0, WRAP) { weight = 1f })
        if (favourite != null && onFavourite != null) {
            var on: Boolean = favourite
            val star = icon(R.drawable.ic_star, 24, if (on) accentColor() else outlineColor()).apply {
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = interactiveBg(Color.TRANSPARENT, 999)
                contentDescription = "Favourite"
            }
            clickable(star) {
                on = !on
                star.imageTintList = ColorStateList.valueOf(if (on) accentColor() else outlineColor())
                onFavourite(on)
            }
            wrap.addView(star, lp(dp(44), dp(44)))
        }
        return wrap
    }

    /** Channels of an iptv-org playlist ([url]), or the favourites when [url] is null. */
    private fun renderIptvChannelList(title: String, url: String?, onBack: () -> Unit) {
        val tag = "live:list#${++detailsSerial}"
        rerender = { renderIptvChannelList(title, url, onBack) }
        val back = { if (url == null) renderLiveTv(onBack) else onBack() }
        liveScreen(title, back) { body ->
            screenTag = tag
            val hideFlaky = prefs.getBoolean(PREF_IPTV_HIDE_FLAKY, true)
            var group: String? = null
            var query = ""
            val chips = vbox()
            val list = vbox()
            val status = text("", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(4), dp(24), dp(8)) }
            var all: List<IptvChannel> = if (url == null) iptvFavourites() else emptyList()
            fun fill() {
                list.removeAllViews()
                val favKeys = iptvFavourites().map { it.key }.toSet()
                val q = YouTubeEpisodes.normalize(query)
                val visible = all.filter { url == null || !hideFlaky || (!it.geoBlocked && !it.notAlwaysOn) }
                val shown = visible.filter { (group == null || it.group == group) && (q.isEmpty() || YouTubeEpisodes.normalize(it.name).contains(q)) }
                status.text = when {
                    all.isEmpty() && url == null -> "No favourites yet: tap the star next to a channel."
                    all.isEmpty() -> status.text
                    else -> "${shown.size} of ${all.size} channels" + if (url != null && hideFlaky && visible.size < all.size) " · ${all.size - visible.size} geo-blocked / not 24/7 hidden" else ""
                }
                val visibleList = shown.take(400)
                val liveEntries = visibleList.map { c ->
                    LiveChannelEntry(c.cleanName, c.group.ifBlank { title }, c.url, StreamExtras.forIptv(c))
                }
                for ((idx, ch) in visibleList.withIndex()) {
                    val sub = listOfNotNull(ch.resolution, ch.group.takeIf { it.isNotBlank() }, if (ch.geoBlocked) "Geo-blocked" else null,
                        if (ch.notAlwaysOn) "Not 24/7" else null).joinToString(" · ")
                    list.addView(channelRow(ch.cleanName, sub, ch.logo, ch.key in favKeys, { on -> setIptvFavourite(ch, on) }) {
                        openPlayer(ch.cleanName, ch.group.ifBlank { title }, ch.url, null,
                            extras = StreamExtras.forIptv(ch), liveChannels = liveEntries, liveIndex = idx) {
                            renderIptvChannelList(title, url, onBack)
                        }
                    })
                }
            }
            fun fillChips() {
                chips.removeAllViews()
                val groups = all.map { it.group }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
                if (groups.size < 2) return
                val views = listOf(filterChip("All", group == null) { group = null; fillChips(); fill() }) +
                    groups.map { g -> filterChip(g, group == g) { group = g; fillChips(); fill() } }
                chips.addView(chipRow(*views.toTypedArray()))
            }
            body.addView(searchField("Search channels") { query = it; fill() }, lp(MATCH, dp(52)) { setMargins(dp(20), 0, dp(20), dp(12)) })
            if (url != null) {
                body.addView(toggleRow("Hide geo-blocked & not 24/7", "Channels iptv-org marks as region-locked or not always on air",
                    PREF_IPTV_HIDE_FLAKY, true) { renderIptvChannelList(title, url, onBack) })
            }
            body.addView(chips)
            body.addView(status)
            body.addView(list)
            body.addView(text("Channels are publicly available streams indexed by iptv-org; they play directly from the broadcaster. " +
                "Region-locked channels only work inside their country.", 12.5f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(12), dp(24), 0) })
            if (url == null) { fill(); return@liveScreen }
            val cached = iptvPlaylistCache[url]?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000L }?.second
            if (cached != null) {
                all = cached
                fillChips(); fill()
                return@liveScreen
            }
            status.text = "Loading channels…"
            runOfficial {
                val r = runCatching { IptvOrg.parseM3u(httpGet(url, 16 * 1024 * 1024)) }
                mainHandler.post {
                    if (isDestroyed || screenTag != tag) return@post
                    r.onSuccess {
                        iptvPlaylistCache[url] = System.currentTimeMillis() to it
                        all = it
                        if (it.isEmpty()) status.text = "No channels listed here."
                        fillChips(); fill()
                    }.onFailure { status.text = "Couldn't load channels: ${friendlyError(it)}" }
                }
            }
        }
    }

    private fun plutoClientId(): String = prefs.getString(PREF_PLUTO_CLIENT, null) ?: java.util.UUID.randomUUID().toString().also {
        prefs.edit().putString(PREF_PLUTO_CLIENT, it).apply()
    }

    private fun renderPlutoTv(onBack: () -> Unit, categoryId: String? = null) {
        val tag = "live:pluto#${++detailsSerial}"
        rerender = { renderPlutoTv(onBack, categoryId) }
        liveScreen("Pluto TV", { renderLiveTv(onBack) }) { body ->
            screenTag = tag
            val status = text("", 13.5f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(4), dp(24), dp(8)) }
            val chips = vbox()
            val list = vbox()
            body.addView(chips)
            body.addView(status)
            body.addView(list)
            body.addView(text("Pluto TV is free and ad-supported; its channel line-up depends on the country you're in.",
                12.5f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(12), dp(24), 0) })
            fun fill() {
                val (channels, categories, guide) = plutoData ?: return
                val session = plutoSession ?: return
                if (channels.isEmpty()) {
                    status.text = "Pluto TV has no channels for your region" + (session.country?.let { " ($it)" } ?: "") + "."
                    return
                }
                val cats = categories.filter { c -> c.channelIds.isNotEmpty() || channels.any { c.id in it.categoryIds } }
                val views = listOf(filterChip("All", categoryId == null) { renderPlutoTv(onBack, null) }) +
                    cats.map { c -> filterChip(c.name, categoryId == c.id) { renderPlutoTv(onBack, c.id) } }
                chips.addView(chipRow(*views.toTypedArray()))
                val cat = cats.firstOrNull { it.id == categoryId }
                val shown = if (cat == null) channels else channels.filter { cat.id in it.categoryIds || it.id in cat.channelIds }
                status.text = "${shown.size} channels"
                val now = System.currentTimeMillis()
                val visiblePluto = shown.take(400)
                val sNow = plutoSession
                val plutoEntries = if (sNow != null) visiblePluto.map { c ->
                    val (curP, _) = PlutoTv.nowNext(guide[c.id], now)
                    LiveChannelEntry(c.name, curP?.title ?: "Pluto TV", PlutoTv.streamUrl(sNow, c.id),
                        StreamExtras(userAgent = YouTube.BROWSER_USER_AGENT))
                } else emptyList()
                for ((idx, ch) in visiblePluto.withIndex()) {
                    val (cur, next) = PlutoTv.nowNext(guide[ch.id], now)
                    val sub = listOfNotNull(
                        cur?.let { "Now: " + it.title + (it.episode?.let { e -> " · $e" } ?: "") },
                        next?.let { "Next: " + it.title }
                    ).joinToString("\n").ifBlank { ch.summary.take(90) }
                    list.addView(channelRow("${ch.number}  ${ch.name}", sub, ch.logo, null, null) {
                        val s = plutoSession ?: return@channelRow
                        openPlayer(ch.name, cur?.title ?: "Pluto TV", PlutoTv.streamUrl(s, ch.id), null,
                            extras = StreamExtras(userAgent = YouTube.BROWSER_USER_AGENT),
                            liveChannels = plutoEntries, liveIndex = idx) { renderPlutoTv(onBack, categoryId) }
                    })
                }
            }
            val fresh = plutoData != null && (plutoSession?.expiresAt ?: 0L) > System.currentTimeMillis() &&
                System.currentTimeMillis() - plutoLoadedAt < 10 * 60_000L
            if (fresh) { fill(); return@liveScreen }
            status.text = "Connecting to Pluto TV…"
            val clientId = plutoClientId()
            runOfficial {
                val r = runCatching {
                    val s = PlutoTv.boot(clientId, USER_AGENT)
                    val channels = PlutoTv.channels(s, USER_AGENT)
                    val categories = runCatching { PlutoTv.categories(s, USER_AGENT) }.getOrDefault(emptyList())
                    val guide = runCatching { PlutoTv.timelines(s, channels.map { it.id }, USER_AGENT) }.getOrDefault(emptyMap())
                    s to Triple(channels, categories, guide)
                }
                mainHandler.post {
                    if (isDestroyed) return@post
                    r.onSuccess { (s, data) ->
                        plutoSession = s
                        plutoData = data
                        plutoLoadedAt = System.currentTimeMillis()
                        if (screenTag == tag) fill()
                    }.onFailure { if (screenTag == tag) status.text = "Couldn't reach Pluto TV: ${friendlyError(it)}" }
                }
            }
        }
    }

    // endregion

    // region live tv & add-on streams

    private var screenTag = ""

    private fun exportAndroidBackup() {
        AlertDialog.Builder(this)
            .setTitle("Keep this backup private")
            .setMessage(
                "The backup file contains your add-on configuration (add-on links can include debrid/API keys), " +
                    "IPTV playlist/EPG links (which can include Xtream logins) and your installed add-ons. " +
                    "Passwords and account tokens are not included.\n\n" +
                    "Store it somewhere private and don't share it."
            )
            .setPositiveButton("Export") { _, _ -> doExportAndroidBackup() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun doExportAndroidBackup() {
        val ts = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val suggested = "cosmistream-backup-$ts.json"
        val writeToUri: (Uri) -> Unit = { uri ->
            runCatching {
                val json = BackupManager.createBackupJson(prefs, CURRENT_VERSION, this)
                contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    ?: throw java.io.IOException("Could not open destination file")
                prefs.edit().putLong("backup_last_at", System.currentTimeMillis()).apply()
                Toast.makeText(this, "Backup exported successfully", Toast.LENGTH_SHORT).show()
                renderShell()
            }.onFailure { err ->
                Toast.makeText(this, "Backup failed: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
        val openBuiltInSave = {
            AndroidFilePicker.showSaveFile(this, AppI18n.t("Export Backup"), suggested, filePickerColors()) { uri ->
                writeToUri(uri)
            }
        }
        if (!AndroidFilePicker.hasSystemCreateDocument(this, "application/json", suggested)) {
            openBuiltInSave()
            return
        }
        onBackupCreatePicked = { uri ->
            if (uri != null) writeToUri(uri)
        }
        pickingDocument = true
        try {
            createBackupDocument.launch(suggested)
        } catch (_: Exception) {
            pickingDocument = false
            onBackupCreatePicked = null
            openBuiltInSave()
        }
    }

    private fun restoreBackupFromUri(uri: Uri) {
        val raw = runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw java.io.IOException("Could not read file")
        }.getOrElse { err ->
            Toast.makeText(this, "Could not read backup: ${err.message}", Toast.LENGTH_LONG).show()
            return
        }
        confirmAndRestoreBackup(raw)
    }

    private fun restoreBackupFromFile(file: File) {
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrElse { err ->
            Toast.makeText(this, "Could not read backup: ${err.message}", Toast.LENGTH_LONG).show()
            return
        }
        confirmAndRestoreBackup(raw)
    }

    private fun confirmAndRestoreBackup(rawJson: String) {
        val summary = runCatching { BackupManager.inspectBackup(rawJson) }.getOrElse { err ->
            Toast.makeText(this, err.message ?: "Invalid backup file", Toast.LENGTH_LONG).show()
            return
        }
        val extraAddons = listOfNotNull(
            summary.cloudStreamCount.takeIf { it > 0 }?.let { "$it CloudStream" },
            summary.kodiCount.takeIf { it > 0 }?.let { "$it Kodi" }
        ).joinToString(", ")
        val addonSummary = if (extraAddons.isNotEmpty()) "${summary.addonsCount} Stremio ($extraAddons)" else "${summary.addonsCount}"
        // Add-ons that contain code (CloudStream .cs3 plugins, Kodi ZIPs) are listed one by one and need consent.
        val csPlugins = BackupManager.extractBackedUpCloudStreamPlugins(rawJson) // https:// only
        val kodiZips = BackupManager.extractEmbeddedKodiZips(rawJson)
        val kodiDownloads = BackupManager.extractDownloadableKodiAddons(rawJson)
        val csChecks = ArrayList<android.widget.CheckBox>()
        val kodiChecks = ArrayList<android.widget.CheckBox>()
        val kodiDlChecks = ArrayList<android.widget.CheckBox>()
        val col = vbox().apply { setPadding(dp(24), dp(12), dp(24), dp(4)) }
        col.addView(text(
            "Source: ${summary.platform} (v${summary.appVersion})\n" +
                "Profiles: ${summary.profilesCount} · Library: ${summary.libraryCount} · Add-ons: $addonSummary\n\n" +
                "This replaces your current local library, profiles, themes, add-ons and settings.",
            14f, textColor(), tfRegular
        ))
        if (csPlugins.isNotEmpty() || kodiZips.isNotEmpty() || kodiDownloads.isNotEmpty()) {
            col.addView(text(
                "Add-ons run code inside CosmiStream and can access your accounts. " +
                    "Only restore backups you made yourself or fully trust.",
                14f, Color.rgb(0xE5, 0x73, 0x73), tfBold
            ).apply { setPadding(0, dp(14), 0, dp(6)) })
            if (csPlugins.isNotEmpty()) {
                col.addView(text("CloudStream plugins (downloaded again)", 13f, textColor(), tfMedium).apply { setPadding(0, dp(8), 0, 0) })
                for (p in csPlugins) {
                    val repo = p.repoName.ifBlank { "unknown repo" }
                    val host = p.downloadHost().ifBlank { "?" }
                    csChecks += android.widget.CheckBox(this).apply {
                        text = "${p.name}\n$repo · from $host"
                        isChecked = true
                        setTextColor(textColor())
                    }.also { col.addView(it) }
                }
            }
            if (kodiZips.isNotEmpty()) {
                col.addView(text("Kodi add-ons (ZIPs inside the backup)", 13f, textColor(), tfMedium).apply { setPadding(0, dp(8), 0, 0) })
                for (k in kodiZips) {
                    kodiChecks += android.widget.CheckBox(this).apply {
                        text = "${k.name}\n${k.id}" + if (k.version.isNotBlank()) " · v${k.version}" else ""
                        isChecked = true
                        setTextColor(textColor())
                    }.also { col.addView(it) }
                }
            }
            if (kodiDownloads.isNotEmpty()) {
                col.addView(text("Kodi add-ons (downloaded again)", 13f, textColor(), tfMedium).apply { setPadding(0, dp(8), 0, 0) })
                for (k in kodiDownloads) {
                    kodiDlChecks += android.widget.CheckBox(this).apply {
                        text = "${k.name}\n${k.id}" + (if (k.version.isNotBlank()) " · v${k.version}" else "") + " · from ${k.host}"
                        isChecked = true
                        setTextColor(textColor())
                    }.also { col.addView(it) }
                }
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Restore backup?")
            .setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("Restore") { _, _ ->
                val allowedKodi = kodiZips.filterIndexed { i, _ -> kodiChecks[i].isChecked }
                    .map { it.id.lowercase(Locale.ROOT) }.toSet()
                val csToRestore = csPlugins.filterIndexed { i, _ -> csChecks[i].isChecked }
                val kodiToDownload = kodiDownloads.filterIndexed { i, _ -> kodiDlChecks[i].isChecked }
                runCatching {
                    BackupManager.restoreBackup(prefs, rawJson, this, allowedKodi)
                    avatarCache.clear() // restored profile photos
                    loadSavedState()
                    csCatalog = null
                    ReleaseNotifications.followsChanged(this)
                    if (kodiToDownload.isNotEmpty()) {
                        val ctx = applicationContext
                        runNet {
                            var ok = 0
                            for (k in kodiToDownload) {
                                if (runCatching { KodiRuntime.installFromZipUrl(ctx, k.url, k.id) }.isSuccess) ok++
                            }
                            mainHandler.post {
                                if (!isDestroyed) toast("Restored $ok/${kodiToDownload.size} Kodi add-on(s)")
                            }
                        }
                    }
                    if (csToRestore.isNotEmpty()) {
                        val ctx = applicationContext
                        val existing = app.cosmistream.android.cs.CsRepos.loadInstalled(ctx)
                            .filter { it.isInstalled() }
                            .map { it.internalName.lowercase(Locale.ROOT) }.toHashSet()
                        val missing = csToRestore.filter { it.internalName.lowercase(Locale.ROOT) !in existing }
                        if (missing.isNotEmpty()) {
                            toast("Backup restored · reinstalling ${missing.size} CloudStream plugin(s)…")
                            runNet {
                                var ok = 0
                                for (p in missing) {
                                    if (runCatching { app.cosmistream.android.cs.CsRepos.install(ctx, p) }.isSuccess) ok++
                                }
                                mainHandler.post {
                                    if (!isDestroyed) {
                                        toast("Restored $ok/${missing.size} CloudStream plugin(s)")
                                        refreshCloudStreamPage()
                                    }
                                }
                            }
                        } else {
                            toast("Backup restored")
                        }
                    } else {
                        toast("Backup restored")
                    }
                    renderShell()
                }.onFailure { err ->
                    Toast.makeText(this, "Restore failed: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderLiveTv(onExit: () -> Unit) {
        resetTransientState()
        screenTag = "live"
        rerender = { renderLiveTv(onExit) }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this)
        val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(24)) }
        buildLiveTvSection(body, showBack = true, onExit = onExit)
        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        backAction = { onExit() }
        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun buildLiveTvSection(body: LinearLayout, showBack: Boolean, onExit: () -> Unit) {
        val savedUrl = prefs.getString("iptv_playlist_url", "").orEmpty()
        val savedEpgUrl = prefs.getString("iptv_epg_url", "").orEmpty()
        val uploadedFile = java.io.File(filesDir, "live_uploaded.m3u")
        val uploadedEpgFile = java.io.File(filesDir, "live_uploaded.epg")
        val refresh: () -> Unit = {
            if (showBack) renderLiveTv(onExit) else renderShell()
        }
        val refreshIfLive: () -> Unit = {
            if (screenTag == "live" || (screenTag == TAG_SHELL && activeTab == Tab.LIVE_TV)) refresh()
        }

        if (savedUrl == "local:m3u" && uploadedFile.isFile && playlistLoadedFrom != "local:m3u" && playlistStatus == null) {
            loadLocalM3uText(uploadedFile.readText(Charsets.UTF_8), prefs.getString("iptv_playlist_name", "Uploaded M3U") ?: "Uploaded M3U", refreshIfLive)
        } else if (savedUrl.startsWith("http") && playlistLoadedFrom != savedUrl && playlistStatus == null) {
            loadPlaylist(savedUrl, refreshIfLive)
        }
        if (savedEpgUrl == "local:epg" && uploadedEpgFile.isFile && liveEpgLoadedFrom != "local:epg" && liveEpgStatus == null) {
            loadLocalEpgFile(uploadedEpgFile, prefs.getString("iptv_epg_name", "Uploaded XMLTV") ?: "Uploaded XMLTV", refreshIfLive)
        } else if (savedEpgUrl.startsWith("http") && liveEpgLoadedFrom != savedEpgUrl && liveEpgStatus == null) {
            loadEpgUrl(savedEpgUrl, refreshIfLive)
        }

        pageHeader(body, "Live TV", showBack = showBack) { onExit() }

        // Compact horizontal broadcast source cards (Countries, Categories, Pluto TV, Favourites)
        val favCount = iptvFavourites().size
        fun sourceCard(title: String, sub: String, iconRes: Int, onClick: () -> Unit): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(surfaceColor(), 14, outlineColor(), 1)
                setPadding(dp(12), dp(10), dp(14), dp(10))
                addView(ImageView(context).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(accentColor())
                    background = rounded(withAlpha(accentColor(), 30), 10)
                    setPadding(dp(7), dp(7), dp(7), dp(7))
                }, lp(dp(34), dp(34)) { marginEnd = dp(10) })
                addView(vbox().apply {
                    addView(text(title, 13.5f, textColor(), tfBold))
                    addView(text(sub, 11.5f, mutedColor(), tfRegular))
                })
                clickable(this, onClick)
            }

        val sourcesScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val sourcesRow = hbox().apply { setPadding(dp(20), dp(4), dp(20), dp(8)) }
        val countryCode = prefs.getString(PREF_IPTV_COUNTRY, null) ?: deviceCountry()
        val countrySub = iptvCountries.firstOrNull { it.code == countryCode }?.let { "${it.flag} ${it.name}" } ?: "iptv-org"
        sourcesRow.addView(sourceCard("Countries", countrySub, R.drawable.ic_globe) { renderIptvCountries(refresh) }, lp(WRAP, WRAP) { marginEnd = dp(10) })
        sourcesRow.addView(sourceCard("Categories", "News, Sports…", R.drawable.ic_explore) { renderIptvCategories(refresh) }, lp(WRAP, WRAP) { marginEnd = dp(10) })
        sourcesRow.addView(sourceCard("Pluto TV", "Free channels", R.drawable.ic_tv) { renderPlutoTv(refresh) }, lp(WRAP, WRAP) { marginEnd = dp(10) })
        sourcesRow.addView(sourceCard("Favourites", if (favCount > 0) "$favCount saved" else "Starred", R.drawable.ic_star) {
            renderIptvChannelList("Favourite channels", null, refresh)
        }, lp(WRAP, WRAP))
        sourcesScroll.addView(sourcesRow)
        body.addView(sourcesScroll)

        // View mode switcher (Channels vs TV Guide EPG) + Playlist & EPG setup button
        val epgLabel = when {
            liveEpgStatus?.startsWith("Loading") == true -> "Loading EPG…"
            !liveEpgGuide.isEmpty -> "EPG (${liveEpgGuide.channelCount} ch)"
            else -> "Playlist & EPG"
        }
        val modeChipsHost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(20), dp(6), dp(20), dp(6))
        }
        val listHost = vbox()
        val allChannels = (playlistChannels.ifEmpty { builtInChannels }).take(M3U_MAX_CHANNELS)
        val groupCounts = LinkedHashMap<String, Int>()
        for (ch in allChannels) {
            val g = ch.group.ifBlank { "Live" }
            groupCounts[g] = (groupCounts[g] ?: 0) + 1
        }
        if (liveGroupFilter != "All" && !groupCounts.containsKey(liveGroupFilter)) liveGroupFilter = "All"

        lateinit var renderList: () -> Unit
        val groupChipsHost = hbox().apply { setPadding(dp(20), dp(4), dp(20), dp(6)) }

        fun rebuildModeChips() {
            modeChipsHost.removeAllViews()
            modeChipsHost.addView(filterChip("Channels (${allChannels.size})", !liveViewGuide) {
                liveViewGuide = false
                rebuildModeChips()
                renderList()
            }, lp(WRAP, WRAP) { marginEnd = dp(8) })
            modeChipsHost.addView(filterChip("TV Guide (EPG)", liveViewGuide) {
                liveViewGuide = true
                rebuildModeChips()
                renderList()
            }, lp(WRAP, WRAP) { marginEnd = dp(8) })
            modeChipsHost.addView(filterChip(epgLabel, !liveEpgGuide.isEmpty) {
                openLiveSetupDialog(savedUrl, savedEpgUrl, uploadedFile, uploadedEpgFile, refresh, refreshIfLive)
            }, lp(WRAP, WRAP))
        }
        val modeScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(modeChipsHost)
        }
        body.addView(modeScroll)

        // Status line (M3U + EPG summary)
        val statusParts = listOfNotNull(
            playlistStatus?.takeIf { it.isNotBlank() },
            liveEpgStatus?.takeIf { it.isNotBlank() }
        )
        if (statusParts.isNotEmpty()) {
            body.addView(text(statusParts.joinToString("  ·  "), 12.5f, mutedColor(), tfRegular).apply {
                setPadding(dp(22), dp(2), dp(22), dp(4))
            })
        }

        // Live search input (stays mounted so typing never loses focus)
        val searchBox = searchField("Search channels or shows…") { q ->
            liveSearchQuery = q
            renderList()
        }.apply {
            if (liveSearchQuery.isNotEmpty()) setText(liveSearchQuery)
        }
        body.addView(searchBox, lp(MATCH, dp(46)) {
            marginStart = dp(20); marginEnd = dp(20); topMargin = dp(4); bottomMargin = dp(6)
        })

        // Dynamic group filter chips
        fun rebuildGroupChips() {
            groupChipsHost.removeAllViews()
            if (groupCounts.size <= 1) return
            groupChipsHost.addView(filterChip("All (${allChannels.size})", liveGroupFilter == "All") {
                liveGroupFilter = "All"
                rebuildGroupChips()
                renderList()
            }, lp(WRAP, WRAP) { marginEnd = dp(8) })
            for ((g, cnt) in groupCounts.entries.sortedBy { it.key.lowercase(Locale.ROOT) }) {
                groupChipsHost.addView(filterChip("$g ($cnt)", liveGroupFilter == g) {
                    liveGroupFilter = g
                    rebuildGroupChips()
                    renderList()
                }, lp(WRAP, WRAP) { marginEnd = dp(8) })
            }
        }
        if (groupCounts.size > 1) {
            val groupScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(groupChipsHost)
            }
            body.addView(groupScroll)
        }

        body.addView(listHost)

        renderList = {
            listHost.removeAllViews()
            val q = liveSearchQuery.trim().lowercase(Locale.ROOT)
            val nowMs = System.currentTimeMillis()
            val filtered = allChannels.filter { ch ->
                val grp = ch.group.ifBlank { "Live" }
                if (liveGroupFilter != "All" && grp != liveGroupFilter) return@filter false
                if (q.isEmpty()) return@filter true
                if (ch.name.lowercase(Locale.ROOT).contains(q) || grp.lowercase(Locale.ROOT).contains(q)) return@filter true
                val nn = if (liveEpgGuide.isEmpty) null else liveEpgGuide.nowNext(ch.tvgId, ch.tvgName, ch.name, nowMs)
                nn?.now?.title?.lowercase(Locale.ROOT)?.contains(q) == true ||
                    nn?.next?.title?.lowercase(Locale.ROOT)?.contains(q) == true
            }

            fun playLiveChannel(idx: Int) {
                val liveEntries = filtered.map { c ->
                    val nn = if (liveEpgGuide.isEmpty) null else liveEpgGuide.nowNext(c.tvgId, c.tvgName, c.name, nowMs)
                    val sub = nn?.now?.let { "${XmltvEpg.formatTimeRange(it)} · ${it.title}" } ?: c.group.ifBlank { "Live TV" }
                    val extras = StreamExtras(
                        userAgent = c.userAgent ?: USER_AGENT,
                        referrer = c.referrer
                    )
                    LiveChannelEntry(c.name, sub, c.url, extras)
                }
                val ch = filtered[idx]
                val entry = liveEntries[idx]
                openPlayer(ch.name, entry.group, ch.url, null, extras = entry.extras,
                    liveChannels = liveEntries, liveIndex = idx) { refresh() }
            }

            if (liveViewGuide && liveEpgGuide.isEmpty) {
                val emptyCard = vbox().apply {
                    background = rounded(surfaceColor(), 16, outlineColor(), 1)
                    setPadding(dp(20), dp(20), dp(20), dp(20))
                    addView(text("TV Guide (XMLTV EPG)", 16.5f, textColor(), tfBold))
                    addView(text(
                        "Add an XMLTV EPG URL (.xml or .xml.gz) or upload a local guide file to see Now Playing, progress bars, and upcoming schedules for your channels.\n\nTip: M3U playlists with url-tvg=\"...\" automatically load their EPG.",
                        13.5f, mutedColor(), tfRegular
                    ).apply { setPadding(0, dp(8), 0, dp(14)) })
                    addView(pill("Set up XMLTV EPG", primary = true) {
                        openLiveSetupDialog(savedUrl, savedEpgUrl, uploadedFile, uploadedEpgFile, refresh, refreshIfLive)
                    }, lp(WRAP, dp(42)))
                }
                listHost.addView(emptyCard, lp(MATCH, WRAP) {
                    marginStart = dp(20); marginEnd = dp(20); topMargin = dp(8)
                })
            } else if (filtered.isEmpty()) {
                listHost.addView(text(
                    if (q.isNotEmpty()) "No channels or programmes match \"$liveSearchQuery\"."
                    else "No channels loaded yet. Tap \"Playlist & EPG\" to load an M3U playlist or browse Countries above.",
                    14f, mutedColor(), tfRegular
                ).apply { setPadding(dp(24), dp(20), dp(24), dp(12)) })
            } else if (liveViewGuide) {
                // TV Guide (EPG) timeline cards per channel
                for ((idx, ch) in filtered.take(120).withIndex()) {
                    val progs = liveEpgGuide.upcoming(ch.tvgId, ch.tvgName, ch.name, nowMs, 6)
                    val card = vbox().apply {
                        background = rounded(surfaceColor(), 14, outlineColor(), 1)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                    }
                    val header = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
                    val logoUrl = ch.logo ?: liveEpgGuide.iconFor(ch.tvgId, ch.tvgName, ch.name)
                    header.addView(buildChannelLogoView(logoUrl, 36), lp(dp(36), dp(36)) { marginEnd = dp(10) })
                    header.addView(vbox().apply {
                        addView(text(ch.name, 14.5f, textColor(), tfBold).apply {
                            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                        })
                        addView(text(ch.group.ifBlank { "Live TV" }, 11.5f, mutedColor(), tfRegular))
                    }, lp(0, WRAP) { weight = 1f })
                    header.addView(text("WATCH", 11f, onAccentColor(), tfBold).apply {
                        background = rounded(accentColor(), 8)
                        setPadding(dp(10), dp(5), dp(10), dp(5))
                        clickable(this) { playLiveChannel(idx) }
                    }, lp(WRAP, WRAP) { marginStart = dp(8) })
                    card.addView(header)

                    if (progs.isEmpty()) {
                        card.addView(text("No matching EPG entries for this channel", 12.5f, mutedColor(), tfRegular).apply {
                            setPadding(0, dp(8), 0, 0)
                        })
                    } else {
                        val stripScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
                        val strip = hbox().apply { setPadding(0, dp(10), 0, 0) }
                        for (p in progs) {
                            val airing = p.isAiringAt(nowMs)
                            val slot = vbox().apply {
                                background = rounded(
                                    if (airing) withAlpha(accentColor(), 36) else withAlpha(textColor(), 14),
                                    10,
                                    if (airing) accentColor() else outlineColor(),
                                    1
                                )
                                setPadding(dp(10), dp(8), dp(10), dp(8))
                                addView(text(
                                    XmltvEpg.formatTimeRange(p) + if (airing) "  ·  LIVE" else "",
                                    11f,
                                    if (airing) accentColor() else mutedColor(),
                                    tfBold
                                ))
                                addView(text(p.title, 13f, textColor(), tfBold).apply {
                                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                                    setPadding(0, dp(2), 0, 0)
                                })
                                if (airing) {
                                    addView(buildEpgProgressBar(p.progressPercent(nowMs)), lp(MATCH, dp(4)) { topMargin = dp(6) })
                                }
                                clickable(this) { openChannelEpgDialog(ch, nowMs) { playLiveChannel(idx) } }
                            }
                            strip.addView(slot, lp(dp(186), WRAP) { marginEnd = dp(8) })
                        }
                        stripScroll.addView(strip)
                        card.addView(stripScroll)
                    }
                    listHost.addView(card, lp(MATCH, WRAP) {
                        marginStart = dp(20); marginEnd = dp(20); bottomMargin = dp(10)
                    })
                }
            } else {
                // Redesigned broadcast channel cards with logos, LIVE badge, Now/Next + progress bar
                for ((idx, ch) in filtered.take(300).withIndex()) {
                    val nn = if (liveEpgGuide.isEmpty) null else liveEpgGuide.nowNext(ch.tvgId, ch.tvgName, ch.name, nowMs)
                    val logoUrl = ch.logo ?: nn?.channelIcon
                    val card = hbox().apply {
                        gravity = Gravity.CENTER_VERTICAL
                        background = rounded(surfaceColor(), 14, outlineColor(), 1)
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        clickable(this) { playLiveChannel(idx) }
                    }
                    card.addView(buildChannelLogoView(logoUrl, 48), lp(dp(48), dp(48)) { marginEnd = dp(12) })

                    val info = vbox()
                    val titleRow = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
                    titleRow.addView(text(ch.name, 15f, textColor(), tfBold).apply {
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    }, lp(0, WRAP) { weight = 1f })
                    titleRow.addView(text("● LIVE", 10f, onAccentColor(), tfBold).apply {
                        background = rounded(accentColor(), 6)
                        setPadding(dp(6), dp(2), dp(6), dp(2))
                    }, lp(WRAP, WRAP) { marginStart = dp(8) })
                    info.addView(titleRow)

                    if (nn?.now != null) {
                        val cur = nn.now
                        info.addView(text("${XmltvEpg.formatTimeRange(cur)} · ${cur.title}", 13f, accentColor(), tfBold).apply {
                            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                            setPadding(0, dp(3), 0, 0)
                        })
                        info.addView(buildEpgProgressBar(nn.progressPercent), lp(MATCH, dp(4)) { topMargin = dp(5); bottomMargin = dp(4) })
                        nn.next?.let { nxt ->
                            info.addView(text("Next ${XmltvEpg.formatTime(nxt.startMs)}: ${nxt.title}", 11.5f, mutedColor(), tfRegular).apply {
                                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                            })
                        }
                    } else {
                        val hostStr = runCatching { Uri.parse(ch.url).host.orEmpty() }.getOrDefault("")
                        val sub = listOf(ch.group.ifBlank { "Live TV" }, hostStr).filter { it.isNotBlank() }.joinToString(" · ")
                        info.addView(text(sub, 12.5f, mutedColor(), tfRegular).apply {
                            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                            setPadding(0, dp(3), 0, 0)
                        })
                    }
                    card.addView(info, lp(0, WRAP) { weight = 1f })

                    if (!liveEpgGuide.isEmpty) {
                        val epgBtn = text("EPG", 11f, textColor(), tfBold).apply {
                            background = rounded(withAlpha(textColor(), 20), 8, outlineColor(), 1)
                            setPadding(dp(8), dp(6), dp(8), dp(6))
                            clickable(this) { openChannelEpgDialog(ch, nowMs) { playLiveChannel(idx) } }
                        }
                        card.addView(epgBtn, lp(WRAP, WRAP) { marginStart = dp(8) })
                    }

                    listHost.addView(card, lp(MATCH, WRAP) {
                        marginStart = dp(20); marginEnd = dp(20); bottomMargin = dp(8)
                    })
                }
            }

            listHost.addView(text(
                "Only add playlists of channels you're allowed to watch. Streams play directly from their source.",
                12f, mutedColor(), tfRegular
            ).apply { setPadding(dp(24), dp(8), dp(24), dp(4)) })
        }

        rebuildModeChips()
        rebuildGroupChips()
        renderList()
    }

    private fun buildChannelLogoView(logoUrl: String?, sizeDp: Int): View {
        val box = FrameLayout(this).apply {
            background = rounded(withAlpha(accentColor(), 26), 12)
        }
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.ic_tv)
            imageTintList = ColorStateList.valueOf(accentColor())
            setPadding(dp(sizeDp / 4), dp(sizeDp / 4), dp(sizeDp / 4), dp(sizeDp / 4))
        }
        box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
        if (!logoUrl.isNullOrBlank() && logoUrl.startsWith("https://")) {
            val px = dp(sizeDp)
            images.load(logoUrl, px, px) { bmp ->
                if (bmp != null && iv.isAttachedToWindow) {
                    iv.imageTintList = null
                    iv.setPadding(dp(4), dp(4), dp(4), dp(4))
                    box.background = rounded(Color.WHITE, 12)
                    iv.setImageBitmap(bmp)
                }
            }
        }
        return box
    }

    private fun buildEpgProgressBar(percent: Int): View {
        val pct = percent.coerceIn(0, 100)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(withAlpha(textColor(), 30), 4)
            addView(View(context).apply {
                background = rounded(accentColor(), 4)
            }, LinearLayout.LayoutParams(0, MATCH, maxOf(2, pct).toFloat()))
            if (pct < 100) {
                addView(View(context), LinearLayout.LayoutParams(0, MATCH, (100 - maxOf(2, pct)).toFloat()))
            }
        }
    }

    private fun openLiveSetupDialog(
        savedUrl: String,
        savedEpgUrl: String,
        uploadedFile: java.io.File,
        uploadedEpgFile: java.io.File,
        refresh: () -> Unit,
        refreshIfLive: () -> Unit
    ) {
        val container = vbox().apply { setPadding(dp(20), dp(14), dp(20), dp(8)) }
        container.addView(text("M3U Playlist URL", 13.5f, textColor(), tfBold))
        val m3uField = EditText(this).apply {
            hint = "https://example.com/playlist.m3u"
            setText(if (savedUrl == "local:m3u") "" else savedUrl)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 14.5f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(Color.TRANSPARENT, 8, outlineColor(), 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        container.addView(m3uField, lp(MATCH, WRAP) { topMargin = dp(6); bottomMargin = dp(10) })

        val m3uBtns = hbox()
        lateinit var dlg: AlertDialog
        m3uBtns.addView(pill("Upload M3U", primary = false) {
            dlg.dismiss()
            openDocument(
                arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "text/*", "*/*"),
                title = AppI18n.t("Upload M3U")
            ) { uri ->
                val text = runCatching { contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() } }.getOrNull()
                if (text.isNullOrBlank()) {
                    Toast.makeText(this, "Couldn't read that M3U file", Toast.LENGTH_SHORT).show()
                } else {
                    val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "playlist.m3u" } ?: "playlist.m3u"
                    runCatching { uploadedFile.writeText(text, Charsets.UTF_8) }
                    prefs.edit().putString("iptv_playlist_url", "local:m3u").putString("iptv_playlist_name", name).apply()
                    loadLocalM3uText(text, name, refreshIfLive)
                    refresh()
                }
            }
        }, lp(WRAP, dp(40)) { marginEnd = dp(8) })
        m3uBtns.addView(pill("iptv-org Science", primary = false) {
            m3uField.setText(PRESET_PLAYLIST)
        }, lp(WRAP, dp(40)))
        container.addView(m3uBtns, lp(MATCH, WRAP) { bottomMargin = dp(16) })

        container.addView(text("XMLTV EPG Guide URL (.xml / .xml.gz)", 13.5f, textColor(), tfBold))
        val epgField = EditText(this).apply {
            hint = "https://example.com/epg.xml.gz"
            setText(if (savedEpgUrl == "local:epg") "" else savedEpgUrl)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 14.5f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(Color.TRANSPARENT, 8, outlineColor(), 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        container.addView(epgField, lp(MATCH, WRAP) { topMargin = dp(6); bottomMargin = dp(10) })

        val epgBtns = hbox()
        epgBtns.addView(pill("Upload XMLTV", primary = false) {
            dlg.dismiss()
            openDocument(
                arrayOf("application/xml", "text/xml", "application/gzip", "*/*"),
                title = AppI18n.t("Upload XMLTV")
            ) { uri ->
                // Stream the pick straight to app storage off the UI thread: big guides must not be loaded into memory.
                val tmp = java.io.File(uploadedEpgFile.parentFile, uploadedEpgFile.name + ".part")
                runOfficial {
                    val copied = runCatching {
                        contentResolver.openInputStream(uri)?.use { input ->
                            XmltvEpg.CappedInputStream(input, XmltvEpg.MAX_FILE_BYTES, "XMLTV file exceeds 512 MB").use { capped ->
                                tmp.outputStream().use { capped.copyTo(it, 64 * 1024) }
                            }
                        }
                    }.getOrNull()
                    val ok = copied != null && copied >= 4 && tmp.renameTo(uploadedEpgFile)
                    if (!ok) tmp.delete()
                    mainHandler.post {
                        if (isDestroyed) return@post
                        if (!ok) {
                            Toast.makeText(this, "Couldn't read XMLTV file (or > 512 MB)", Toast.LENGTH_SHORT).show()
                        } else {
                            val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "guide.xml" } ?: "guide.xml"
                            prefs.edit().putString("iptv_epg_url", "local:epg").putString("iptv_epg_name", name).apply()
                            loadLocalEpgFile(uploadedEpgFile, name, refreshIfLive)
                            refresh()
                        }
                    }
                }
            }
        }, lp(WRAP, dp(40)) { marginEnd = dp(8) })
        if (!liveEpgGuide.isEmpty || savedEpgUrl.isNotBlank()) {
            epgBtns.addView(pill("Clear EPG", primary = false) {
                liveEpgGuide = XmltvEpg.Guide.EMPTY
                liveEpgStatus = null
                liveEpgLoadedFrom = null
                prefs.edit().remove("iptv_epg_url").remove("iptv_epg_name").apply()
                runCatching { uploadedEpgFile.delete() }
                dlg.dismiss()
                refresh()
            }, lp(WRAP, dp(40)))
        }
        container.addView(epgBtns)

        val scroll = ScrollView(this).apply { addView(container) }
        dlg = AlertDialog.Builder(this)
            .setTitle("Playlist & TV Guide (EPG)")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save & Load") { _, _ ->
                val newM3u = m3uField.text.toString().trim()
                val newEpg = epgField.text.toString().trim()
                if (newM3u.startsWith("http://") || newM3u.startsWith("https://")) {
                    prefs.edit().putString("iptv_playlist_url", newM3u).apply()
                    loadPlaylist(newM3u, refreshIfLive)
                }
                if (newEpg.startsWith("http://") || newEpg.startsWith("https://")) {
                    prefs.edit().putString("iptv_epg_url", newEpg).apply()
                    loadEpgUrl(newEpg, refreshIfLive)
                } else if (newEpg.isEmpty() && savedEpgUrl.startsWith("http")) {
                    liveEpgGuide = XmltvEpg.Guide.EMPTY
                    liveEpgStatus = null
                    liveEpgLoadedFrom = null
                    prefs.edit().remove("iptv_epg_url").apply()
                }
                refresh()
            }
            .create()
        dlg.show()
    }

    private fun openChannelEpgDialog(ch: Channel, nowMs: Long, onWatch: () -> Unit) {
        val progs = liveEpgGuide.upcoming(ch.tvgId, ch.tvgName, ch.name, nowMs, 20)
        val col = vbox().apply { setPadding(dp(18), dp(10), dp(18), dp(10)) }
        if (progs.isEmpty()) {
            col.addView(text("No XMLTV schedule entries matched ${ch.name}.", 14f, mutedColor(), tfRegular))
        } else {
            for (p in progs) {
                val airing = p.isAiringAt(nowMs)
                val row = vbox().apply {
                    background = rounded(if (airing) withAlpha(accentColor(), 32) else surfaceColor(), 12, outlineColor(), 1)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    val hdr = XmltvEpg.formatTimeRange(p) +
                        (if (airing) " · ON NOW (${p.progressPercent(nowMs)}%)" else "") +
                        (if (p.category.isNotBlank()) " · ${p.category}" else "")
                    addView(text(hdr, 11.5f, if (airing) accentColor() else mutedColor(), tfBold))
                    val fullTitle = if (p.subTitle.isNotBlank()) "${p.title} — ${p.subTitle}" else p.title
                    addView(text(fullTitle, 14.5f, textColor(), tfBold).apply { setPadding(0, dp(2), 0, 0) })
                    if (p.desc.isNotBlank()) {
                        addView(text(p.desc, 12.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(4), 0, 0) })
                    }
                }
                col.addView(row, lp(MATCH, WRAP) { bottomMargin = dp(8) })
            }
        }
        AlertDialog.Builder(this)
            .setTitle("${ch.name} — Schedule")
            .setView(ScrollView(this).apply { addView(col) })
            .setNegativeButton("Close", null)
            .setPositiveButton("Watch Live") { _, _ -> onWatch() }
            .show()
    }

    private fun httpGet(url: String, maxBytes: Int = 4 * 1024 * 1024): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, */*")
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
        val attrRe = Regex("""([a-zA-Z0-9-]+)="([^"]*)"""")
        var pendingName: String? = null
        var pendingGroup = ""
        var pendingTvgId: String? = null
        var pendingTvgName: String? = null
        var pendingLogo: String? = null
        var pendingUa: String? = null
        var pendingRef: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = HashMap<String, String>()
                    var quoted = false
                    var commaIdx = -1
                    for (i in line.indices) {
                        val c = line[i]
                        if (c == '"') quoted = !quoted
                        else if (c == ',' && !quoted) { commaIdx = i; break }
                    }
                    val head = if (commaIdx >= 0) line.substring(0, commaIdx) else line
                    for (m in attrRe.findAll(head)) attrs[m.groupValues[1].lowercase(Locale.ROOT)] = m.groupValues[2]
                    pendingName = (if (commaIdx >= 0) line.substring(commaIdx + 1).trim() else "").ifEmpty {
                        attrs["tvg-name"]?.trim().orEmpty().ifEmpty { "Channel" }
                    }
                    pendingGroup = attrs["group-title"]?.substringBefore(';')?.trim().orEmpty()
                    pendingTvgId = attrs["tvg-id"]?.trim()?.ifEmpty { null }
                    pendingTvgName = attrs["tvg-name"]?.trim()?.ifEmpty { null }
                    pendingLogo = attrs["tvg-logo"]?.trim()?.takeIf { it.startsWith("https://") }
                    pendingUa = attrs["http-user-agent"]?.trim()?.ifEmpty { null }
                    pendingRef = attrs["http-referrer"]?.trim()?.ifEmpty { null }
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substring("#EXTVLCOPT:".length)
                    when {
                        opt.startsWith("http-user-agent=", ignoreCase = true) -> pendingUa = opt.substringAfter('=').trim().ifEmpty { null }
                        opt.startsWith("http-referrer=", ignoreCase = true) -> pendingRef = opt.substringAfter('=').trim().ifEmpty { null }
                    }
                }
                line.isEmpty() || line.startsWith("#") -> Unit
                line.startsWith("http://") || line.startsWith("https://") -> {
                    out += Channel(
                        name = pendingName ?: line.substringAfterLast('/'),
                        group = pendingGroup,
                        url = line,
                        tvgId = pendingTvgId,
                        tvgName = pendingTvgName,
                        logo = pendingLogo,
                        userAgent = pendingUa,
                        referrer = pendingRef
                    )
                    pendingName = null
                    pendingGroup = ""
                    pendingTvgId = null
                    pendingTvgName = null
                    pendingLogo = null
                    pendingUa = null
                    pendingRef = null
                    if (out.size >= M3U_MAX_CHANNELS) return out
                }
            }
        }
        return out
    }

    private fun maybeAutoLoadM3uEpg(m3uText: String, onDone: () -> Unit) {
        if (!liveEpgGuide.isEmpty || liveEpgStatus != null) return
        if (prefs.getString("iptv_epg_url", "").orEmpty().isNotBlank()) return
        val firstUrl = XmltvEpg.extractM3uEpgUrls(m3uText).firstOrNull() ?: return
        loadEpgUrl(firstUrl, onDone)
    }

    private fun loadLocalM3uText(text: String, name: String, onEpgDone: () -> Unit = {}) {
        val parsed = parseM3u(text)
        playlistChannels = parsed
        playlistLoadedFrom = "local:m3u"
        playlistStatus = if (parsed.isEmpty()) "No channels found in $name." else "${parsed.size} channels from $name"
        if (parsed.size >= M3U_MAX_CHANNELS) {
            playlistStatus = playlistStatus.orEmpty() + " (playlist truncated to the first $M3U_MAX_CHANNELS)"
            toast("Playlist has more than $M3U_MAX_CHANNELS channels; only the first $M3U_MAX_CHANNELS were loaded.")
        }
        maybeAutoLoadM3uEpg(text, onEpgDone)
        syncTvHomeChannels()
    }

    private fun loadPlaylist(url: String, onDone: () -> Unit) {
        playlistStatus = "Loading playlist…"
        executor.execute {
            val result = runCatching {
                val text = httpGet(url, 12 * 1024 * 1024)
                text to parseM3u(text)
            }
            mainHandler.post {
                result.onSuccess { (rawText, parsed) ->
                    playlistChannels = parsed
                    playlistLoadedFrom = url
                    playlistStatus = if (parsed.isEmpty()) "No channels found in that playlist." else "${parsed.size} channels loaded"
                    if (parsed.size >= M3U_MAX_CHANNELS) {
                        playlistStatus = playlistStatus.orEmpty() + " (playlist truncated to the first $M3U_MAX_CHANNELS)"
                        toast("Playlist has more than $M3U_MAX_CHANNELS channels; only the first $M3U_MAX_CHANNELS were loaded.")
                    }
                    maybeAutoLoadM3uEpg(rawText, onDone)
                    syncTvHomeChannels()
                }.onFailure {
                    playlistChannels = emptyList()
                    playlistLoadedFrom = url
                    playlistStatus = "Couldn't load playlist: ${it.message}"
                }
                if (pendingLiveTune != null && !isDestroyed) tryTunePendingLiveChannel()
                pendingLiveTune = null
                onDone()
            }
        }
    }

    private fun loadEpgUrl(url: String, onDone: () -> Unit) {
        liveEpgStatus = "Loading EPG…"
        liveEpgLoadedFrom = url
        runOfficial {
            val res = runCatching { XmltvEpg.fetchUrl(url, USER_AGENT) }
            mainHandler.post {
                res.onSuccess { guide ->
                    liveEpgGuide = guide
                    liveEpgStatus = if (guide.isEmpty) "EPG loaded (no programmes)" else "EPG: ${guide.channelCount} ch"
                }.onFailure {
                    liveEpgGuide = XmltvEpg.Guide.EMPTY
                    liveEpgStatus = "EPG failed: ${it.message}"
                }
                onDone()
            }
        }
    }

    private fun loadLocalEpgFile(file: java.io.File, name: String, onDone: () -> Unit) {
        liveEpgStatus = "Loading $name…"
        liveEpgLoadedFrom = "local:epg"
        runOfficial {
            val res = runCatching { XmltvEpg.parseFile(file) }
            mainHandler.post {
                res.onSuccess { guide ->
                    liveEpgGuide = guide
                    liveEpgStatus = if (guide.isEmpty) "No programmes in $name" else "EPG: ${guide.channelCount} ch ($name)"
                }.onFailure {
                    liveEpgGuide = XmltvEpg.Guide.EMPTY
                    liveEpgStatus = "Couldn't read $name: ${it.message}"
                }
                onDone()
            }
        }
    }

    /**
     * Queries every user-installed Stremio-protocol add-on IN PARALLEL: GET {base}/stream/{type}/{id}.json, where [type] is
     * "movie" with id "tt…" or "series" with id "tt…:season:episode". Delivers streams incrementally via [onAddonBatch] so
     * fast add-ons like Torrentio appear immediately without waiting for slow or catalog-only add-ons.
     */
    private fun fetchAddonStreams(
        type: String,
        id: String,
        onAddonBatch: (List<AddonStream>) -> Unit = {},
        onDone: (List<AddonStream>, List<String>) -> Unit
    ) {
        val manifests = customAddonUrls.toList()
        val cacheKey = type + "|" + id + "|" + manifests.sorted().joinToString(",")
        streamCache[cacheKey]?.let { (fetchedAt, cachedResults, cachedErrors) ->
            if (System.currentTimeMillis() - fetchedAt < STREAM_CACHE_MS) {
                if (cachedResults.isNotEmpty()) onAddonBatch(cachedResults)
                onDone(cachedResults, cachedErrors)
                return
            }
        }
        if (manifests.isEmpty()) {
            onDone(emptyList(), emptyList())
            return
        }
        val allResults = java.util.Collections.synchronizedList(ArrayList<AddonStream>())
        val allErrors = java.util.Collections.synchronizedList(ArrayList<String>())
        val remaining = java.util.concurrent.atomic.AtomicInteger(manifests.size)

        for (manifest in manifests) {
            try {
                executor.execute {
                    val batch = ArrayList<AddonStream>()
                    var errMsg: String? = null
                    val normManifest = AddonMarketplace.normalizeManifestUrl(manifest) ?: manifest
                    val cleanNoQuery = normManifest.substringBefore('?').substringBefore('#').trimEnd('/')
                    val base = if (cleanNoQuery.endsWith("/manifest.json", ignoreCase = true)) {
                        cleanNoQuery.dropLast("/manifest.json".length)
                    } else cleanNoQuery
                    val host = runCatching { Uri.parse(normManifest).host }.getOrNull() ?: "add-on"
                    val isTorrentio = host.lowercase(Locale.ROOT).contains("torrentio")
                    // Skip confirmed catalog-only add-ons (like Stremboxd) so they never waste time or emit 404 errors.
                    if (!isTorrentio && addonProvidesStreamsCache[manifest] == false) {
                        if (remaining.decrementAndGet() == 0) {
                            mainHandler.post {
                                if (isDestroyed) return@post
                                val snapRes = synchronized(allResults) { allResults.toList() }
                                val snapErr = synchronized(allErrors) { allErrors.toList() }
                                if (snapErr.isEmpty()) streamCache[cacheKey] = Triple(System.currentTimeMillis(), snapRes, snapErr)
                                onDone(snapRes, snapErr)
                            }
                        }
                        return@execute
                    }
                    // First time we see this add-on: read its manifest name so all its streams form one source group.
                    if (!isTorrentio && addonNameCache[normManifest].isNullOrBlank()) {
                        runCatching {
                            rememberAddonName(normManifest, JSONObject(httpGet(normManifest, 512 * 1024)).optString("name"))
                        }
                    }
                    runCatching {
                        val json = JSONObject(httpGet("$base/stream/$type/${Uri.encode(id, ":")}.json"))
                        addonProvidesStreamsCache[manifest] = true
                        val arr = json.optJSONArray("streams") ?: return@runCatching
                        for (i in 0 until minOf(arr.length(), 200)) {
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
                            val rawTitle = o.optString("title").takeIf { it.isNotBlank() && it != "null" }
                                ?: o.optString("description").takeIf { it.isNotBlank() && it != "null" }
                                ?: ""
                            val sourceName = canonicalAddonSourceName(normManifest, o.optString("name").lineSequence().firstOrNull())
                            batch += AddonStream(sourceName, o.optString("name"), rawTitle,
                                url, hash?.lowercase(), fileIdx, trackers)
                        }
                    }.onFailure { ex ->
                        val msg = ex.message.orEmpty()
                        // Catalog-only Stremio add-ons return HTTP 404/400/405 for /stream/...; remember and ignore quietly.
                        if (!isTorrentio && (msg.contains("HTTP 404") || msg.contains("HTTP 400") || msg.contains("HTTP 405"))) {
                            addonProvidesStreamsCache[manifest] = false
                        } else {
                            errMsg = "${canonicalAddonSourceName(normManifest)} ($msg)"
                        }
                    }
                    if (batch.isNotEmpty()) allResults.addAll(batch)
                    errMsg?.let { allErrors.add(it) }
                    val doneNow = remaining.decrementAndGet() == 0
                    mainHandler.post {
                        if (isDestroyed) return@post
                        if (batch.isNotEmpty()) onAddonBatch(batch)
                        if (doneNow) {
                            val snapRes = synchronized(allResults) { allResults.toList() }
                            val snapErr = synchronized(allErrors) { allErrors.toList() }
                            if (snapErr.isEmpty()) streamCache[cacheKey] = Triple(System.currentTimeMillis(), snapRes, snapErr)
                            onDone(snapRes, snapErr)
                        }
                    }
                }
            } catch (e: RejectedExecutionException) {
                if (remaining.decrementAndGet() == 0) {
                    mainHandler.post {
                        if (isDestroyed) return@post
                        val snapRes = synchronized(allResults) { allResults.toList() }
                        val snapErr = synchronized(allErrors) { allErrors.toList() }
                        onDone(snapRes, snapErr)
                    }
                }
            }
        }
    }

    // endregion

    // region stream fallback
    /** One playable row of the open details page's source list (add-on, torrent, CloudStream, Kodi; never YouTube). */
    private class FallbackStream(
        val key: String,
        val provider: String,
        val card: View,
        /** Starts the row; Kodi rows call [onFailed] when resolving fails before a player opens. */
        val play: (onFailed: () -> Unit) -> Unit
    )
    /** Rows of the current source list, the episode they are for ([fallbackKeyOf]), and what already failed for it. */
    private var fallbackStreams: MutableList<FallbackStream> = ArrayList()
    private var fallbackFor: String? = null
    private val failedStreamKeys = HashSet<String>()
    /** Key of the row being started; consumed by the next [openPlayer] (null for every other player). */
    private var pendingStreamKey: String? = null

    private fun fallbackKeyOf(item: ShowItem): String = "${item.id}|${item.epCode.orEmpty()}"

    /** Starts [s], remembering which row is playing so a load failure can move on to the next one. */
    private fun startFallbackStream(s: FallbackStream, onFailed: () -> Unit = {}) {
        pendingStreamKey = s.key
        s.play(onFailed)
    }

    /**
     * A stream failed to load: starts the next row of the same list (same add-on first, shown rows before filtered
     * ones), at most 4 per episode. Returns false when there is none, so the caller shows the error as before.
     */
    private fun playNextStreamAfterFailure(failedKey: String, onGiveUp: () -> Unit): Boolean {
        failedStreamKeys.add(failedKey)
        if (failedStreamKeys.size > 4) return false
        val provider = fallbackStreams.firstOrNull { it.key == failedKey }?.provider
        val candidates = fallbackStreams.filter { it.key !in failedStreamKeys }
            .sortedWith(compareBy<FallbackStream>({ if (it.card.visibility == View.GONE) 1 else 0 },
                { (it.card.parent as? ViewGroup)?.indexOfChild(it.card)?.takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }))
        val next = candidates.firstOrNull { provider != null && it.provider == provider } ?: candidates.firstOrNull() ?: return false
        toast(AppI18n.t("That source didn't play — trying another…"))
        val failingPlayer = mpvPlayer
        mainHandler.post {
            // The user may have left the failing player meanwhile: don't start anything then.
            if (isDestroyed || isFinishing || mpvPlayer !== failingPlayer) return@post
            startFallbackStream(next) { if (!playNextStreamAfterFailure(next.key, onGiveUp)) onGiveUp() }
        }
        return true
    }
    // endregion

    /** This profile's saved position for [item]'s episode (or movie), or 0 when there's nothing worth resuming. */
    private fun savedResumeMs(item: ShowItem): Long {
        val ep = parseEp(item.epCode)
        val rec = watchRecords.firstOrNull { it.id == item.id && it.season == (ep?.first ?: 0) && it.episode == (ep?.second ?: 0) }
            ?: return 0L
        if (rec.positionMs < 10_000L) return 0L
        if (rec.durationMs > 0L && rec.positionMs >= rec.durationMs * 95 / 100) return 0L
        return rec.positionMs
    }

    /** Plays a built-in sample's direct stream (resuming saved progress); other titles open details instead. */
    private fun openPlayerOverlay(item: ShowItem, onExit: () -> Unit = { renderShell() }) {
        val url = item.streamUrl
        if (url == null) {
            openDetailsView(item)
            return
        }
        val resumeMs = watchRecords.firstOrNull { it.id == item.id }?.positionMs ?: 0L
        openPlayer(item.title, shortEp(item.epCode), url, item, onExit = onExit, startPositionMs = resumeMs)
    }

    /** One choice in the player's side sheet (tracks, speed, fit, sync). */
    private class SheetRow(
        val label: String,
        val detail: String? = null,
        val selected: Boolean = false,
        /** Re-render the sheet instead of closing it after the click (stepper rows). */
        val keepOpen: Boolean = false,
        val onClick: () -> Unit
    )

    /**
     * Playback through embedded libmpv ([MpvPlayer]) with CosmiStream's own controls: seek bar, ±10 s,
     * audio / subtitle / video track picker, speed, fit, A/V-sub sync, torrent peer-health panel, plus
     * intro-skip (sample segments or mpv chapters) and next-episode overlays driven by the playback position.
     */
    private data class LiveChannelEntry(
        val name: String,
        val group: String,
        val url: String,
        val extras: StreamExtras? = null
    )

    private fun openPlayer(
        title: String,
        subtitle: String?,
        url: String?,
        item: ShowItem?,
        torrent: AddonStream? = null,
        startPositionMs: Long = 0L,
        jellyfin: JfPlayback? = null,
        /** Saves the resume position of a local file / download (called once when the player closes). */
        onProgress: ((Long, Long) -> Unit)? = null,
        /** Official sources: per-stream User-Agent / Referer, YouTube's separate audio, subtitles (StreamExtras.kt). */
        extras: StreamExtras? = null,
        /** Optional Live TV channel list for in-player Prev / Next / Channel Guide zapping. */
        liveChannels: List<LiveChannelEntry>? = null,
        liveIndex: Int = -1,
        /**
         * Dolby Vision / HDR10+ engine already chosen for this stream ("exo", "builtin", "justplayer"); null reads
         * Settings → Playback → "Dolby Vision & HDR10+ player" (and asks first when that is "ask").
         */
        dvEngine: String? = null,
        onExit: () -> Unit
    ) {
        // Dolby Vision / HDR10+ streams (by name): pick the engine before anything loads (torrents haven't started).
        val streamText = listOfNotNull(pendingStreamText, title, subtitle, torrent?.name, torrent?.title, url).joinToString(" ")
        val isDvStream = liveChannels == null && isDolbyVisionOrHdr10Plus(streamText)
        val dvMode = dvEngine ?: if (isDvStream) prefs.getString("dv_player", "exo") ?: "exo" else "builtin"
        if (isDvStream && dvMode == "ask") {
            val keptText = pendingStreamText
            val keptKey = pendingStreamKey
            askDolbyVisionEngine(onCancel = {
                pendingStreamText = null
                pendingStreamKey = null
            }) { choice ->
                pendingStreamText = keptText
                pendingStreamKey = keptKey
                openPlayer(title, subtitle, url, item, torrent, startPositionMs, jellyfin, onProgress, extras,
                    liveChannels, liveIndex, dvEngine = choice, onExit = onExit)
            }
            return
        }
        pendingStreamText = null
        val useExoEngine = isDvStream && dvMode == "exo"
        resetTransientState()
        rerender = { }

        // The listener is created before the views it drives; these are filled in below.
        var onState: () -> Unit = {}
        var onTracks: () -> Unit = {}
        var onChapters: () -> Unit = {}
        var onPlayerError: (String, Int) -> Unit = { _, _ -> }
        val player = try {
            MpvPlayer(this, object : MpvPlayer.Listener {
                override fun onStateChanged() = onState()
                override fun onTracksChanged() = onTracks()
                override fun onChaptersChanged() = onChapters()
                override fun onError(message: String, httpStatus: Int) = onPlayerError(message, httpStatus)
            }, preferExo = useExoEngine)
        } catch (t: Throwable) {
            // Missing native library for this ABI, or mpv failed to initialise.
            Toast.makeText(this, "Player unavailable: ${t.message ?: t.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            onExit()
            return
        }
        mpvPlayer = player
        var currentUrl = url.orEmpty()
        /** The URL the player actually opened (torrents: the loopback URL once ready), for cast / share / external. */
        var castableUrl: String? = url
        // `extras` is shadowed by the PlayerExtras helper further down.
        val streamExtras = extras
        // Add-on / torrent / CloudStream / Kodi streams of a catalog title: resume this profile's saved position
        // for that episode (callers with their own position — samples, Jellyfin, local files — pass it explicitly).
        var resumeMs = if (startPositionMs <= 0L && item != null && jellyfin == null && onProgress == null && liveChannels == null &&
            !item.isSample) savedResumeMs(item) else startPositionMs
        // The source-list row this player was started from (stream fallback), only for that title / episode.
        val fallbackKey = pendingStreamKey?.takeIf { item != null && jellyfin == null && fallbackFor == fallbackKeyOf(item) }
        pendingStreamKey = null
        /** Set once the file has loaded: later failures are mid-playback drops, not a source that doesn't play. */
        var streamEverLoaded = false
        var lastProgressSaveAt = android.os.SystemClock.elapsedRealtime()
        // Jellyfin: the token travels in HTTP headers (never in the URL), and external subtitles are added per file.
        var jfStarted = false
        var jfLastReportAt = 0L
        var jfLastPos = -1L
        var jfLastPaused = false
        var jfLastTickAt = 0L
        if (jellyfin != null) {
            player.setHttpHeaders(jellyfin.headers)
            player.setExternalSubtitles(jellyfin.subtitles)
        }
        // region official sources: stream extras
        if (extras != null) {
            player.setStreamOptions(extras.userAgent, extras.referrer, extras.audioUrls)
            if (extras.headers.isNotEmpty()) player.setHttpHeaders(extras.headers)
            if (extras.subtitles.isNotEmpty()) player.setExternalSubtitles(extras.subtitles)
        }
        // endregion
        // content:// documents go to mpv as a file descriptor, or (fallback) over the loopback server.
        var localViaHttp = false
        fun playable(u: String): String = LocalMedia.mpvUrl(this, u, localViaHttp) ?: u
        if (url != null) player.load(playable(url), resumeMs)
        if (jellyfin != null) {
            // Runs once from releasePlayer() (after a final poll): tell the server where playback stopped, and end
            // this device's transcode so the server stops encoding.
            progressRecorder = {
                val jf = jellyfin
                val pos = if (player.fileLoaded) player.positionMs else jfLastPos.coerceAtLeast(0L)
                val started = jfStarted
                val msid = jf.mediaSourceId
                val psid = jf.playSessionId
                val transcodeSession = psid.takeIf { jf.transcoding }
                if (started || transcodeSession != null) {
                    jfPendingReport = jfReport {
                        if (started) jf.client.reportStopped(jf.itemId, msid, psid, pos)
                        if (transcodeSession != null) jf.client.stopTranscoding(transcodeSession)
                    }
                }
                if (started) jfHomeStale = true
            }
        } else if (onProgress != null) {
            progressRecorder = { if (player.durationMs > 0L) onProgress(player.positionMs, player.durationMs) }
        } else if (item != null) {
            progressRecorder = { recordProgress(item, player.positionMs, player.durationMs) }
        }

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val white = Color.WHITE
        val dim = withAlpha(Color.WHITE, 190)
        val dimBg = Color.argb(165, 6, 7, 10)
        val stage = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            // Focus sink while the controls are hidden (keys are handled in playerKeyHandler).
            isFocusable = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        stage.addView(player.view, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        val touchLayer = View(this)
        stage.addView(touchLayer, FrameLayout.LayoutParams(MATCH, MATCH))

        val spinner = CosmicMiniSpinner(this, accentColor()).apply {
            visibility = View.GONE
        }
        stage.addView(spinner, FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))

        // region top bar
        val tvPlayerPad = dp(if (isAndroidTv()) 32 else 20)
        val topBar = hbox().apply {
            setPadding(tvPlayerPad, dp(if (isAndroidTv()) 22 else 16), tvPlayerPad, dp(34))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(200, 0, 0, 0), Color.TRANSPARENT))
        }
        val back = FrameLayout(this).apply {
            background = interactiveBg(dimBg, 999)
            addView(icon(R.drawable.ic_back, 22, white), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            contentDescription = "Back"
        }
        clickable(back) { onExit() }
        topBar.addView(back, lp(dp(44), dp(44)))
        val titleCol = vbox().apply { setPadding(dp(14), 0, 0, 0) }
        titleCol.addView(text(title, 18.5f, white, tfBold).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        subtitle?.let { titleCol.addView(text(it, 13f, dim, tfMedium).apply { setPadding(0, dp(2), 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }) }
        topBar.addView(titleCol, lp(0, WRAP) { weight = 1f })
        // Live TV jump-to-live pill: shown for live streams; tap to return to live edge after pause/rewind.
        val liveBadge = text("● LIVE", 11.5f, Color.WHITE, tfBold).apply {
            letterSpacing = 0.05f
            background = interactiveBg(accentColor(), 999)
            setPadding(dp(11), dp(5), dp(11), dp(5))
            visibility = if (liveChannels != null) View.VISIBLE else View.GONE
            contentDescription = "Jump to live"
        }
        clickable(liveBadge) {
            player.jumpToLive()
            Toast.makeText(this, "Back to Live", Toast.LENGTH_SHORT).show()
        }
        topBar.addView(liveBadge, lp(WRAP, WRAP) { marginStart = dp(8) })
        // Watch Together room badge: shown when connected to a Syncplay room.
        val wtBadge = text("", 11f, Color.parseColor("#38C98E"), tfBold).apply {
            letterSpacing = 0.04f
            background = rounded(Color.argb(185, 6, 7, 10), 999)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            visibility = View.GONE
        }
        topBar.addView(wtBadge, lp(WRAP, WRAP) { marginStart = dp(8) })
        // Engine badge: "VLC" when libVLC stepped in for libmpv, "EXOPLAYER" for the Dolby Vision / HDR10+ engine.
        val vlcBadge = text(if (player.usingExo) "EXOPLAYER" else "VLC", 11f, white, tfBold).apply {
            letterSpacing = 0.08f
            background = rounded(Color.argb(185, 6, 7, 10), 999)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            visibility = if (player.usingVlc || player.usingExo) View.VISIBLE else View.GONE
        }
        topBar.addView(vlcBadge, lp(WRAP, WRAP) { marginStart = dp(8) })
        // Jellyfin: shows when the server transcodes (fallback or a lower quality).
        val jfBadge = text("TRANSCODING", 11f, onAccentColor(), tfBold).apply {
            letterSpacing = 0.08f
            background = rounded(accentColor(), 999)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            visibility = View.GONE
        }
        topBar.addView(jfBadge, lp(WRAP, WRAP) { marginStart = dp(8) })
        stage.addView(topBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        // endregion

        // region center hero transport
        fun roundButton(res: Int, sizeDp: Int, iconDp: Int, desc: String, mirror: Boolean = false, primary: Boolean = false): FrameLayout =
            FrameLayout(this).apply {
                background = interactiveBg(if (primary) accentColor() else dimBg, 999)
                addView(
                    icon(res, iconDp, if (primary) onAccentColor() else white).apply { if (mirror) scaleX = -1f },
                    FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER)
                )
                contentDescription = desc
                layoutParams = lp(dp(sizeDp), dp(sizeDp))
            }

        val centerTransport = hbox().apply {
            gravity = Gravity.CENTER
        }
        val rewindBtn = roundButton(R.drawable.ic_replay10, 54, 26, "Back 10 seconds")
        val playBtn = roundButton(R.drawable.ic_pause, 72, 36, "Play / pause", primary = true)
        val playIcon = playBtn.getChildAt(0) as ImageView
        val forwardBtn = roundButton(R.drawable.ic_replay10, 54, 26, "Forward 10 seconds", mirror = true)
        centerTransport.addView(rewindBtn)
        centerTransport.addView(playBtn, lp(dp(72), dp(72)) { marginStart = dp(28); marginEnd = dp(28) })
        centerTransport.addView(forwardBtn)
        stage.addView(centerTransport, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        // endregion

        // region bottom controls
        var showRemainingTime = true
        val controls = vbox().apply {
            setPadding(tvPlayerPad, dp(42), tvPlayerPad, dp(if (isAndroidTv()) 24 else 16))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(Color.argb(215, 0, 0, 0), Color.TRANSPARENT))
        }
        val posText = text("0:00", 13f, white, tfBold)
        val durText = text("--:--", 13f, dim, tfBold).apply {
            gravity = Gravity.END
            isClickable = true
            setOnClickListener { showRemainingTime = !showRemainingTime }
        }
        val seekBar = SeekBar(this).apply {
            max = 1
            keyProgressIncrement = SEEK_STEP_MS.toInt()
            progressTintList = ColorStateList.valueOf(accentColor())
            thumbTintList = ColorStateList.valueOf(white)
            secondaryProgressTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 120))
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 56))
            isFocusable = true
            contentDescription = "Seek"
        }
        val seekRow = hbox().apply { setPadding(dp(2), 0, dp(2), dp(10)) }
        seekRow.addView(posText, lp(dp(58), WRAP))
        seekRow.addView(seekBar, lp(0, WRAP) { weight = 1f })
        seekRow.addView(durText, lp(dp(64), WRAP))
        controls.addView(seekRow, lp(MATCH, WRAP))

        fun chip(label: String): LinearLayout = hbox().apply {
            background = interactiveBg(Color.argb(145, 6, 7, 10), 999)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(text(label, 13.5f, white, tfBold))
            isFocusable = true
            isClickable = true
            contentDescription = label
        }

        val actionDock = FrameLayout(this).apply {
            background = rounded(Color.argb(165, 6, 7, 10), 999)
            setPadding(dp(6), dp(5), dp(6), dp(5))
        }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val chipRow = hbox()
        chipScroll.addView(chipRow)
        actionDock.addView(chipScroll, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL))
        val audioChip = chip("Audio")
        val subsChip = chip("Subtitles")
        val videoChip = chip("Video").apply { visibility = View.GONE }
        val speedChip = chip("Speed")
        val fitChip = chip("Fit")
        val syncChip = chip("Sync")
        val wtChip = chip("Watch Together")
        val shareChip = chip("Share & Cast").apply { contentDescription = AppI18n.t("Share, cast or open in another app") }
        val pipChip = chip("PiP").apply {
            visibility = if (canUsePlayerPip()) View.VISIBLE else View.GONE
            contentDescription = AppI18n.t("Picture-in-Picture")
        }
        val hasLiveList = liveChannels != null && liveChannels.size > 1 && liveIndex in liveChannels.indices
        val prevChChip = chip("‹ Prev CH").apply {
            visibility = if (hasLiveList) View.VISIBLE else View.GONE
            contentDescription = "Previous channel"
        }
        val channelsChip = chip("Channels").apply {
            visibility = if (liveChannels != null && liveChannels.isNotEmpty()) View.VISIBLE else View.GONE
            contentDescription = "Browse and switch channels"
        }
        val nextChChip = chip("Next CH ›").apply {
            visibility = if (hasLiveList) View.VISIBLE else View.GONE
            contentDescription = "Next channel"
        }
        val qualityChip = chip("Quality").apply {
            visibility = if (jellyfin != null) View.VISIBLE else View.GONE
            contentDescription = "Streaming quality"
        }
        val peersBars = SignalBarsView(this).apply { activeColor = white }
        val peersChip = hbox().apply {
            background = interactiveBg(Color.argb(145, 6, 7, 10), 999)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(peersBars, lp(dp(18), dp(14)) { marginEnd = dp(8) })
            addView(text("Peers", 13.5f, white, tfBold))
            isFocusable = true
            isClickable = true
            contentDescription = "Torrent health"
            visibility = if (torrent?.infoHash != null) View.VISIBLE else View.GONE
        }
        for ((idx, c) in listOf(prevChChip, channelsChip, nextChChip, peersChip, audioChip, subsChip, videoChip, qualityChip, shareChip, pipChip, wtChip, speedChip, fitChip, syncChip).withIndex()) {
            chipRow.addView(c, lp(WRAP, WRAP) { if (idx > 0) marginStart = dp(6) })
        }

        fun zapToChannel(targetIndex: Int) {
            val chs = liveChannels ?: return
            if (chs.isEmpty()) return
            val wrapped = ((targetIndex % chs.size) + chs.size) % chs.size
            val ch = chs[wrapped]
            Toast.makeText(this, "${wrapped + 1}/${chs.size} · ${ch.name}", Toast.LENGTH_SHORT).show()
            releasePlayer()
            openPlayer(ch.name, ch.group, ch.url, null, extras = ch.extras, liveChannels = chs, liveIndex = wrapped, onExit = onExit)
        }

        fun openChannelsPicker() {
            val chs = liveChannels ?: return
            if (chs.isEmpty()) return
            val labels = chs.mapIndexed { i, c ->
                val mark = if (i == liveIndex) "● " else ""
                val grp = c.group.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                "$mark${i + 1}. ${c.name}$grp"
            }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Live TV Channels (${chs.size})")
                .setItems(labels) { dlg, which ->
                    dlg.dismiss()
                    if (which != liveIndex) zapToChannel(which)
                }
                .setNegativeButton("Close", null)
                .show()
        }

        clickable(prevChChip) { zapToChannel(liveIndex - 1) }
        clickable(nextChChip) { zapToChannel(liveIndex + 1) }
        clickable(channelsChip) { openChannelsPicker() }
        val dockWrap = hbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        dockWrap.addView(actionDock, lp(WRAP, WRAP))
        controls.addView(dockWrap, lp(MATCH, WRAP))
        stage.addView(controls, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        // endregion

        // region torrent health panel
        var healthPinned = false
        var lastTorrentStatus: TorrentStreamer.Status? = null
        val health = vbox().apply {
            background = rounded(Color.argb(215, 6, 7, 10), 20)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            visibility = View.GONE
        }
        val healthHead = hbox()
        val healthBars = SignalBarsView(this)
        healthHead.addView(healthBars, lp(dp(28), dp(22)) { marginEnd = dp(12) })
        val healthHeadText = vbox()
        val healthTitle = text("Connecting…", 16f, white, tfBold)
        healthHeadText.addView(healthTitle)
        healthHeadText.addView(text("PEER STRENGTH", 11f, withAlpha(Color.WHITE, 150), tfBold).apply { letterSpacing = 0.1f; setPadding(0, dp(3), 0, 0) })
        healthHead.addView(healthHeadText, lp(0, WRAP) { weight = 1f })
        health.addView(healthHead)
        val healthBody = text("", 13.5f, dim, tfMedium).apply { setLineSpacing(dp(4).toFloat(), 1f); setPadding(0, dp(10), 0, 0) }
        health.addView(healthBody)
        stage.addView(health, FrameLayout.LayoutParams(dp(290), WRAP, Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(78), dp(16), 0)
        })

        fun strengthWord(bars: Int) = when (bars) {
            0 -> "No peers"
            1 -> "Weak"
            2 -> "Fair"
            3 -> "Good"
            else -> "Excellent"
        }
        fun strengthColor(bars: Int) = when (bars) {
            0, 1 -> Color.parseColor("#FF6B6B")
            2 -> Color.parseColor("#FFC857")
            else -> Color.parseColor("#4CD97B")
        }

        fun refreshHealth() {
            val st = lastTorrentStatus ?: return
            val bars = st.signalBars
            healthBars.bars = bars
            healthBars.activeColor = strengthColor(bars)
            peersBars.bars = bars
            peersBars.activeColor = strengthColor(bars)
            healthTitle.text = "${strengthWord(bars)} · ${st.stage.removeSuffix("…")}"
            val lines = ArrayList<String>()
            lines += "Connected: ${st.peers} peers · ${st.seeds} seeds"
            if (st.swarmSeeds >= 0) lines += "Swarm: ${st.swarmSeeds} seeds · ${(st.swarmPeers - st.swarmSeeds).coerceAtLeast(0)} leechers"
            lines += "↓ ${formatRate(st.downloadBytesPerSec)}   ↑ ${formatRate(st.uploadBytesPerSec)}"
            if (st.totalBytes > 0L) {
                lines += "Downloaded ${st.progressPercent}% (${formatBytes(st.downloadedBytes)} of ${formatBytes(st.totalBytes)})"
            }
            if (st.availability >= 0f) {
                lines += "Availability " + String.format(java.util.Locale.US, "%.2f", st.availability) +
                    if (st.availability < 1f) " (incomplete swarm)" else ""
            }
            if (player.fileLoaded && player.bufferedToMs > player.positionMs) {
                lines += "Buffered ahead ${(player.bufferedToMs - player.positionMs) / 1000}s"
            }
            healthBody.text = lines.joinToString("\n")
        }
        // endregion

        // region error overlay
        val errorBox = vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Color.argb(220, 6, 7, 10), 20)
            setPadding(dp(24), dp(20), dp(24), dp(20))
            visibility = View.GONE
        }
        val errorText = text("", 15f, white, tfMedium).apply { gravity = Gravity.CENTER }
        errorBox.addView(text("Can't play this stream", 18f, white, tfBold).apply { setPadding(0, 0, 0, dp(8)) })
        errorBox.addView(errorText)
        // Re-runs the whole torrent attempt (metadata, engine, local server); set below for torrent streams.
        var startTorrent: (() -> Unit)? = null
        val retryPill = pill("Retry", primary = true) {
            errorBox.visibility = View.GONE
            if (player.positionMs > 0L) resumeMs = player.positionMs
            val restartTorrent = startTorrent
            if (restartTorrent != null) {
                restartTorrent()
            } else if (jellyfin != null) {
                player.load(jellyfin.url, resumeMs)
            } else if (url != null) {
                player.load(playable(url), resumeMs)
            }
        }
        errorBox.addView(retryPill, lp(WRAP, WRAP) { topMargin = dp(16) })
        // endregion

        // region side sheet (tracks, speed, fit, sync)
        val sheet = vbox().apply {
            background = rounded(Color.argb(232, 6, 7, 10), 20)
            setPadding(dp(10), dp(16), dp(10), dp(12))
            visibility = View.GONE
            isClickable = true // don't let taps fall through to the touch layer
        }
        val sheetTitle = text("", 13f, withAlpha(Color.WHITE, 160), tfBold).apply {
            letterSpacing = 0.1f
            setPadding(dp(12), 0, dp(12), dp(10))
        }
        sheet.addView(sheetTitle)
        val sheetScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val sheetList = vbox()
        sheetScroll.addView(sheetList)
        sheet.addView(sheetScroll, lp(MATCH, WRAP))
        stage.addView(sheet, FrameLayout.LayoutParams(dp(340), WRAP, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            setMargins(dp(16), dp(16), dp(16), dp(16))
        })
        var sheetOpener: View? = null
        var sheetRows: () -> List<SheetRow> = { emptyList() }
        // endregion

        // region visibility & interaction
        var controlsVisible = true
        fun hideNow() {
            controlsVisible = false
            for (v in listOf(controls, topBar, centerTransport)) {
                v.animate().cancel()
                v.animate().alpha(0f).setDuration(160L).withEndAction {
                    if (!controlsVisible) v.visibility = View.GONE
                }.start()
            }
            stage.requestFocus()
        }
        val hideRunnable = Runnable {
            if (mpvPlayer === player && sheet.visibility != View.VISIBLE && !player.paused) hideNow()
        }
        playerHideRunnable = hideRunnable
        fun showControls(focus: View?) {
            if (inPipMode()) return // the PiP window shows the video only
            val wasHidden = !controlsVisible
            controlsVisible = true
            for (v in listOf(controls, topBar, centerTransport)) {
                v.animate().cancel()
                if (v.visibility != View.VISIBLE) {
                    v.alpha = 0f
                    v.visibility = View.VISIBLE
                }
                v.animate().alpha(1f).setDuration(160L).start()
            }
            if (focus != null) focus.requestFocus() else if (wasHidden) playBtn.requestFocus()
            mainHandler.removeCallbacks(hideRunnable)
            mainHandler.postDelayed(hideRunnable, CONTROLS_HIDE_MS)
        }

        fun closeSheet() {
            sheet.visibility = View.GONE
            val opener = sheetOpener
            sheetOpener = null
            showControls(opener)
        }

        fun renderSheet(focusIndex: Int) {
            sheetList.removeAllViews()
            val rows = sheetRows()
            var focusView: View? = null
            rows.forEachIndexed { i, row ->
                val v = hbox().apply {
                    background = interactiveBg(Color.TRANSPARENT, 12)
                    setPadding(dp(12), dp(11), dp(12), dp(11))
                    isFocusable = true
                    isClickable = true
                }
                v.addView(icon(R.drawable.ic_check, 20, accentColor()).apply {
                    visibility = if (row.selected) View.VISIBLE else View.INVISIBLE
                }, lp(dp(20), dp(20)) { marginEnd = dp(12) })
                val col = vbox()
                col.addView(text(row.label, 15f, white, if (row.selected) tfBold else tfMedium).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                row.detail?.takeIf { it.isNotBlank() }?.let {
                    col.addView(text(it, 12.5f, withAlpha(Color.WHITE, 150), tfRegular).apply { setPadding(0, dp(3), 0, 0); maxLines = 2 })
                }
                v.addView(col, lp(0, WRAP) { weight = 1f })
                v.setOnClickListener {
                    row.onClick()
                    if (row.keepOpen) renderSheet(i) else closeSheet()
                }
                sheetList.addView(v, lp(MATCH, WRAP))
                if (i == focusIndex || (focusIndex < 0 && row.selected) || focusView == null && i == 0) focusView = v
            }
            if (rows.isEmpty()) sheetList.addView(text("Nothing to choose here.", 14f, dim, tfMedium).apply { setPadding(dp(12), dp(8), dp(12), dp(8)) })
            sheet.post { focusView?.requestFocus() }
        }

        fun openSheet(title: String, opener: View, rows: () -> List<SheetRow>) {
            sheetTitle.text = title.uppercase()
            sheetOpener = opener
            sheetRows = rows
            mainHandler.removeCallbacks(hideRunnable)
            sheet.visibility = View.VISIBLE
            renderSheet(-1)
        }

        fun trackRows(type: String, allowOff: Boolean): List<SheetRow> {
            val list = player.tracks.filter { it.type == type }
            val rows = ArrayList<SheetRow>()
            if (allowOff) rows += SheetRow("Off", selected = list.none { it.selected }) { player.selectTrack(type, null) }
            list.forEach { t -> rows += SheetRow(t.label(), t.detail(), t.selected) { player.selectTrack(type, t.id) } }
            return rows
        }

        fun signed(ms: Long) = (if (ms > 0) "+" else if (ms < 0) "−" else "") + String.format(java.util.Locale.US, "%.2f s", kotlin.math.abs(ms) / 1000.0)

        clickable(audioChip) { openSheet("Audio track", audioChip) { trackRows("audio", allowOff = false) } }
        // Online subtitles + Trakt scrobbling for this player (android-integrations).
        val extras = PlayerExtras(player, item, jellyfin) {
            if (sheet.visibility == View.VISIBLE && sheetOpener === subsChip) renderSheet(-1)
        }
        playerExtrasRelease = { extras.onRelease() }
        clickable(subsChip) {
            openSheet("Subtitles", subsChip) {
                trackRows("sub", allowOff = true) + extras.rows() + SheetRow("Add subtitle file…", "SRT, ASS or VTT from this device") {
                    openDocument(
                        arrayOf("*/*"),
                        title = AppI18n.t("Add subtitle file"),
                        extraExtensions = AndroidFilePickerCore.subtitleExtensions()
                    ) { uri ->
                        if (mpvPlayer !== player) return@openDocument
                        val name = LocalMedia.displayName(this, uri)
                        // fd first; a copy in the cache (subtitles are small) lets mpv also go by the file extension.
                        val ok = LocalMedia.subtitleFd(this, uri)?.let { player.addSubtitleFile(it, name) } == true ||
                            LocalMedia.copySubtitle(this, uri)?.let { player.addSubtitleFile(it.path, name) } == true
                        Toast.makeText(this, if (ok) "Subtitle added: $name" else "Couldn't load that subtitle file", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        clickable(videoChip) { openSheet("Video track", videoChip) { trackRows("video", allowOff = false) } }
        clickable(speedChip) {
            openSheet("Playback speed", speedChip) {
                val cur = player.speed
                SPEEDS.map { s ->
                    SheetRow(if (s == 1.0) "Normal (1×)" else "${s}×", selected = kotlin.math.abs(cur - s) < 0.01) {
                        player.speed = s
                        (speedChip.getChildAt(0) as TextView).text = if (s == 1.0) "Speed" else "${s}×"
                    }
                }
            }
        }
        clickable(fitChip) {
            openSheet("Picture", fitChip) {
                MpvPlayer.Fit.values().map { f ->
                    SheetRow(f.label, selected = player.fit == f) {
                        player.fit = f
                        (fitChip.getChildAt(0) as TextView).text = if (f == MpvPlayer.Fit.FIT) "Fit" else f.label.substringBefore(" ")
                    }
                }
            }
        }
        clickable(syncChip) {
            openSheet("Sync", syncChip) {
                val sub = player.subDelayMs
                val audio = player.audioDelayMs
                listOf(
                    SheetRow("Subtitles earlier (−100 ms)", "Subtitle delay ${signed(sub)}", keepOpen = true) { player.subDelayMs = sub - DELAY_STEP_MS },
                    SheetRow("Subtitles later (+100 ms)", "Subtitle delay ${signed(sub)}", keepOpen = true) { player.subDelayMs = sub + DELAY_STEP_MS },
                    SheetRow("Audio earlier (−100 ms)", "Audio delay ${signed(audio)}", keepOpen = true) { player.audioDelayMs = audio - DELAY_STEP_MS },
                    SheetRow("Audio later (+100 ms)", "Audio delay ${signed(audio)}", keepOpen = true) { player.audioDelayMs = audio + DELAY_STEP_MS },
                    SheetRow("Reset both", keepOpen = true) { player.subDelayMs = 0L; player.audioDelayMs = 0L }
                )
            }
        }
        clickable(peersChip) {
            healthPinned = !healthPinned
            refreshHealth()
            health.visibility = if (healthPinned) View.VISIBLE else View.GONE
            showControls(peersChip)
        }

        // region picture-in-picture, share & cast
        playerPipChanged = { inPip ->
            if (mpvPlayer === player) {
                if (inPip) {
                    mainHandler.removeCallbacks(hideRunnable)
                    controlsVisible = false
                    sheet.visibility = View.GONE
                    for (v in listOf(controls, topBar, centerTransport, health)) {
                        v.animate().cancel()
                        v.visibility = View.GONE
                    }
                } else {
                    if (healthPinned) health.visibility = View.VISIBLE
                    showControls(playBtn)
                }
            }
        }
        clickable(pipChip) { if (!enterPlayerPip()) toast(AppI18n.t("Picture-in-Picture isn't available")) }

        fun castHeaders(): List<String> {
            val out = ArrayList<String>()
            if (jellyfin != null) out.addAll(runCatching { jellyfin.headers }.getOrDefault(emptyList()))
            streamExtras?.userAgent?.let { out += "User-Agent: $it" }
            streamExtras?.referrer?.let { out += "Referer: $it" }
            streamExtras?.headers?.let { out.addAll(it) }
            return out
        }
        /** Jellyfin keeps its token in headers; receivers and other apps need it in the URL instead. */
        fun jfDirectUrl(): String? = jellyfin?.let { jf -> runCatching { jf.client.withApiKey(jf.url) }.getOrNull() }
        fun rawPlayUrl(): String? = if (jellyfin != null) jellyfin.url else castableUrl
        fun magnetLink(): String? {
            val t = torrent ?: return null
            val h = t.infoHash ?: return null
            return buildString {
                append("magnet:?xt=urn:btih:").append(h)
                append("&dn=").append(java.net.URLEncoder.encode(title, "UTF-8"))
                for (tr in t.trackers) if (tr.isNotBlank()) append("&tr=").append(java.net.URLEncoder.encode(tr, "UTF-8"))
            }
        }
        val playHere: (Long) -> Unit = { ms ->
            if (mpvPlayer === player) {
                player.seekTo(ms)
                player.play()
            }
        }
        fun castTo(kind: CastKind) {
            val raw = rawPlayUrl() ?: return
            val fileName = if (torrent?.infoHash != null) currentUrl else ""
            pickCastDevice(kind) { dev ->
                if (mpvPlayer !== player) return@pickCastDevice
                startCasting(dev, raw, castHeaders(), jfDirectUrl(), fileName, title, player.positionMs, playHere)
            }
        }
        fun shareRows(): List<SheetRow> {
            val rows = ArrayList<SheetRow>()
            val raw = rawPlayUrl()
            castSession?.let { cs ->
                rows += SheetRow("Cast remote", "${AppI18n.t("Casting to")} ${cs.device.name}") { showCastControls(cs, playHere) }
            }
            magnetLink()?.let { m ->
                rows += SheetRow("Copy magnet link", "Paste into a torrent app to download") {
                    copyToClipboard("Magnet link", m, "Magnet link copied")
                }
            }
            val shareable = when {
                jellyfin != null -> jfDirectUrl()
                raw == null -> null
                (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) && !isLoopbackUrl(raw) -> raw
                else -> null
            }
            if (shareable != null) {
                rows += SheetRow(
                    "Copy stream link",
                    if (jellyfin != null) "Includes your server access key — share carefully" else "Direct link for downloaders or other apps"
                ) { copyToClipboard("Stream link", shareable, "Link copied") }
            }
            if (raw != null) {
                rows += SheetRow("Cast to Chromecast…", "Google Cast devices and TVs on this Wi‑Fi") { castTo(CastKind.CHROMECAST) }
                rows += SheetRow("Cast to FCast…", "FCast receivers on this Wi‑Fi") { castTo(CastKind.FCAST) }
                rows += SheetRow("Open in external player", "VLC, MX Player, Just Player…") {
                    val ext = if (jellyfin != null) jfDirectUrl() ?: raw else raw
                    openInExternalPlayer(ext, title, player.positionMs, player.durationMs, if (jellyfin != null) emptyList() else castHeaders())
                }
                rows += SheetRow("Open in Just Player", "Dolby Vision on compatible devices · resumes where you stop") {
                    val ext = if (jellyfin != null) jfDirectUrl() ?: raw else raw
                    if (!justPlayerInstalled()) offerJustPlayer()
                    else openInExternalPlayer(ext, title, player.positionMs, player.durationMs,
                        if (jellyfin != null) emptyList() else castHeaders(), JUST_PLAYER_PKG, item)
                }
            }
            rows += SheetRow("Screen mirroring (Miracast)", "Mirror this screen with the system cast menu") { openScreenMirroring() }
            if (canUsePlayerPip()) rows += SheetRow("Picture-in-Picture", "Keep watching in a floating window") { enterPlayerPip() }
            return rows
        }
        clickable(shareChip) { openSheet("Share & Cast", shareChip) { shareRows() } }
        // endregion

        fun refreshPlayIcon() {
            playIcon.setImageResource(if (player.paused || player.eofReached) R.drawable.ic_play else R.drawable.ic_pause)
        }
        clickable(wtChip) {
            mainHandler.removeCallbacks(hideRunnable)
            openAndroidWatchTogetherDialog(title, player, wtBadge, wtChip)
        }
        if (prefs.getBoolean("wt_autojoin", false)) {
            val srv = prefs.getString("wt_server", "syncplay.pl:8999")?.trim().orEmpty().ifEmpty { "syncplay.pl:8999" }
            val rm = prefs.getString("wt_room", null)?.trim().orEmpty()
            val usr = prefs.getString("wt_user", activeProfile)?.trim().orEmpty().ifEmpty { activeProfile }
            val pw = prefs.getString("wt_pass", "") ?: ""
            if (rm.isNotEmpty()) {
                connectAndroidWatchTogether(srv, rm, usr, pw, title, player, wtBadge, wtChip)
            }
        }
        clickable(playBtn) {
            player.togglePause()
            refreshPlayIcon()
            watchTogether?.notifyLocalAction(player.positionMs, player.paused, false)
            showControls(playBtn)
        }
        clickable(rewindBtn) {
            val target = (player.positionMs - SEEK_STEP_MS).coerceAtLeast(0L)
            player.seekBy(-SEEK_STEP_MS)
            watchTogether?.notifyLocalAction(target, player.paused, true)
            showControls(rewindBtn)
        }
        clickable(forwardBtn) {
            val target = player.positionMs + SEEK_STEP_MS
            player.seekBy(SEEK_STEP_MS)
            watchTogether?.notifyLocalAction(target, player.paused, true)
            showControls(forwardBtn)
        }

        // Seek bar: touch drags seek on release; D-pad steps seek after a short pause in key presses.
        var dragging = false
        var pendingSeekMs = -1L
        val seekCommit = Runnable {
            if (pendingSeekMs >= 0L && mpvPlayer === player) {
                player.seekTo(pendingSeekMs)
                watchTogether?.notifyLocalAction(pendingSeekMs, player.paused, true)
            }
            pendingSeekMs = -1L
        }
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                posText.text = formatTime(progress.toLong())
                if (dragging) return // committed in onStopTrackingTouch; the controls stay up meanwhile
                pendingSeekMs = progress.toLong()
                mainHandler.removeCallbacks(seekCommit)
                mainHandler.postDelayed(seekCommit, 350L)
                showControls(null)
            }
            override fun onStartTrackingTouch(sb: SeekBar) {
                dragging = true
                mainHandler.removeCallbacks(hideRunnable)
            }
            override fun onStopTrackingTouch(sb: SeekBar) {
                dragging = false
                val target = sb.progress.toLong()
                player.seekTo(target)
                watchTogether?.notifyLocalAction(target, player.paused, true)
                showControls(null)
            }
        })

        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                when {
                    sheet.visibility == View.VISIBLE -> closeSheet()
                    controlsVisible -> { mainHandler.removeCallbacks(hideRunnable); hideNow() }
                    else -> showControls(null)
                }
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val w = touchLayer.width
                when {
                    e.x < w / 3f -> {
                        val target = (player.positionMs - SEEK_STEP_MS).coerceAtLeast(0L)
                        player.seekBy(-SEEK_STEP_MS)
                        watchTogether?.notifyLocalAction(target, player.paused, true)
                    }
                    e.x > w * 2f / 3f -> {
                        val target = (player.positionMs + SEEK_STEP_MS).coerceAtLeast(0L)
                        player.seekBy(SEEK_STEP_MS)
                        watchTogether?.notifyLocalAction(target, player.paused, true)
                    }
                    else -> {
                        player.togglePause()
                        refreshPlayIcon()
                        watchTogether?.notifyLocalAction(player.positionMs, player.paused, false)
                    }
                }
                showControls(null)
                return true
            }
        })
        touchLayer.setOnTouchListener { _, ev -> gestures.onTouchEvent(ev) }

        // Skip / up-next views (created further down for titles only).
        var skipPill: LinearLayout? = null
        var skipLabel: TextView? = null
        var upNextCard: LinearLayout? = null
        var upNextTitle: TextView? = null
        var upNextSub: TextView? = null
        var playNextPill: View? = null
        var dock: LinearLayout? = null

        playerKeyHandler = handler@{ e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@handler false
            when (e.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                    if (hasLiveList) { zapToChannel(liveIndex + 1); return@handler true }
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    if (hasLiveList) { zapToChannel(liveIndex - 1); return@handler true }
                }
                KeyEvent.KEYCODE_GUIDE -> {
                    if (liveChannels != null && liveChannels.isNotEmpty()) { openChannelsPicker(); return@handler true }
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                    player.togglePause(); refreshPlayIcon()
                    watchTogether?.notifyLocalAction(player.positionMs, player.paused, false)
                    showControls(null); return@handler true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    player.play(); refreshPlayIcon()
                    watchTogether?.notifyLocalAction(player.positionMs, false, false)
                    showControls(null); return@handler true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    player.pause(); refreshPlayIcon()
                    watchTogether?.notifyLocalAction(player.positionMs, true, false)
                    showControls(null); return@handler true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    val target = (player.positionMs + LONG_SEEK_MS).coerceAtLeast(0L)
                    player.seekBy(LONG_SEEK_MS)
                    watchTogether?.notifyLocalAction(target, player.paused, true)
                    showControls(null); return@handler true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    val target = (player.positionMs - LONG_SEEK_MS).coerceAtLeast(0L)
                    player.seekBy(-LONG_SEEK_MS)
                    watchTogether?.notifyLocalAction(target, player.paused, true)
                    showControls(null); return@handler true
                }
            }
            if (sheet.visibility == View.VISIBLE || errorBox.visibility == View.VISIBLE) return@handler false
            // The up-next card has its own buttons: plain focus navigation.
            if (!controlsVisible && upNextCard?.visibility == View.VISIBLE) return@handler false
            if (controlsVisible) {
                // Normal focus navigation; just keep the controls up.
                if (e.keyCode != KeyEvent.KEYCODE_BACK) {
                    mainHandler.removeCallbacks(hideRunnable)
                    mainHandler.postDelayed(hideRunnable, CONTROLS_HIDE_MS)
                }
                return@handler false
            }
            // Controls hidden: the D-pad drives playback directly (OK = play/pause or Skip Intro, left/right = ±10 s).
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    val skip = skipPill
                    if (skip != null && skip.visibility == View.VISIBLE) {
                        // "OK" on the remote takes the on-screen Skip Intro prompt, like other TV players.
                        skip.performClick()
                    } else {
                        player.togglePause(); refreshPlayIcon()
                        watchTogether?.notifyLocalAction(player.positionMs, player.paused, false)
                        showControls(playBtn)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val target = (player.positionMs - SEEK_STEP_MS).coerceAtLeast(0L)
                    player.seekBy(-SEEK_STEP_MS)
                    watchTogether?.notifyLocalAction(target, player.paused, true)
                    showControls(seekBar); true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val target = (player.positionMs + SEEK_STEP_MS).coerceAtLeast(0L)
                    player.seekBy(SEEK_STEP_MS)
                    watchTogether?.notifyLocalAction(target, player.paused, true)
                    showControls(seekBar); true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> { showControls(playBtn); true }
                else -> false
            }
        }
        // endregion

        fun showError(message: String) {
            spinner.visibility = View.GONE
            // Jellyfin URLs can carry an api_key after the auth fallback: never put them on screen.
            errorText.text = if (currentUrl.isNotBlank() && jellyfin == null) "$message\n$currentUrl" else message
            errorBox.visibility = View.VISIBLE
            if (sheet.visibility == View.VISIBLE) sheet.visibility = View.GONE
            retryPill.requestFocus()
        }

        // region jellyfin stream switching (auth fallback, transcoding fallback, quality)
        var jfApiKey = false
        var jfDirectFailed = false
        var jfSwitchSerial = 0
        /** (audio, subtitle) Jellyfin stream indexes to re-select once the switched stream's tracks are known. */
        var jfRestoreTracks: Pair<Int?, Int?>? = null

        fun jfRefreshBadge() {
            val jf = jellyfin ?: return
            jfBadge.visibility = if (jf.transcoding) View.VISIBLE else View.GONE
            jfBadge.text = if (jf.maxBitrate != null) "TRANSCODING · ${jfQualityLabel(jf.maxBitrate)}" else "TRANSCODING"
            (qualityChip.getChildAt(0) as TextView).text = if (jf.maxBitrate == null) "Quality" else jfQualityLabel(jf.maxBitrate)
        }

        /** Jellyfin's non-external streams of [type] in file order (mpv lists the file's own tracks in the same order). */
        fun jfEmbedded(type: String): List<JfStream> =
            jellyfin?.source?.streams.orEmpty().filter { it.type == type && !it.isExternal }.sortedBy { it.index }

        /** Jellyfin index of the audio track playing now (null when unknown). */
        fun jfAudioIndexNow(): Int? {
            val jf = jellyfin ?: return null
            if (jf.transcoding) return jf.audioIndex
            val own = player.tracks.filter { it.type == "audio" && !it.external }
            val sel = own.indexOfFirst { it.selected }
            return if (sel >= 0) jfEmbedded("Audio").getOrNull(sel)?.index else null
        }

        /** Jellyfin index of the subtitle shown now; -1 = off; null = unknown. */
        fun jfSubIndexNow(): Int? {
            val jf = jellyfin ?: return null
            if (!player.fileLoaded) return jf.subtitleIndex
            val subs = player.tracks.filter { it.type == "sub" }
            val sel = subs.firstOrNull { it.selected } ?: return if (jf.transcoding && jf.subtitleIndex != null &&
                jfEmbedded("Subtitle").any { it.index == jf.subtitleIndex && it.isImageSubtitle }) jf.subtitleIndex else -1
            player.externalSubKey(sel.id)?.let { return it }
            if (jf.transcoding) return jf.subtitleIndex
            val i = subs.filter { !it.external }.indexOfFirst { it.id == sel.id }
            return if (i >= 0) jfEmbedded("Subtitle").getOrNull(i)?.index else null
        }

        /** After a stream switch: select the same audio / subtitle again (by Jellyfin index). */
        fun jfApplyTrackRestore() {
            val (audioIdx, subIdx) = jfRestoreTracks ?: return
            val jf = jellyfin ?: return
            if (!player.fileLoaded) return
            jfRestoreTracks = null
            if (!jf.transcoding && audioIdx != null) {
                val pos = jfEmbedded("Audio").indexOfFirst { it.index == audioIdx }
                player.tracks.filter { it.type == "audio" && !it.external }.getOrNull(pos)
                    ?.let { if (!it.selected) player.selectTrack("audio", it.id) }
            }
            when {
                subIdx == null -> Unit
                subIdx < 0 -> player.selectTrack("sub", null)
                else -> {
                    val target = player.externalSubTrack(subIdx) ?: if (!jf.transcoding) {
                        val pos = jfEmbedded("Subtitle").indexOfFirst { it.index == subIdx }
                        player.tracks.filter { it.type == "sub" && !it.external }.getOrNull(pos)?.id
                    } else null
                    // Transcoding without a text track for it: the server burns that subtitle into the picture.
                    if (target != null) player.selectTrack("sub", target) else if (jf.transcoding) player.selectTrack("sub", null)
                }
            }
        }

        /**
         * Re-requests PlaybackInfo (direct play, or a transcode capped at [maxBitrate]) and reloads at the current
         * position with the same audio / subtitle streams. The old play session is reported stopped and its
         * transcode ended; the new one reports Playing on the next tick.
         */
        fun jfSwitch(transcode: Boolean, maxBitrate: Long?, notice: String) {
            val jf = jellyfin ?: return
            val serial = ++jfSwitchSerial
            val pos = (if (player.fileLoaded) player.positionMs else 0L).takeIf { it > 0L } ?: resumeMs
            val audioIdx = jfAudioIndexNow()
            val subIdx = jfSubIndexNow()
            errorBox.visibility = View.GONE
            Toast.makeText(this, notice, Toast.LENGTH_SHORT).show()
            val c = jf.client
            runJf {
                val r = runCatching {
                    c.playbackInfo(jf.itemId, req = JfPlayRequest(mediaSourceId = jf.mediaSourceId, maxBitrate = maxBitrate,
                        forceTranscode = transcode, startMs = pos, audioStreamIndex = audioIdx, subtitleStreamIndex = subIdx))
                }
                mainHandler.post {
                    if (isDestroyed || mpvPlayer !== player || serial != jfSwitchSerial) return@post
                    val info = r.getOrElse { e -> showError("Couldn't switch the stream: ${jfError(e)}"); return@post }
                    val src = info.source ?: run { showError("The server has no playable stream for this item."); return@post }
                    val next = jfPlaybackFor(c, jf.item, src, info.playSessionId, transcode, maxBitrate, audioIdx, subIdx, jfApiKey, jf.exitTo)
                    val oldMsid = jf.mediaSourceId
                    val oldPsid = jf.playSessionId
                    val oldTranscode = oldPsid?.takeIf { jf.transcoding && it != next.playSessionId }
                    val reportPos = if (player.fileLoaded) player.positionMs else pos
                    if (jfStarted || oldTranscode != null) {
                        val started = jfStarted
                        jfReport {
                            if (started) c.reportStopped(jf.itemId, oldMsid, oldPsid, reportPos)
                            if (oldTranscode != null) c.stopTranscoding(oldTranscode)
                        }
                    }
                    jf.source = next.source
                    jf.playSessionId = next.playSessionId
                    jf.playMethod = next.playMethod
                    jf.url = next.url
                    jf.subtitles = next.subtitles
                    jf.maxBitrate = next.maxBitrate
                    jf.audioIndex = audioIdx
                    jf.subtitleIndex = subIdx
                    jfStarted = false
                    jfLastPos = -1L
                    jfRestoreTracks = audioIdx to subIdx
                    resumeMs = reportPos
                    player.setExternalSubtitles(jf.subtitles)
                    player.load(jf.url, reportPos)
                    jfRefreshBadge()
                }
            }
        }

        /**
         * Jellyfin recovery before showing an error: 401/403 -> once more with api_key in the URL (servers / proxies
         * that drop the auth headers); any other failure of direct play -> once with server transcoding (HLS).
         */
        fun jfHandleError(message: String, httpStatus: Int): Boolean {
            val jf = jellyfin ?: return false
            if (player.positionMs > 0L) resumeMs = player.positionMs
            Log.w(JF_LOG_TAG, "Jellyfin playback failed (HTTP $httpStatus, ${jf.playMethod}): ${LogRedact.text(message)}")
            if ((httpStatus == 401 || httpStatus == 403) && !jfApiKey) {
                jfApiKey = true
                jf.url = jf.client.withApiKey(jf.url)
                jf.subtitles = jf.subtitles.map { it.copy(url = it.fallbackUrl ?: it.url) }
                player.setExternalSubtitles(jf.subtitles)
                player.load(jf.url, resumeMs)
                return true
            }
            if (!jf.transcoding && !jfDirectFailed) {
                jfDirectFailed = true
                jfSwitch(transcode = true, maxBitrate = jf.maxBitrate, notice = "Direct play failed · switching to server transcoding…")
                return true
            }
            return false
        }

        clickable(qualityChip) {
            openSheet("Quality", qualityChip) {
                val jf = jellyfin ?: return@openSheet emptyList()
                val current = jf.maxBitrate
                listOf<Long?>(null).plus(JF_BITRATES).map { b ->
                    val detail = when {
                        b != null -> "Transcoded by the server"
                        jfDirectFailed -> "Transcoded at full quality (direct play failed)"
                        jf.source.bitrate > 0L -> "Direct play · ${String.format(java.util.Locale.US, "%.1f", jf.source.bitrate / 1_000_000.0)} Mbps file"
                        else -> "Direct play"
                    }
                    SheetRow(if (b == null) "Auto (original)" else jfQualityLabel(b), detail, selected = b == current) {
                        prefs.edit().putLong("jf_max_bitrate", b ?: 0L).apply()
                        if (b != current) {
                            jfSwitch(transcode = b != null || jfDirectFailed, maxBitrate = b,
                                notice = if (b == null) "Switching to original quality…" else "Switching to ${jfQualityLabel(b)}…")
                        }
                    }
                }
            }
        }
        jfRefreshBadge()
        // endregion

        var pipWasPlaying: Boolean? = null
        var handedToJustPlayer = false
        // Dolby Vision / HDR10+ streams (by name, see the top of openPlayer): Settings → Playback → "Dolby Vision &
        // HDR10+ player" (or the answer to its question) can send them to Just Player instead.
        val dvToJustPlayer = isDvStream && dvMode == "justplayer"
        fun handOffToJustPlayer() {
            val ext = (if (jellyfin != null) jfDirectUrl() else null) ?: rawPlayUrl() ?: return
            if (!justPlayerInstalled()) {
                offerJustPlayer() // keeps playing here meanwhile
                return
            }
            openInExternalPlayer(ext, title, maxOf(player.positionMs, resumeMs), player.durationMs,
                if (jellyfin != null) emptyList() else castHeaders(), JUST_PLAYER_PKG, item) {
                if (mpvPlayer === player) onExit() // back from Just Player: leave the paused player
            }
        }
        onState = {
            if (!handedToJustPlayer && player.fileLoaded && liveChannels == null) {
                // The Dolby Vision engine chosen for this stream wins over a Just Player default engine.
                val engineIsJust = !useExoEngine && prefs.getString("player_engine", "mpv") == "justplayer"
                if (engineIsJust || dvToJustPlayer) {
                    handedToJustPlayer = true
                    handOffToJustPlayer()
                }
            }
            extras.onState()
            refreshPlayIcon()
            val playingNow = player.fileLoaded && !player.paused
            if (playingNow != pipWasPlaying) {
                pipWasPlaying = playingNow
                refreshPipParams()
            }
            if (player.paused) {
                showControls(null)
                mainHandler.removeCallbacks(hideRunnable)
            }
        }
        onTracks = {
            jfApplyTrackRestore()
            extras.onTracks()
            refreshPipParams() // aspect ratio of the video track
            val videos = player.tracks.count { it.type == "video" }
            videoChip.visibility = if (videos > 1) View.VISIBLE else View.GONE
            audioChip.visibility = if (player.tracks.any { it.type == "audio" }) View.VISIBLE else View.GONE
            if (sheet.visibility == View.VISIBLE && sheetOpener in listOf(audioChip, subsChip, videoChip)) renderSheet(-1)
        }
        onPlayerError = { message, httpStatus ->
            if (url != null && LocalMedia.isContent(url) && !localViaHttp) {
                // mpv couldn't use the document's file descriptor: serve it over loopback instead.
                localViaHttp = true
                if (player.positionMs > 0L) resumeMs = player.positionMs
                player.load(playable(url), resumeMs)
            } else if (!jfHandleError(message, httpStatus)) {
                // A source-list stream that never started: try the next row of the same list before reporting it.
                val fk = fallbackKey
                if (fk == null || streamEverLoaded || !playNextStreamAfterFailure(fk) { showError(message) }) showError(message)
            }
        }

        // Unified Cosmic Cinema opening overlay for ALL streams (torrents, direct, add-ons, Jellyfin, Live TV, local).
        val backdropArt = item?.let { it ->
            ArtView(this).setArt(Color.parseColor(it.artTopHex), Color.parseColor(it.artBottomHex), it.seed).also { art ->
                bindArt(art, it.background ?: it.poster, screenW(), screenH())
            }
        }
        val openingOverlay = TorrentBufferOverlay(this, title, subtitle.orEmpty(), accentColor(), backdropArt)
        val torrentCard: TorrentBufferOverlay = openingOverlay
        val prevError = onPlayerError
        onPlayerError = { message, httpStatus ->
            openingOverlay.visibility = View.GONE
            prevError(message, httpStatus)
        }
        stage.addView(openingOverlay, FrameLayout.LayoutParams(MATCH, MATCH))
        if (torrent?.infoHash != null) {
            val infoHash: String = torrent.infoHash
            startTorrent = {
                torrentStreamer?.let { old -> torrentStreamer = null; onTorrentThread { old.shutdown() } }
                player.stop()
                lastTorrentStatus = null
                openingOverlay.reset("Finding peers…")
                if (!prefs.getBoolean("torrent_used", false)) prefs.edit().putBoolean("torrent_used", true).apply()
                val streamer = TorrentStreamer(cacheDir).also { torrentStreamer = it }
                val callbacks = object : TorrentStreamer.Callbacks {
                    override fun onStatus(st: TorrentStreamer.Status) = mainHandler.post {
                        if (streamer !== torrentStreamer) return@post
                        lastTorrentStatus = st
                        refreshHealth()
                        if (st.stage == "Streaming" && player.fileLoaded) {
                            openingOverlay.hideSmoothly()
                        } else {
                            val detail = "${st.peers} peers (${st.seeds} seeds) · ${formatRate(st.downloadBytesPerSec)}"
                            openingOverlay.updateStatus(st.stage, detail, st.bufferedPercent)
                        }
                    }.let { }
                    override fun onReady(url: String, fileName: String) = mainHandler.post {
                        if (streamer !== torrentStreamer) return@post
                        currentUrl = fileName
                        castableUrl = url
                        openingOverlay.updateStatus("Starting player…", fileName, 100)
                        player.load(url, resumeMs)
                    }.let { }
                    override fun onError(message: String) = mainHandler.post {
                        if (streamer !== torrentStreamer) return@post
                        openingOverlay.visibility = View.GONE
                        onPlayerError(message, 0)
                    }.let { }
                }
                onTorrentThread { streamer.start(infoHash, torrent.fileIdx, title, torrent.trackers, callbacks) }
            }
            startTorrent?.invoke()
        } else {
            val host = runCatching { Uri.parse(url.orEmpty()).host }.getOrNull().orEmpty()
            val openStage = if (host.isNotBlank() && "." in host) "Connecting to $host…" else "Opening stream…"
            openingOverlay.reset(openStage)
        }
        // Above the torrent card so Retry stays tappable.
        stage.addView(errorBox, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER).apply { setMargins(dp(24), 0, dp(24), 0) })

        // region skip intro / next episode
        var skipCtrl: SkipController? = null
        var nextCtrl: NextEpisodeController? = null
        var segmentsLoaded = false
        // Jellyfin episodes: the next episode (fetched below) and how to start it.
        var jfNextEp: JfItem? = null
        var jfNextStarting = false
        var jfPlayNext: (() -> Unit)? = null
        // Add-on / torrent / plugin episodes: opens the next episode's stream picker (set below when there is one).
        var streamPlayNext: (() -> Unit)? = null
        if (item != null) {
            val introMode = runCatching {
                SkipBehavior.valueOf(prefs.getString("skip_intro", "PROMPT") ?: "PROMPT")
            }.getOrDefault(SkipBehavior.PROMPT)
            val recapMode = runCatching {
                SkipBehavior.valueOf(prefs.getString("skip_recap", "PROMPT") ?: "PROMPT")
            }.getOrDefault(SkipBehavior.PROMPT)
            val creditsMode = runCatching {
                SkipBehavior.valueOf(prefs.getString("skip_credits", "PROMPT") ?: "PROMPT")
            }.getOrDefault(SkipBehavior.PROMPT)
            val sc = SkipController(SkipPreferences(intro = introMode, recap = recapMode, credits = creditsMode))
            val countdownSec = prefs.getInt("next_countdown", 10).coerceIn(5, 30)
            val nc = NextEpisodeController(
                if (jellyfin != null) {
                    // Up Next at the credits chapter, else in the last ~30 s.
                    NextEpisodeConfig(autoPlayEnabled = prefs.getBoolean("next_autoplay", true), countdownSeconds = countdownSec,
                        fallbackTriggerRemainingMs = 30_000L, triggerAtProgressRatio = 0.5)
                } else {
                    NextEpisodeConfig(autoPlayEnabled = prefs.getBoolean("next_autoplay", true), countdownSeconds = countdownSec)
                }
            )
            nc.setNextEpisode(parseEp(item.nextEpCode)?.let { (season, episode) ->
                EpisodeRef(MediaId(imdb = item.id), item.title, season, episode, item.nextEpTitle)
            })
            skipCtrl = sc
            nextCtrl = nc
            val nextSel = parseEp(item.nextEpCode)
            if (jellyfin == null && nextSel != null) {
                // There's no per-episode stream to play directly: open the next episode's sources (this player closes
                // and saves its progress) instead of restarting the current file.
                streamPlayNext = {
                    nc.cancel()
                    Toast.makeText(this, "Pick a source for ${listOfNotNull(shortEp(item.nextEpCode), item.nextEpTitle).joinToString(" · ")}",
                        Toast.LENGTH_SHORT).show()
                    openDetailsView(item.copy(epCode = item.nextEpCode, epTitle = item.nextEpTitle,
                        nextEpCode = null, nextEpTitle = null, progress = 0), nextSel)
                }
            }

            val d = vbox().apply {
                gravity = Gravity.END
                setPadding(dp(20), 0, dp(24), dp(40))
            }
            dock = d
            val sp = hbox().apply {
                background = interactiveBg(accentColor(), 14)
                setPadding(dp(20), dp(12), dp(16), dp(12))
                visibility = View.GONE
                isFocusable = true
                isClickable = true
            }
            val sl = text("Skip Intro", 16f, onAccentColor(), tfBold)
            sp.addView(sl)
            sp.addView(icon(R.drawable.ic_skip_next, 22, onAccentColor()), lp(dp(22), dp(22)) { marginStart = dp(6) })
            d.addView(sp, lp(WRAP, WRAP))
            skipPill = sp
            skipLabel = sl

            val card = vbox().apply {
                background = rounded(withAlpha(surfaceColor(), 240), 22)
                setPadding(dp(18), dp(16), dp(18), dp(16))
                visibility = View.GONE
            }
            val ut = text("", 16f, textColor(), tfBold)
            val us = text("", 13.5f, accentColor(), tfMedium).apply { setPadding(0, dp(4), 0, dp(12)) }
            val btns = hbox()
            btns.addView(pill("Cancel", primary = false) { nc.cancel(); card.visibility = View.GONE })
            val playNext = pill("Play next", primary = true) {
                jfPlayNext?.let { start -> start(); return@pill }
                nc.cancel()
                card.visibility = View.GONE
                streamPlayNext?.invoke()
            }
            btns.addView(playNext, lp(WRAP, WRAP) { marginStart = dp(10) })
            playNextPill = playNext
            card.addView(text(if (jellyfin != null) "UP NEXT" else "NEXT EPISODE", 12f, mutedColor(), tfBold).apply { letterSpacing = 0.1f; setPadding(0, 0, 0, dp(4)) })
            card.addView(ut)
            card.addView(us)
            card.addView(btns)
            d.addView(card, lp(dp(300), WRAP) { topMargin = dp(12) })
            upNextCard = card
            upNextTitle = ut
            upNextSub = us
            // Below the controls in z-order is fine: the dock moves up while the controls are visible.
            stage.addView(d, stage.indexOfChild(controls), FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

            val jfEp = jellyfin?.item?.takeIf { it.isEpisode && it.seriesId != null }
            if (jellyfin != null && jfEp != null) {
                val c = jellyfin.client
                runJf {
                    val next = runCatching { c.nextEpisode(jfEp) }.onFailure { Log.w(JF_LOG_TAG, "Next episode lookup failed: ${LogRedact.text(it.message)}") }.getOrNull()
                    mainHandler.post {
                        if (isDestroyed || mpvPlayer !== player || next == null) return@post
                        jfNextEp = next
                        nc.setNextEpisode(EpisodeRef(
                            showId = MediaId(imdb = next.seriesId),
                            showTitle = next.seriesName ?: jfEp.seriesName.orEmpty(),
                            season = next.parentIndexNumber.coerceAtLeast(0),
                            episode = next.indexNumber.coerceAtLeast(1),
                            title = next.name
                        ))
                    }
                }
                jfPlayNext = start@{
                    val next = jfNextEp ?: return@start
                    if (jfNextStarting) return@start
                    jfNextStarting = true
                    nc.cancel()
                    card.visibility = View.GONE
                    Toast.makeText(this, "Starting ${listOf(jfEpLabel(next), next.name).filter { it.isNotBlank() }.joinToString(" · ")}…",
                        Toast.LENGTH_SHORT).show()
                    val resume = if (!next.userData.played && next.userData.positionMs >= 5_000L) next.userData.positionMs else 0L
                    // The old episode is reported stopped when the new player replaces this one (releasePlayer).
                    jfStartPlayback(c, next, resume, jellyfin.exitTo, isCurrent = { mpvPlayer === player }) { msg ->
                        jfNextStarting = false
                        showError("Couldn't start the next episode: $msg")
                    }
                }
            }

            // Intro / recap / credits: online timestamps (IntroDB → AniSkip → TheIntroDB) for IMDb titles first,
            // mpv chapters for any type they don't cover (and for everything else). The skip_* prefs apply via [sc].
            var chapterSegs: List<SkipSegment> = emptyList()
            var onlineSegs: List<SkipSegment> = emptyList()
            fun applySkipSegments() {
                val durNow = player.durationMs
                val online = onlineSegs.mapNotNull { s ->
                    when {
                        s.endMs < OnlineSkipSegments.UNTIL_END_MS -> s
                        durNow <= 0L -> s
                        durNow > s.startMs + 1_000L -> s.copy(endMs = durNow)
                        else -> null
                    }
                }
                val covered = online.map { it.type }.toSet()
                val merged = (online + chapterSegs.filter { it.type !in covered }).sortedBy { it.startMs }
                sc.load(merged)
                segmentsLoaded = merged.isNotEmpty()
            }
            onChapters = {
                // Built-in samples use demo segments; anything else gets intro/recap/credits from mpv chapters.
                if (!item.isSample || url != item.streamUrl) {
                    chapterSegs = runCatching { ChapterSkipExtractor.fromChapters(player.chapters, "chapters") }.getOrDefault(emptyList())
                    applySkipSegments()
                }
            }
            val skipEp = parseEp(item.epCode)
            if (!item.isSample && item.hasImdbId && (!item.isSeries || skipEp != null)) {
                val (skipSeason, skipEpisode) = skipEp ?: (0 to 0)
                runNet {
                    val segs = runCatching { OnlineSkipSegments.segments(item.id, skipSeason, skipEpisode, USER_AGENT) }
                        .getOrDefault(emptyList())
                    if (segs.isNotEmpty()) mainHandler.post {
                        if (isDestroyed || mpvPlayer !== player) return@post
                        onlineSegs = segs
                        applySkipSegments()
                    }
                }
            }
        }
        // endregion

        val tick = object : Runnable {
            override fun run() {
                if (mpvPlayer !== player) return
                player.poll()
                extras.onState()
                val dur = player.durationMs
                val pos = player.positionMs
                if (player.fileLoaded) streamEverLoaded = true
                // Catalog titles (add-on, torrent, CloudStream, Kodi): also saved while playing, so a crash or a killed
                // app doesn't lose the place. Below 85 % only — the "watched" mark stays with the final save on close.
                if (item != null && jellyfin == null && onProgress == null && player.fileLoaded && dur > 0L && pos >= 10_000L &&
                    pos * 100 / dur < 85) {
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    if (nowMs - lastProgressSaveAt >= 30_000L) {
                        lastProgressSaveAt = nowMs
                        recordProgress(item, pos, dur)
                    }
                }
                if (jellyfin != null && player.fileLoaded) {
                    // Jellyfin progress: start once, then every ~10 s and on pause / resume / seek (position jumps).
                    val now = android.os.SystemClock.elapsedRealtime()
                    val paused = player.paused || player.eofReached
                    val jf = jellyfin
                    // Snapshot: the fields change when the player switches stream.
                    val msid = jf.mediaSourceId
                    val psid = jf.playSessionId
                    val method = jf.playMethod
                    val audioIdx = jfAudioIndexNow()
                    val subIdx = jfSubIndexNow()
                    if (!jfStarted) {
                        jfStarted = true
                        jfLastReportAt = now
                        jfReport { jf.client.reportStart(jf.itemId, msid, psid, pos, paused, method, audioIdx, subIdx) }
                    } else {
                        val expected = jfLastPos + if (jfLastPaused) 0L else (now - jfLastTickAt)
                        val event = when {
                            paused != jfLastPaused -> if (paused) "Pause" else "Unpause"
                            jfLastPos >= 0L && kotlin.math.abs(pos - expected) > 4_000L -> "TimeUpdate"
                            now - jfLastReportAt >= JF_PROGRESS_INTERVAL_MS -> "TimeUpdate"
                            else -> null
                        }
                        if (event != null) {
                            jfLastReportAt = now
                            jfReport { jf.client.reportProgress(jf.itemId, msid, psid, pos, paused, event, method, audioIdx, subIdx) }
                        }
                    }
                    jfLastPos = pos
                    jfLastPaused = paused
                    jfLastTickAt = now
                }
                refreshPlayIcon()
                vlcBadge.visibility = if (player.usingVlc || player.usingExo) View.VISIBLE else View.GONE
                val engineLabel = if (player.usingExo) "EXOPLAYER" else "VLC"
                if (vlcBadge.text.toString() != engineLabel) vlcBadge.text = engineLabel
                if (player.fileLoaded && torrentCard.visibility == View.VISIBLE) {
                    torrentCard.hideSmoothly()
                }
                val busy = (torrentCard.visibility == View.VISIBLE) || errorBox.visibility == View.VISIBLE
                spinner.visibility = if (player.buffering && !busy) View.VISIBLE else View.GONE
                centerTransport.alpha = if (controlsVisible && spinner.visibility != View.VISIBLE && !busy) 1f else if (controlsVisible) 0f else centerTransport.alpha
                if (dur > 0L) {
                    liveBadge.visibility = View.GONE
                    seekBar.isEnabled = true
                    if (seekBar.max.toLong() != dur) seekBar.max = dur.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    if (!dragging && pendingSeekMs < 0L) {
                        seekBar.progress = pos.toInt()
                        posText.text = formatTime(pos)
                    }
                    seekBar.secondaryProgress = player.bufferedToMs.coerceAtMost(dur).toInt()
                    durText.text = if (showRemainingTime) "−${formatTime((dur - pos).coerceAtLeast(0L))}" else formatTime(dur)
                } else {
                    val isLiveNow = player.fileLoaded || liveChannels != null
                    liveBadge.visibility = if (isLiveNow) View.VISIBLE else View.GONE
                    val cacheEnd = player.bufferedToMs.coerceAtLeast(pos)
                    val behindMs = (cacheEnd - pos).coerceAtLeast(0L)
                    if (isLiveNow) {
                        liveBadge.text = if (player.paused || behindMs >= 5_000L) "● GO LIVE (−${formatTime(behindMs)})" else "● LIVE"
                    }
                    if (player.fileLoaded && cacheEnd > 2_000L) {
                        seekBar.isEnabled = true
                        val maxInt = cacheEnd.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        if (seekBar.max != maxInt) seekBar.max = maxInt
                        if (!dragging && pendingSeekMs < 0L) {
                            seekBar.progress = pos.coerceAtMost(cacheEnd).toInt()
                            posText.text = if (behindMs >= 5_000L) "−${formatTime(behindMs)}" else "LIVE"
                        }
                        seekBar.secondaryProgress = maxInt
                    } else {
                        seekBar.isEnabled = false
                        posText.text = formatTime(pos)
                    }
                    durText.text = if (player.fileLoaded) "LIVE" else "--:--"
                }
                if (torrent?.infoHash != null) {
                    val autoShow = player.buffering && lastTorrentStatus != null
                    health.visibility = if (healthPinned || autoShow) View.VISIBLE else View.GONE
                    if (health.visibility == View.VISIBLE) refreshHealth()
                }
                dock?.setPadding(dp(20), 0, dp(24), if (controlsVisible) dp(150) else dp(40))

                val sc = skipCtrl
                val nc = nextCtrl
                if (item != null && sc != null && nc != null) {
                    if (!segmentsLoaded && item.isSample && url == item.streamUrl && dur > 60_000L) {
                        // Demo segment data for the built-in samples only; real titles use mpv chapters (above).
                        sc.load(listOf(
                            SkipSegment(SkipSegmentType.INTRO, 10_000L, 38_000L, "introdb"),
                            SkipSegment(SkipSegmentType.CREDITS, dur - 20_000L, dur, "introdb")
                        ))
                        segmentsLoaded = true
                    }
                    val skipView = skipPill!!
                    val card = upNextCard!!
                    if (segmentsLoaded && player.fileLoaded) {
                        when (val st = sc.evaluate(pos)) {
                            is SkipOverlayState.AutoSkip -> {
                                player.seekTo(st.targetMs)
                                skipView.visibility = View.GONE
                            }
                            is SkipOverlayState.Prompt -> {
                                skipLabel!!.text = st.label
                                skipView.setOnClickListener {
                                    sc.markSkipped(st.segment)
                                    player.seekTo(st.segment.endMs)
                                    skipView.visibility = View.GONE
                                }
                                skipView.visibility = View.VISIBLE
                            }
                            SkipOverlayState.Hidden -> skipView.visibility = View.GONE
                        }
                    } else {
                        skipView.visibility = View.GONE
                    }
                    if (player.fileLoaded && dur > 0L) {
                        when (val n = nc.evaluate(pos, dur, sc.creditsStartMs(), pos)) {
                            is NextEpisodeOverlayState.UpNext -> {
                                upNextTitle!!.text = n.next.displayTitle()
                                upNextSub!!.text = n.secondsRemaining?.let { "Playing in ${it}s" } ?: "Ready"
                                if (jfNextStarting) upNextSub!!.text = "Starting…"
                                if (card.visibility != View.VISIBLE && !controlsVisible) playNextPill?.requestFocus()
                                card.visibility = View.VISIBLE
                                skipView.visibility = View.GONE
                            }
                            is NextEpisodeOverlayState.TriggerPlay -> {
                                val jfStart = jfPlayNext
                                if (jfStart != null) {
                                    jfStart()
                                } else {
                                    // Never restart the current file: open the next episode's sources instead.
                                    nc.cancel()
                                    card.visibility = View.GONE
                                    streamPlayNext?.invoke()
                                }
                            }
                            NextEpisodeOverlayState.Hidden -> card.visibility = View.GONE
                        }
                    }
                }
                mainHandler.postDelayed(this, 500L)
            }
        }
        playerTickRunnable = tick
        mainHandler.post(tick)
        extras.start()

        playerExit = onExit
        backAction = {
            if (sheet.visibility == View.VISIBLE) closeSheet() else onExit()
        }
        rootContainer.removeAllViews()
        rootContainer.addView(stage)
        showControls(playBtn)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handler = playerKeyHandler
        if (handler != null && handler(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** "1:02:03" / "4:05". */
    private fun formatTime(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(java.util.Locale.US, "%d:%02d", m, s)
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(java.util.Locale.US, "%.0f MB", bytes / 1_000_000.0)
        bytes >= 1_000L -> "${bytes / 1_000} KB"
        else -> "$bytes B"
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
            .setMessage("This stream comes from a torrent. While it plays (or downloads), your device downloads from and uploads to other peers, " +
                "and your public IP address is visible to every peer and to anyone monitoring the swarm. Consider using a trusted VPN. " +
                "You're responsible for making sure you're allowed to watch it.")
            .setPositiveButton("Continue") { _, _ -> onAccept() }
            .setNeutralButton("Don't show again") { _, _ ->
                prefs.edit().putBoolean("torrent_notice_ack", true).apply()
                onAccept()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun watchTogetherSummary(): String {
        val armed = prefs.getBoolean("wt_autojoin", false)
        val room = prefs.getString("wt_room", null)?.trim().orEmpty()
        return if (armed && room.isNotEmpty()) "Auto-join armed · $room" else "Syncplay rooms across PC, Android & TV"
    }

    private fun buildWatchTogetherSettingsPage(body: LinearLayout) {
        val armed = prefs.getBoolean("wt_autojoin", false)
        val curSrv = prefs.getString("wt_server", "syncplay.pl:8999")?.ifBlank { "syncplay.pl:8999" } ?: "syncplay.pl:8999"
        val curRoom = prefs.getString("wt_room", null)?.takeIf { it.isNotBlank() }
            ?: ("cosmi-" + (1000 + java.util.Random().nextInt(9000)))
        val curUser = prefs.getString("wt_user", activeProfile)?.ifBlank { activeProfile } ?: activeProfile
        val curPass = prefs.getString("wt_pass", "") ?: ""

        body.addView(text(
            if (armed) "● Auto-join armed for room \"$curRoom\" on $curSrv. Start playing any movie, episode, or Live TV channel to connect automatically."
            else "Configure a Syncplay room to watch in sync with friends on PC, Android, or Android TV. You can also join from inside the player HUD.",
            13.5f, if (armed) Color.parseColor("#4ADE80") else mutedColor(), tfMedium
        ).apply { setPadding(dp(20), dp(8), dp(20), dp(12)) })

        fun wtField(hintText: String, initial: String, isPassword: Boolean = false): EditText = EditText(this).apply {
            hint = hintText
            setText(initial)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 14.5f
            setSingleLine()
            if (isPassword) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = rounded(bgColor(), 12, outlineColor(), 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }

        val form = vbox().apply {
            background = rounded(surfaceColor(), 20, dividerColor(), 1)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        val serverIn = wtField("Syncplay server (syncplay.pl:8999)", curSrv)
        val roomIn = wtField("Room name", curRoom)
        val userIn = wtField("Display name", curUser)
        val passIn = wtField("Server password (optional)", curPass, isPassword = true)

        form.addView(text("Syncplay Server", 12.5f, mutedColor(), tfBold).apply { setPadding(0, 0, 0, dp(4)) })
        form.addView(serverIn, lp(MATCH, WRAP) { bottomMargin = dp(10) })

        form.addView(text("Room Name", 12.5f, mutedColor(), tfBold).apply { setPadding(0, 0, 0, dp(4)) })
        val roomRow = hbox()
        roomRow.addView(roomIn, lp(0, WRAP) { weight = 1f })
        roomRow.addView(pill("Random", primary = false) {
            roomIn.setText("cosmi-" + (1000 + java.util.Random().nextInt(9000)))
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        form.addView(roomRow, lp(MATCH, WRAP) { bottomMargin = dp(10) })

        form.addView(text("Display Name", 12.5f, mutedColor(), tfBold).apply { setPadding(0, 0, 0, dp(4)) })
        form.addView(userIn, lp(MATCH, WRAP) { bottomMargin = dp(10) })

        form.addView(text("Server Password (optional)", 12.5f, mutedColor(), tfBold).apply { setPadding(0, 0, 0, dp(4)) })
        form.addView(passIn, lp(MATCH, WRAP) { bottomMargin = dp(14) })

        val btnRow = hbox().apply { gravity = Gravity.END }
        btnRow.addView(pill("Copy Invite", primary = false) {
            val srv = serverIn.text.toString().trim().ifEmpty { "syncplay.pl:8999" }
            val rm = roomIn.text.toString().trim()
            if (rm.isNotEmpty()) {
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Watch Together", "CosmiStream Watch Together (Syncplay)\nServer: $srv\nRoom: $rm"))
                Toast.makeText(this, "Copied room invite ($rm)", Toast.LENGTH_SHORT).show()
            }
        })
        if (armed) {
            btnRow.addView(pill("Disarm", primary = false) {
                prefs.edit().putBoolean("wt_autojoin", false).apply()
                Toast.makeText(this, "Watch Together auto-join disarmed", Toast.LENGTH_SHORT).show()
                renderShell()
            }, lp(WRAP, WRAP) { marginStart = dp(8) })
        }
        btnRow.addView(pill(if (armed) "Update Room" else "Arm Auto-Join", primary = true) {
            val srv = serverIn.text.toString().trim().ifEmpty { "syncplay.pl:8999" }
            val rm = roomIn.text.toString().trim()
            val usr = userIn.text.toString().trim().ifEmpty { activeProfile }
            val pw = passIn.text.toString()
            if (rm.isEmpty()) {
                Toast.makeText(this, "Enter a room name", Toast.LENGTH_SHORT).show()
                return@pill
            }
            prefs.edit()
                .putString("wt_server", srv)
                .putString("wt_room", rm)
                .putString("wt_user", usr)
                .putString("wt_pass", pw)
                .putBoolean("wt_autojoin", true)
                .apply()
            Toast.makeText(this, "Armed Watch Together for $rm — start playing to connect", Toast.LENGTH_SHORT).show()
            renderShell()
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        form.addView(btnRow, lp(MATCH, WRAP))
        body.addView(form, lp(MATCH, WRAP) { setMargins(dp(16), 0, dp(16), dp(12)) })
        body.addView(group(listOf(
            toggleRow(
                "Require encryption (TLS)",
                "Refuse servers that can't encrypt the connection. syncplay.pl supports TLS; older self-hosted servers may not",
                PREF_WT_REQUIRE_TLS, false
            ),
            toggleRow(
                "Hide what I'm watching",
                "Send a generic name instead of the movie or episode title to the server and room",
                PREF_WT_HIDE_TITLE, false
            )
        ), hasIcons = false))
    }

    private fun connectAndroidWatchTogether(
        srv: String,
        rm: String,
        usr: String,
        pw: String,
        mediaTitle: String,
        player: MpvPlayer,
        wtBadge: TextView,
        wtChip: LinearLayout
    ) {
        val wtChipLabel = wtChip.getChildAt(0) as? TextView
        watchTogether?.close()
        wtChipLabel?.text = "Connecting…"
        val client = WatchTogetherClient(
            server = srv,
            room = rm,
            username = usr,
            password = pw,
            snapshot = object : WatchTogetherClient.PlaybackSnapshot {
                override fun positionMs(): Long = player.positionMs
                override fun durationMs(): Long = player.durationMs
                override fun isPaused(): Boolean = player.paused
                // Optional privacy: don't tell the Syncplay server / room what is being watched.
                override fun fileName(): String =
                    if (prefs.getBoolean(PREF_WT_HIDE_TITLE, false)) "CosmiStream video" else mediaTitle
            },
            requireTls = prefs.getBoolean(PREF_WT_REQUIRE_TLS, false),
            listener = object : WatchTogetherClient.Listener {
                override fun onConnected(room: String, username: String, members: List<String>) = mainHandler.post {
                    if (mpvPlayer !== player) return@post
                    wtBadge.text = "● $room · ${members.size}"
                    wtBadge.visibility = View.VISIBLE
                    wtChipLabel?.text = "Sync · ${members.size}"
                    Toast.makeText(this@CosmiStreamActivity, "Joined Watch Together: $room", Toast.LENGTH_SHORT).show()
                }.let { }
                override fun onMembersChanged(members: List<String>) = mainHandler.post {
                    if (mpvPlayer !== player) return@post
                    wtBadge.text = "● $rm · ${members.size}"
                    wtChipLabel?.text = "Sync · ${members.size}"
                }.let { }
                override fun onRemoteState(positionMs: Long, paused: Boolean, doSeek: Boolean, setBy: String?) = mainHandler.post {
                    if (mpvPlayer !== player) return@post
                    if (doSeek) player.seekTo(positionMs)
                    if (paused && !player.paused) player.pause()
                    else if (!paused && player.paused) player.play()
                    if (!setBy.isNullOrBlank()) {
                        val act = if (doSeek) "seeked to ${formatTime(positionMs)}" else if (paused) "paused" else "resumed"
                        Toast.makeText(this@CosmiStreamActivity, "$setBy $act", Toast.LENGTH_SHORT).show()
                    }
                }.let { }
                override fun onNotice(message: String) = mainHandler.post {
                    if (mpvPlayer === player) Toast.makeText(this@CosmiStreamActivity, message, Toast.LENGTH_SHORT).show()
                }.let { }
                override fun onDisconnected(reason: String) = mainHandler.post {
                    watchTogether = null
                    wtBadge.visibility = View.GONE
                    wtChipLabel?.text = "Watch Together"
                    if (mpvPlayer === player) Toast.makeText(this@CosmiStreamActivity, "Watch Together: $reason", Toast.LENGTH_SHORT).show()
                }.let { }
            }
        )
        watchTogether = client
        client.connectAsync()
    }

    private fun openAndroidWatchTogetherDialog(
        mediaTitle: String,
        player: MpvPlayer,
        wtBadge: TextView,
        wtChip: LinearLayout
    ) {
        val active = watchTogether
        val card = vbox().apply {
            background = rounded(surfaceColor(), 22, strokeColor = dividerColor(), strokeDp = 1)
            setPadding(dp(22), dp(20), dp(22), dp(18))
        }
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setContentView(card)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setLayout((contentWidthPx() * 0.88f).toInt().coerceAtMost(dp(460)), WRAP)
        }
        val wtChipLabel = wtChip.getChildAt(0) as? TextView

        if (active != null && active.connected) {
            val mems = active.currentMembers()
            card.addView(text("Watch Together · ${active.room}", 18f, textColor(), tfBold))
            card.addView(text("Server: ${active.serverDisplay}", 12.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(4), 0, dp(10)) })
            card.addView(text("Watching (${mems.size}): ${mems.joinToString(", ")}", 14f, textColor(), tfMedium).apply { setPadding(0, 0, 0, dp(16)) })
            val btnRow = hbox().apply { gravity = Gravity.END }
            btnRow.addView(pill("Leave Room", primary = false) {
                active.close()
                watchTogether = null
                prefs.edit().putBoolean("wt_autojoin", false).apply()
                wtBadge.visibility = View.GONE
                wtChipLabel?.text = "Watch Together"
                Toast.makeText(this, "Left Watch Together room", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            })
            btnRow.addView(pill("Done", primary = true) { dialog.dismiss() }, lp(WRAP, WRAP) { marginStart = dp(8) })
            card.addView(btnRow, lp(MATCH, WRAP))
            dialog.show()
            return
        }

        card.addView(text("Watch Together (Syncplay)", 18f, textColor(), tfBold))
        card.addView(text("Sync play, pause and seek with friends on PC or Android/TV.", 12.5f, mutedColor(), tfRegular).apply { setPadding(0, dp(4), 0, dp(12)) })

        fun styledField(hintText: String, initial: String, isPassword: Boolean = false): EditText = EditText(this).apply {
            hint = hintText
            setText(initial)
            setTextColor(textColor())
            setHintTextColor(mutedColor())
            textSize = 14.5f
            setSingleLine()
            if (isPassword) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = rounded(bgColor(), 10, outlineColor(), 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val serverIn = styledField("Server (syncplay.pl:8999)", prefs.getString("wt_server", "syncplay.pl:8999") ?: "syncplay.pl:8999")
        val defaultRoom = prefs.getString("wt_room", null)?.takeIf { it.isNotBlank() }
            ?: ("cosmi-" + (1000 + java.util.Random().nextInt(9000)))
        val roomIn = styledField("Room name", defaultRoom)
        val userIn = styledField("Display name", prefs.getString("wt_user", activeProfile) ?: activeProfile)
        val passIn = styledField("Server password (optional)", prefs.getString("wt_pass", "") ?: "", isPassword = true)

        val roomRow = hbox()
        roomRow.addView(roomIn, lp(0, WRAP) { weight = 1f })
        roomRow.addView(pill("Random", primary = false) {
            roomIn.setText("cosmi-" + (1000 + java.util.Random().nextInt(9000)))
        }, lp(WRAP, WRAP) { marginStart = dp(8) })

        card.addView(serverIn, lp(MATCH, WRAP) { bottomMargin = dp(8) })
        card.addView(roomRow, lp(MATCH, WRAP) { bottomMargin = dp(8) })
        card.addView(userIn, lp(MATCH, WRAP) { bottomMargin = dp(8) })
        card.addView(passIn, lp(MATCH, WRAP) { bottomMargin = dp(16) })

        val btnRow = hbox().apply { gravity = Gravity.END }
        btnRow.addView(pill("Cancel", primary = false) { dialog.dismiss() })
        btnRow.addView(pill("Join Room", primary = true) {
            val srv = serverIn.text.toString().trim().ifEmpty { "syncplay.pl:8999" }
            val rm = roomIn.text.toString().trim()
            val usr = userIn.text.toString().trim().ifEmpty { activeProfile }
            val pw = passIn.text.toString()
            if (rm.isEmpty()) {
                Toast.makeText(this, "Enter a room name", Toast.LENGTH_SHORT).show()
                return@pill
            }
            prefs.edit().putString("wt_server", srv).putString("wt_room", rm).putString("wt_user", usr).putString("wt_pass", pw).apply()
            connectAndroidWatchTogether(srv, rm, usr, pw, mediaTitle, player, wtBadge, wtChip)
            dialog.dismiss()
        }, lp(WRAP, WRAP) { marginStart = dp(8) })
        card.addView(btnRow, lp(MATCH, WRAP))
        dialog.show()
    }

    private fun releasePlayer() {
        // The relay (and the torrent behind it) stops with the player, so end the cast too.
        stopCasting(sendStop = true)
        playerPipChanged = null
        watchTogether?.let { wt -> watchTogether = null; wt.close() }
        torrentStreamer?.let { s -> torrentStreamer = null; onTorrentThread { s.shutdown() } }
        KodiRuntime.stopActiveProxy()
        // Local files / downloads served to the player over loopback are only reachable while it plays.
        if (mpvPlayer != null) LocalMedia.server.unpublishAll()
        playerKeyHandler = null
        playerHideRunnable?.let { mainHandler.removeCallbacks(it) }
        playerHideRunnable = null
        val recorder = progressRecorder
        progressRecorder = null
        val extrasRelease = playerExtrasRelease
        playerExtrasRelease = null
        val p = mpvPlayer ?: return
        mpvPlayer = null
        runCatching {
            p.poll()
            recorder?.invoke()
            extrasRelease?.invoke()
        }
        p.release()
        refreshPipParams()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    // region picture-in-picture

    private fun inPipMode(): Boolean = Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode

    private fun canUsePlayerPip(): Boolean =
        Build.VERSION.SDK_INT >= 26 && !isAndroidTv() &&
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** Leaving the app now should shrink the player into a PiP window. */
    private fun wantsAutoPip(): Boolean {
        val p = mpvPlayer ?: return false
        return canUsePlayerPip() && !suppressAutoPip && !pickingDocument && castSession == null &&
            prefs.getBoolean("player_auto_pip", true) && p.fileLoaded && !p.paused && !p.eofReached
    }

    private fun enterPlayerPip(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || !canUsePlayerPip() || mpvPlayer == null) return false
        return runCatching { enterPictureInPictureMode(playerPipParams()) }.getOrDefault(false)
    }

    /** Re-sends the PiP parameters (aspect ratio, play/pause action, API 31+ auto-enter) after a state change. */
    private fun refreshPipParams() {
        if (Build.VERSION.SDK_INT < 26 || !canUsePlayerPip()) return
        runCatching { setPictureInPictureParams(playerPipParams()) }
    }

    @android.annotation.TargetApi(26)
    private fun playerPipParams(): android.app.PictureInPictureParams {
        val p = mpvPlayer
        val playing = p != null && p.fileLoaded && !p.paused
        val b = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(playerPipAspect())
            .setActions(if (p != null) pipActions(playing) else emptyList())
        if (Build.VERSION.SDK_INT >= 31) {
            b.setSeamlessResizeEnabled(false) // video: let the system cross-fade instead of stretching frames
            b.setAutoEnterEnabled(wantsAutoPip())
        }
        return b.build()
    }

    /** The video's own shape, clamped to what PiP allows (between 1:2.39 and 2.39:1). */
    private fun playerPipAspect(): android.util.Rational {
        val tracks = mpvPlayer?.tracks.orEmpty()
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
    private fun pipActions(playing: Boolean): List<android.app.RemoteAction> {
        ensurePipReceiver()
        val intent = Intent(ACTION_PIP_TOGGLE).setPackage(packageName)
        val pi = android.app.PendingIntent.getBroadcast(
            this, 7301, intent,
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        val icon = android.graphics.drawable.Icon.createWithResource(this, if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        val label = AppI18n.t(if (playing) "Pause" else "Play")
        return listOf(android.app.RemoteAction(icon, label, label, pi))
    }

    private fun ensurePipReceiver() {
        if (pipReceiver != null) return
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                if (intent?.action != ACTION_PIP_TOGGLE) return
                mpvPlayer?.togglePause()
                refreshPipParams()
            }
        }
        val filter = android.content.IntentFilter(ACTION_PIP_TOGGLE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(r, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(r, filter)
        }
        pipReceiver = r
    }

    // endregion

    // region share & cast

    /** What a cast receiver opens: a LAN-reachable [url] (often through [CastRelay]) and its MIME type. */
    private class CastTarget(val url: String, val mime: String, val relay: CastRelay?)

    private fun castMime(nameOrUrl: String): String {
        val path = nameOrUrl.substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") || "/master.m3u8" in path || "/main.m3u8" in path -> "application/x-mpegURL"
            path.endsWith(".mpd") -> "application/dash+xml"
            else -> TorrentStreamer.mimeFor(path).takeIf { it != "application/octet-stream" } ?: "video/mp4"
        }
    }

    private fun isLoopbackUrl(u: String): Boolean {
        val host = runCatching { Uri.parse(u).host }.getOrNull()?.lowercase() ?: return false
        return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
    }

    /**
     * Makes [rawUrl] reachable by a receiver on the LAN. [direct] (Jellyfin with api_key) needs nothing; loopback
     * URLs, local documents / files and streams needing request [headers] go through a [CastRelay]. Main thread.
     */
    private fun prepareCastTarget(rawUrl: String, headers: List<String>, direct: String?, fileName: String): CastTarget? {
        if (direct != null) return CastTarget(direct, castMime(direct), null)
        val name = fileName.ifBlank { Uri.parse(rawUrl).lastPathSegment.orEmpty() }
        fun relay(target: String, hdrs: List<String>): CastTarget? {
            val r = CastRelay.start(target, hdrs, name) ?: run {
                toast(AppI18n.t("Connect to Wi‑Fi to cast"))
                return null
            }
            return CastTarget(r.url, castMime(name.ifBlank { target }), r)
        }
        return when {
            LocalMedia.isContent(rawUrl) -> {
                val loop = LocalMedia.mpvUrl(this, rawUrl, true) ?: run {
                    toast(AppI18n.t("Couldn't open this file for casting"))
                    return null
                }
                relay(loop, emptyList())
            }
            LocalMedia.isFile(rawUrl) -> relay(Uri.parse(rawUrl).path.orEmpty(), emptyList())
            rawUrl.startsWith("/") -> relay(rawUrl, emptyList())
            isLoopbackUrl(rawUrl) -> relay(rawUrl, headers)
            headers.isNotEmpty() -> relay(rawUrl, headers)
            else -> CastTarget(rawUrl, castMime(name.ifBlank { rawUrl }), null)
        }
    }

    /** Ends the cast (asking the receiver to stop when [sendStop]) and its relay. */
    private fun stopCasting(sendStop: Boolean) {
        val s = castSession
        val r = castRelay
        castSession = null
        castRelay = null
        if (s == null && r == null) return
        s?.onEnded = null
        Thread({
            runCatching { if (sendStop) s?.stop() else s?.close() }
            r?.stop()
        }, "cosmistream-cast-stop").apply { isDaemon = true; start() }
    }

    private fun castIo(block: () -> Unit) {
        Thread({ runCatching(block) }, "cosmistream-cast-io").apply { isDaemon = true; start() }
    }

    /** Lists receivers of [kind] found on the network (live-updating), plus manual IP entry. */
    private fun pickCastDevice(kind: CastKind, onPick: (CastDevice) -> Unit) {
        val discovery = CastDiscovery(this, listOf(kind))
        val enterIp = AppI18n.t("Enter IP address…")
        val labels = ArrayList<String>().apply { add(enterIp) }
        val devices = ArrayList<CastDevice>()
        val adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val searching = AppI18n.t("Searching for devices…")
        val dialog = AlertDialog.Builder(this)
            .setTitle("${kind.label} · $searching")
            .setAdapter(adapter) { _, which ->
                if (which == 0) promptCastIp(kind, onPick) else devices.getOrNull(which - 1)?.let(onPick)
            }
            .setNegativeButton(AppI18n.t("Cancel"), null)
            .create()
        discovery.onChanged = { list ->
            devices.clear()
            devices.addAll(list)
            labels.clear()
            labels.add(enterIp)
            list.forEach { labels.add("${it.name}  ·  ${it.host}") }
            adapter.notifyDataSetChanged()
        }
        dialog.setOnDismissListener { discovery.stop() }
        dialog.show()
        discovery.start()
        mainHandler.postDelayed({
            if (dialog.isShowing) {
                dialog.setTitle(if (devices.isEmpty()) "${kind.label} · ${AppI18n.t("No devices found")}" else kind.label)
            }
        }, 6_000L)
    }

    private fun promptCastIp(kind: CastKind, onPick: (CastDevice) -> Unit) {
        val input = EditText(this).apply {
            hint = "192.168.1.20" + if (kind == CastKind.FCAST) ":46899" else ":8009"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("${kind.label} · ${AppI18n.t("Enter IP address…")}")
            .setView(box)
            .setPositiveButton(AppI18n.t("Connect")) { _, _ ->
                val raw = input.text.toString().trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
                if (raw.isEmpty()) return@setPositiveButton
                val host = raw.substringBefore(':')
                val port = raw.substringAfter(':', "").toIntOrNull()?.takeIf { it in 1..65535 } ?: kind.defaultPort
                onPick(CastDevice(host, host, port, kind))
            }
            .setNegativeButton(AppI18n.t("Cancel"), null)
            .show()
    }

    /**
     * Connects to [device] and plays [rawUrl] there from [startMs]; local playback is paused (not released) so the
     * user can come back. [onPlayHere] resumes the local player at the receiver's position.
     */
    private fun startCasting(
        device: CastDevice, rawUrl: String, headers: List<String>, direct: String?, fileName: String,
        title: String, startMs: Long, onPlayHere: (Long) -> Unit
    ) {
        stopCasting(sendStop = true)
        val target = prepareCastTarget(rawUrl, headers, direct, fileName) ?: return
        if (device.kind == CastKind.CHROMECAST && (fileName.lowercase().endsWith(".mkv") || target.mime == "video/x-matroska")) {
            Toast.makeText(this, AppI18n.t("Chromecast may not play MKV files; pick an MP4 source if it fails"), Toast.LENGTH_LONG).show()
        }
        val progress = AlertDialog.Builder(this)
            .setTitle("${AppI18n.t("Connecting to")} ${device.name}…")
            .setMessage(AppI18n.t("Starting playback on the receiver…"))
            .setCancelable(false)
            .create()
        progress.show()
        val startSec = startMs / 1000.0
        castIo {
            val result = runCatching {
                when (device.kind) {
                    CastKind.CHROMECAST -> ChromecastSession.start(device, target.url, target.mime, title, startSec)
                    CastKind.FCAST -> FCastSession.start(device, target.url, target.mime, startSec, emptyMap())
                }
            }
            mainHandler.post {
                runCatching { progress.dismiss() }
                val s = result.getOrNull()
                if (s == null || isFinishing || isDestroyed) {
                    target.relay?.stop()
                    s?.close()
                    if (s == null) {
                        val why = result.exceptionOrNull()?.message ?: ""
                        Toast.makeText(this, AppI18n.t("Couldn't start casting") + if (why.isNotBlank()) "\n$why" else "", Toast.LENGTH_LONG).show()
                    }
                    return@post
                }
                castSession = s
                castRelay = target.relay
                s.onEnded = { msg ->
                    mainHandler.post {
                        if (castSession === s) {
                            Toast.makeText(this, msg ?: AppI18n.t("Casting finished"), Toast.LENGTH_SHORT).show()
                            stopCasting(sendStop = false)
                        }
                    }
                }
                mpvPlayer?.pause()
                refreshPipParams()
                showCastControls(s, onPlayHere)
            }
        }
    }

    /** "Casting to …" remote: ±30 s, play / pause, stop, or continue playing on this device. */
    private fun showCastControls(s: CastSession, onPlayHere: (Long) -> Unit) {
        val status = TextView(this).apply {
            textSize = 15f
            setPadding(dp(4), dp(4), dp(4), dp(12))
        }
        fun button(label: String, onClick: () -> Unit) = android.widget.Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        }
        val playPause = button(AppI18n.t("Pause")) {}
        val row = hbox().apply { gravity = Gravity.CENTER }
        row.addView(button("−30 s") { castIo { s.seek((s.positionSec - 30).coerceAtLeast(0.0)) } }, lp(0, WRAP) { weight = 1f })
        row.addView(playPause, lp(0, WRAP) { weight = 1.3f; marginStart = dp(6); marginEnd = dp(6) })
        row.addView(button("+30 s") { castIo { s.seek(s.positionSec + 30) } }, lp(0, WRAP) { weight = 1f })
        playPause.setOnClickListener { castIo { if (s.paused) s.play() else s.pause() } }
        val body = vbox().apply {
            setPadding(dp(20), dp(12), dp(20), 0)
            addView(status, lp(MATCH, WRAP))
            addView(row, lp(MATCH, WRAP))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("${AppI18n.t("Casting to")} ${s.device.name}")
            .setView(body)
            .setPositiveButton(AppI18n.t("Close"), null)
            .setNegativeButton(AppI18n.t("Stop casting")) { _, _ -> if (castSession === s) stopCasting(sendStop = true) }
            .setNeutralButton(AppI18n.t("Play here")) { _, _ ->
                val at = s.positionSec
                if (castSession === s) stopCasting(sendStop = true)
                if (at >= 0) onPlayHere((at * 1000).toLong())
            }
            .create()
        val ticker = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                if (castSession !== s) {
                    runCatching { dialog.dismiss() }
                    return
                }
                val pos = s.positionSec
                val dur = s.durationSec
                val where = if (pos < 0) "--:--" else formatTime((pos * 1000).toLong()) +
                    if (dur > 0) " / " + formatTime((dur * 1000).toLong()) else ""
                status.text = "${s.device.kind.label} · ${AppI18n.t(if (s.paused) "Paused" else "Playing")} · $where"
                playPause.text = AppI18n.t(if (s.paused) "Play" else "Pause")
                mainHandler.postDelayed(this, 1_000L)
            }
        }
        dialog.setOnShowListener { mainHandler.post(ticker) }
        dialog.show()
    }

    private fun copyToClipboard(label: String, value: String, toastText: String) {
        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
        // Android 13+ shows its own "copied" confirmation.
        if (Build.VERSION.SDK_INT < 33) toast(AppI18n.t(toastText))
    }

    /** Opens Android's cast / wireless-display settings (Miracast screen mirroring is handled by the system). */
    private fun openScreenMirroring() {
        for (action in listOf("android.settings.CAST_SETTINGS", "android.settings.WIFI_DISPLAY_SETTINGS", android.provider.Settings.ACTION_SETTINGS)) {
            try {
                suppressAutoPip = true
                keepPlayerOnStop = true
                refreshPipParams()
                startActivity(Intent(action))
                return
            } catch (e: android.content.ActivityNotFoundException) {
                // try the next one
            } catch (e: SecurityException) {
                // try the next one
            }
        }
        suppressAutoPip = false
        keepPlayerOnStop = false
        toast(AppI18n.t("Screen mirroring isn't available on this device"))
    }

    /**
     * ACTION_VIEW chooser for another video app, with the extras MX Player / VLC / Just Player read (title, start
     * position, request headers). Local playback is paused and kept, so a loopback torrent stream stays reachable.
     */
    private fun justPlayerInstalled(): Boolean =
        runCatching { packageManager.getPackageInfo(JUST_PLAYER_PKG, 0); true }.getOrDefault(false)

    /**
     * Settings → Playback → "Dolby Vision & HDR10+ player" is "Ask each time": asks which engine plays this stream
     * before it loads. [onChoice] gets "exo" (in-app Media3 ExoPlayer engine), "builtin" (mpv / VLC) or "justplayer"
     * (offered when it's installed); "Remember my choice" stores it as the setting.
     */
    private fun askDolbyVisionEngine(onCancel: () -> Unit, onChoice: (String) -> Unit) {
        val remember = CheckBox(this).apply { text = AppI18n.t("Remember my choice") }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(this@CosmiStreamActivity).apply {
                text = AppI18n.t("The Dolby Vision engine plays it here with this device's Dolby Vision / HDR decoders (HDR10 when the device has no Dolby Vision decoder). mpv plays it as usual.")
            })
            addView(remember)
        }
        var answered = false
        fun choose(choice: String) {
            if (answered) return
            answered = true
            if (remember.isChecked) prefs.edit().putString("dv_player", choice).apply()
            onChoice(choice)
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(AppI18n.t("This is a Dolby Vision / HDR10+ stream"))
            .setView(box)
            .setPositiveButton(AppI18n.t("Play with Dolby Vision engine")) { _, _ -> choose("exo") }
            .setNegativeButton(AppI18n.t("Play with mpv")) { _, _ -> choose("builtin") }
            .setOnCancelListener { if (!answered) { answered = true; onCancel() } }
        if (justPlayerInstalled()) builder.setNeutralButton(AppI18n.t("Just Player (external)")) { _, _ -> choose("justplayer") }
        builder.show()
    }

    /** Just Player isn't installed: its store page (Play / F-Droid via market://), else its GitHub releases. */
    private fun offerJustPlayer() {
        toast(AppI18n.t("Just Player isn't installed — opening its page"))
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$JUST_PLAYER_PKG"))
        if (runCatching { startActivity(market) }.isFailure) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/moneytoo/Player/releases"))) }
        }
    }

    private fun openInExternalPlayer(
        url0: String, title: String, positionMs: Long, durationMs: Long, headers: List<String>,
        /** Open this app directly (no chooser) and read its MX-style result: Just Player. */
        pkg: String? = null,
        resultItem: ShowItem? = null,
        onDone: (() -> Unit)? = null
    ) {
        var url = url0
        var relay: CastRelay? = null
        if (pkg != null && headers.isNotEmpty() && (url.startsWith("http://") || url.startsWith("https://"))) {
            // Just Player can't send custom request headers: a local relay adds them.
            relay = CastRelay.start(url, headers, Uri.parse(url).lastPathSegment.orEmpty())
            if (relay != null) url = relay.url
        }
        val uri: Uri = when {
            LocalMedia.isFile(url) || url.startsWith("/") -> {
                val f = File(if (url.startsWith("/")) url else Uri.parse(url).path.orEmpty())
                runCatching { androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f) }.getOrNull() ?: run {
                    toast(AppI18n.t("This file can't be shared with other apps"))
                    return
                }
            }
            else -> Uri.parse(url)
        }
        val mime = when {
            uri.scheme == "content" -> contentResolver.getType(uri)?.takeIf { it.startsWith("video/") || it.startsWith("audio/") } ?: "video/*"
            else -> "video/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            putExtra("title", title)
            putExtra("position", positionMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
            putExtra("from_start", false)
            if (durationMs > 0) putExtra("extra_duration", durationMs)
            if (headers.isNotEmpty()) {
                val flat = ArrayList<String>()
                for (h in headers) {
                    val k = h.substringBefore(':').trim()
                    if (k.isEmpty()) continue
                    flat += k
                    flat += h.substringAfter(':', "").trim()
                }
                putExtra("headers", flat.toTypedArray())
            }
            if (uri.scheme == "content") addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        mpvPlayer?.pause()
        suppressAutoPip = true
        keepPlayerOnStop = true
        refreshPipParams()
        if (pkg != null) {
            intent.setPackage(pkg)
            intent.putExtra("return_result", true)
            try {
                justPlayerItem = resultItem
                justPlayerRelay = relay
                justPlayerDone = onDone
                justPlayerResult.launch(intent)
            } catch (e: android.content.ActivityNotFoundException) {
                justPlayerItem = null
                justPlayerRelay = null
                justPlayerDone = null
                relay?.let { r -> Thread({ runCatching { r.stop() } }, "cosmistream-jp-relay").apply { isDaemon = true; start() } }
                suppressAutoPip = false
                keepPlayerOnStop = false
                offerJustPlayer()
            }
            return
        }
        try {
            startActivity(Intent.createChooser(intent, AppI18n.t("Open with")))
        } catch (e: android.content.ActivityNotFoundException) {
            suppressAutoPip = false
            keepPlayerOnStop = false
            toast(AppI18n.t("No app can open this stream"))
        }
    }

    // endregion

    private fun stopPlayerTick() {
        playerTickRunnable?.let { mainHandler.removeCallbacks(it) }
        playerTickRunnable = null
    }

    // endregion

    // region local files & downloads

    /** "Open with" (video file / link), stremio:// add-on link, or a download notification. */
    private fun isExternalIntent(intent: Intent): Boolean = when (intent.action) {
        Downloads.ACTION_OPEN, Downloads.ACTION_SHOW -> true
        Intent.ACTION_VIEW -> intent.data?.scheme?.lowercase() in setOf("content", "file", "http", "https", "stremio")
        else -> false
    }

    private fun handleExternalIntent(intent: Intent) {
        when (intent.action) {
            Downloads.ACTION_OPEN -> {
                val id = intent.getStringExtra(Downloads.EXTRA_ID)
                if (id != null && Downloads.get(id)?.state == DlState.COMPLETED) playDownload(id) { renderDownloads { renderShell() } }
                else renderDownloads { renderShell() }
            }
            Downloads.ACTION_SHOW -> renderDownloads { renderShell() }
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                val raw = uri.toString()
                val scheme = uri.scheme?.lowercase()
                if (scheme == "stremio") {
                    val imdb = Regex("\\b(tt\\d{5,10})\\b").find(raw)?.groupValues?.get(1)
                    if (imdb != null && !raw.contains("manifest.json", ignoreCase = true)) {
                        openDetailsView(itemForId(imdb))
                    } else {
                        val manifest = AddonMarketplace.normalizeManifestUrl(raw)
                        if (manifest != null) promptInstallAddon(manifest)
                        else Toast.makeText(this, "Invalid Stremio add-on link", Toast.LENGTH_LONG).show()
                    }
                } else if (scheme == "https" && raw.substringBefore('?').endsWith("/manifest.json", ignoreCase = true)) {
                    promptInstallAddon(raw)
                } else if (scheme == "http" || scheme == "https") {
                    // Links from a browser / another app: confirm the host before contacting it.
                    confirmExternalLink(uri)
                } else {
                    if (scheme == "file") {
                        val p = uri.path
                        val ownDir = runCatching { File(applicationInfo.dataDir).canonicalPath }.getOrNull()
                        val targetCanon = p?.let { runCatching { File(it).canonicalPath }.getOrNull() }
                        if (ownDir != null && targetCanon != null && (targetCanon == ownDir || targetCanon.startsWith(ownDir + File.separator))) {
                            Toast.makeText(this, "Refusing to open private app file", Toast.LENGTH_SHORT).show()
                            return
                        }
                    } else if (scheme == "content" && uri.authority.equals("$packageName.files", ignoreCase = true)) {
                        Toast.makeText(this, "Refusing to open internal app provider URI", Toast.LENGTH_SHORT).show()
                        return
                    }
                    // A grant from "Open with" can sometimes be made persistent (only when the sender allowed it).
                    val persisted = scheme == "content" &&
                        (intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0 && LocalMedia.persistRead(this, uri)
                    openLocalMedia(uri, persisted)
                }
            }
        }
        // Handled once: a configuration change or Back must not replay it.
        intent.action = Intent.ACTION_MAIN
        intent.data = null
    }

    /** Asks before playing an http(s) video link handed over by another app (shows the host it will contact). */
    private fun confirmExternalLink(uri: Uri) {
        val host = uri.host?.takeIf { it.isNotBlank() } ?: "unknown host"
        val insecure = uri.scheme.equals("http", ignoreCase = true)
        AlertDialog.Builder(this)
            .setTitle("Play this link?")
            .setMessage(
                "Another app asked CosmiStream to play a video from:\n\n$host\n\n" +
                    (if (insecure) "This link is not encrypted (http).\n\n" else "") +
                    "Only continue if you trust this source. The server will see your IP address."
            )
            .setPositiveButton("Play") { _, _ -> openLocalMedia(uri, false) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Confirms installing a Stremio add-on received from a browser stremio:// or manifest.json link. */
    private fun promptInstallAddon(manifestUrl: String) {
        if (manifestUrl in customAddonUrls) {
            Toast.makeText(this, "That add-on is already installed.", Toast.LENGTH_SHORT).show()
            activeTab = Tab.SETTINGS
            settingsPage = PAGE_SOURCES
            renderShell()
            return
        }
        val box = vbox().apply { setPadding(dp(22), dp(12), dp(22), dp(4)) }
        val nameView = text("Loading add-on manifest…", 16f, textColor(), tfBold)
        val descView = text(manifestUrl, 13f, mutedColor(), tfRegular).apply {
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.15f)
        }
        box.addView(nameView)
        box.addView(descView)
        var resolvedName: String? = null
        val dlg = AlertDialog.Builder(this)
            .setTitle("Install Stremio Add-on")
            .setView(box)
            .setPositiveButton("Install") { _, _ ->
                activeTab = Tab.SETTINGS
                settingsPage = PAGE_SOURCES
                installCustomAddon(manifestUrl, resolvedName)
                renderShell()
            }
            .setNegativeButton("Cancel", null)
            .show()
        runNet {
            val res = runCatching { AddonMarketplace.fetchManifestSummary(manifestUrl) }
            mainHandler.post {
                if (isDestroyed || !dlg.isShowing) return@post
                res.onSuccess { m ->
                    resolvedName = m.name
                    nameView.text = if (m.version.isNotEmpty()) "${m.name}  v${m.version}" else m.name
                    val meta = buildString {
                        if (m.description.isNotEmpty()) append(m.description).append("\n\n")
                        if (m.resources.isNotEmpty()) append("Provides: ").append(m.resources.joinToString(", ")).append("\n")
                        append(manifestUrl)
                    }
                    descView.text = meta
                }.onFailure { err ->
                    nameView.text = runCatching { Uri.parse(manifestUrl).host }.getOrNull() ?: "Custom add-on"
                    descView.text = "$manifestUrl\n\nCouldn't preview manifest (${err.message ?: "network error"}). You can still install it."
                }
            }
        }
    }

    /**
     * Opens the system file picker when available; if no real local file picker exists on this device
     * (e.g. Android TV or stripped AOSP builds), automatically opens CosmiStream's own built-in file picker.
     */
    private fun openDocument(
        types: Array<String>,
        title: String = AppI18n.t("Open file"),
        extraExtensions: Set<String> = emptySet(),
        onPicked: (Uri) -> Unit
    ) {
        val openBuiltIn = {
            AndroidFilePicker.showOpenFile(this, title, types, filePickerColors(), extraExtensions, onPicked)
        }
        if (!AndroidFilePicker.hasSystemOpenDocument(this, types)) {
            openBuiltIn()
            return
        }
        onDocumentPicked = { uri -> if (uri != null) onPicked(uri) }
        pickingDocument = true
        try {
            pickDocument.launch(types)
        } catch (_: Exception) {
            pickingDocument = false
            onDocumentPicked = null
            openBuiltIn()
        }
    }

    private fun pickVideoFile() {
        openDocument(LocalMedia.VIDEO_MIME_TYPES, title = AppI18n.t("Open video file")) { uri ->
            openLocalMedia(uri, LocalMedia.persistRead(this, uri))
        }
    }

    /** Plays a local document / file / link in the player, resuming where it was left (Recent files). */
    private fun openLocalMedia(uri: Uri, persisted: Boolean, onExit: () -> Unit = { renderShell() }) {
        val key = uri.toString()
        val name = LocalMedia.displayName(this, uri)
        val old = recentFiles.firstOrNull { it.uri == key }
        saveRecent(RecentFiles.upsert(recentFiles, RecentFile(key, name, old?.positionMs ?: 0L, old?.durationMs ?: 0L,
            System.currentTimeMillis(), persisted)))
        val sub = when (uri.scheme?.lowercase()) {
            "http", "https" -> uri.host ?: "Link"
            else -> "Local file"
        }
        openPlayer(name, sub, key, null, startPositionMs = old?.resumeMs ?: 0L,
            onProgress = { pos, dur -> saveRecent(RecentFiles.withProgress(recentFiles, key, pos, dur, System.currentTimeMillis())) },
            onExit = onExit)
    }

    private fun saveRecent(list: List<RecentFile>) {
        for (gone in RecentFiles.dropped(recentFiles, list)) {
            if (gone.persisted) LocalMedia.releaseRead(this, Uri.parse(gone.uri))
        }
        recentFiles = list
        prefs.edit().putString("recent_files", RecentFiles.encode(list)).apply()
    }

    /** Library: Open file / Downloads actions and the Recent files list. */
    private fun buildLocalSection(body: LinearLayout) {
        val actions = hbox().apply { setPadding(dp(20), dp(2), dp(20), dp(6)) }
        actions.addView(pill("Open file", primary = false) { pickVideoFile() }.apply { contentDescription = "Open a video file" })
        val active = Downloads.list().count { it.state.isActive }
        actions.addView(pill(if (active > 0) "Downloads · $active" else "Downloads", primary = false) {
            renderDownloads { renderShell() }
        }, lp(WRAP, WRAP) { marginStart = dp(10) })
        body.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(actions)
        })
        if (recentFiles.isEmpty()) return
        body.addView(sectionTitle("Recent files", "Clear") {
            AlertDialog.Builder(this)
                .setTitle("Clear recent files?")
                .setMessage("The files themselves aren't touched.")
                .setPositiveButton("Clear") { _, _ -> saveRecent(emptyList()); renderShell() }
                .setNegativeButton("Cancel", null)
                .show()
        })
        val list = vbox().apply { setPadding(dp(12), 0, dp(12), 0) }
        for (rf in recentFiles.take(8)) {
            val row = hbox().apply {
                background = interactiveBg(Color.TRANSPARENT, 14)
                setPadding(dp(12), dp(10), dp(4), dp(10))
            }
            row.addView(iconTile(R.drawable.ic_movie, 40))
            val col = vbox().apply { setPadding(dp(14), 0, dp(8), 0) }
            col.addView(text(rf.name, 15.5f, textColor(), tfMedium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
            val where = if (rf.uri.startsWith("http")) (Uri.parse(rf.uri).host ?: "Link") else "Local file"
            val detail = if (rf.resumeMs > 0L) "Resume at ${formatTime(rf.resumeMs)} · ${rf.percent}% · $where" else where
            col.addView(text(detail, 13f, mutedColor(), tfRegular).apply { setPadding(0, dp(3), 0, 0) })
            row.addView(col, lp(0, WRAP) { weight = 1f })
            clickable(row) { openLocalMedia(Uri.parse(rf.uri), rf.persisted) }
            row.contentDescription = "Play ${rf.name}"
            val remove = FrameLayout(this).apply {
                background = interactiveBg(Color.TRANSPARENT, 999)
                addView(icon(R.drawable.ic_close, 20, mutedColor()), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                contentDescription = "Remove ${rf.name} from recent files"
            }
            clickable(remove) {
                saveRecent(RecentFiles.remove(recentFiles, rf.uri))
                renderShell()
            }
            val line = hbox()
            line.addView(row, lp(0, WRAP) { weight = 1f })
            line.addView(remove, lp(dp(44), dp(44)) { marginStart = dp(4) })
            list.addView(line, lp(MATCH, WRAP) { bottomMargin = dp(2) })
        }
        body.addView(list)
    }

    private fun downloadsSummary(): String {
        val all = Downloads.list()
        val active = all.count { it.state.isActive }
        val done = all.count { it.state == DlState.COMPLETED }
        return when {
            active > 0 -> "$active in progress" + if (done > 0) " · $done downloaded" else ""
            done > 0 -> "$done downloaded"
            else -> if (Downloads.wifiOnly()) "Wi-Fi only" else "Any network"
        }
    }

    /** Plays finished download [id] (or a torrent while it downloads) and remembers the position. */
    private fun playDownload(id: String, onExit: () -> Unit) {
        val r = Downloads.get(id) ?: return
        val url = Downloads.playableUrl(id)
        if (url == null) {
            Toast.makeText(this, if (r.state == DlState.COMPLETED) "The downloaded file is missing" else "Nothing to play yet", Toast.LENGTH_SHORT).show()
            return
        }
        val start = if (r.positionMs >= 5_000L && (r.durationMs <= 0L || r.positionMs < r.durationMs - 15_000L)) r.positionMs else 0L
        openPlayer(r.title, r.subtitle.ifBlank { if (r.state == DlState.COMPLETED) "Downloaded" else "Downloading" }, url, null,
            startPositionMs = start, onProgress = { pos, dur -> Downloads.setPosition(id, pos, dur) }, onExit = onExit)
    }

    private fun downloadStatus(r: DownloadRecord): String {
        val live = Downloads.live(r.id)
        val parts = ArrayList<String>()
        val size = when {
            r.totalBytes > 0 -> "${formatBytes(r.doneBytes)} of ${formatBytes(r.totalBytes)}"
            r.doneBytes > 0 -> formatBytes(r.doneBytes)
            else -> null
        }
        val peers = if (r.isTorrent && live != null && live.peers >= 0) "${live.peers} peers (${live.seeds.coerceAtLeast(0)} seeds)" else null
        when (r.state) {
            DlState.DOWNLOADING -> {
                live?.stage?.let { parts += it }
                if (r.totalBytes > 0) parts += "${r.percent}%"
                size?.let { parts += it }
                val rate = live?.bytesPerSec ?: 0L
                if (rate > 0) parts += DownloadService.rateText(rate)
                DownloadMath.formatEta(DownloadMath.etaSeconds(r.totalBytes, r.doneBytes, rate)).takeIf { it.isNotEmpty() }?.let { parts += "$it left" }
                peers?.let { parts += it }
            }
            DlState.QUEUED -> { parts += "Queued"; size?.let { parts += it } }
            DlState.WAITING_NETWORK -> { parts += Downloads.waitingReason(); size?.let { parts += it } }
            DlState.PAUSED -> { parts += "Paused"; if (r.totalBytes > 0) parts += "${r.percent}%"; size?.let { parts += it } }
            DlState.FAILED -> parts += "Failed" + (r.error?.let { ": $it" } ?: "")
            DlState.COMPLETED -> {
                if (Downloads.isSeeding(r.id)) {
                    parts += "Seeding"
                    parts += "↑ " + DownloadService.rateText(live?.uploadBytesPerSec ?: 0L)
                    peers?.let { parts += it }
                } else {
                    parts += "Downloaded"
                }
                if (r.totalBytes > 0) parts += formatBytes(r.totalBytes)
                if (r.exportedUri != null) parts += "in Movies"
            }
        }
        return parts.joinToString(" · ")
    }

    /**
     * Downloads screen: one card per download with progress, size, speed, ETA and its actions. Progress updates in
     * place; the list is rebuilt (keeping D-pad focus) only when a download's state changes.
     */
    private fun renderDownloads(onExit: () -> Unit) {
        resetTransientState()
        screenTag = TAG_DOWNLOADS
        rerender = { renderDownloads(onExit) }
        applySystemBarAppearance(lightContent = !isLight(bgColor()))

        val root = FrameLayout(this).apply { setBackgroundColor(bgColor()) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true }
        val body = vbox().apply { setPadding(0, 0, 0, bottomInset + dp(24)) }
        pageHeader(body, "Downloads", showBack = true) { onExit() }
        val summary = text("", 13.5f, mutedColor(), tfMedium).apply { setPadding(dp(24), 0, dp(24), dp(10)) }
        body.addView(summary)
        val top = hbox().apply { setPadding(dp(20), 0, dp(20), dp(8)) }
        top.addView(pill("Open file", primary = false) { pickVideoFile() })
        top.addView(pill("Settings", primary = false) {
            activeTab = Tab.SETTINGS
            settingsPage = PAGE_DOWNLOADS
            renderShell()
        }, lp(WRAP, WRAP) { marginStart = dp(10) })
        body.addView(top)
        val list = vbox().apply { setPadding(dp(16), dp(4), dp(16), 0) }
        body.addView(list)

        class RowViews(val bar: ProgressBar, val status: TextView)
        val rows = HashMap<String, RowViews>()
        var lastKey: String? = null

        fun action(label: String, primary: Boolean, tag: String, onClick: () -> Unit): View =
            pill(label, primary, onClick).apply {
                this.tag = tag
                textSize = 14f
                setPadding(dp(16), dp(9), dp(16), dp(9))
            }

        fun buildRow(r: DownloadRecord): View {
            val card = vbox().apply {
                background = rounded(surfaceColor(), 18)
                setPadding(dp(16), dp(14), dp(16), dp(12))
            }
            card.addView(text(r.title, 16f, textColor(), tfBold).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            val meta = listOf(r.subtitle, r.source, if (r.isTorrent) "Torrent" else (r.fileName ?: "")).filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotEmpty()) card.addView(text(meta, 13f, mutedColor(), tfRegular).apply {
                setPadding(0, dp(3), 0, 0); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            })
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = r.percent
                isIndeterminate = r.state == DlState.DOWNLOADING && r.totalBytes <= 0
                progressTintList = ColorStateList.valueOf(accentColor())
                progressBackgroundTintList = ColorStateList.valueOf(withAlpha(textColor(), 40))
                visibility = if (r.state == DlState.COMPLETED) View.GONE else View.VISIBLE
            }
            card.addView(bar, lp(MATCH, dp(6)) { topMargin = dp(10) })
            val status = text(downloadStatus(r), 13f,
                if (r.state == DlState.FAILED) Color.parseColor("#FF6B6B") else blend(mutedColor(), textColor(), 0.3f), tfMedium).apply {
                setPadding(0, dp(8), 0, 0)
            }
            card.addView(status)
            rows[r.id] = RowViews(bar, status)

            val buttons = hbox().apply { setPadding(0, dp(10), 0, 0) }
            fun add(v: View) = buttons.addView(v, lp(WRAP, WRAP) { marginEnd = dp(8) })
            val canPlay = r.state == DlState.COMPLETED || (r.isTorrent && r.state == DlState.DOWNLOADING && r.fileName != null)
            if (canPlay) add(action(if (r.state == DlState.COMPLETED) "Play" else "Play now", true, "dl:${r.id}:play") {
                playDownload(r.id) { renderDownloads(onExit) }
            })
            when (r.state) {
                DlState.DOWNLOADING, DlState.QUEUED, DlState.WAITING_NETWORK ->
                    add(action("Pause", false, "dl:${r.id}:pause") { Downloads.pause(r.id) })
                DlState.PAUSED -> add(action("Resume", !canPlay, "dl:${r.id}:resume") { Downloads.resume(r.id) })
                DlState.FAILED -> add(action("Retry", true, "dl:${r.id}:resume") { Downloads.resume(r.id) })
                DlState.COMPLETED -> {
                    if (Downloads.isSeeding(r.id)) add(action("Stop seeding", false, "dl:${r.id}:seed") { Downloads.stopSeeding(r.id) })
                    if (r.exportedUri == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add(action("Move to Movies", false, "dl:${r.id}:export") { exportDownload(r) })
                    }
                }
            }
            add(action(if (r.state == DlState.COMPLETED) (if (r.exportedUri != null) "Remove" else "Delete") else "Cancel", false, "dl:${r.id}:delete") {
                confirmDeleteDownload(r)
            })
            card.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(buttons) })
            return card.apply { layoutParams = lp(MATCH, WRAP) { bottomMargin = dp(12) } }
        }

        fun refresh() {
            val all = Downloads.list()
            val key = all.joinToString("|") { "${it.id}:${it.state}:${Downloads.isSeeding(it.id)}:${it.exportedUri != null}:${it.fileName != null}" }
            if (key != lastKey) {
                lastKey = key
                val focusedTag = rootContainer.findFocus()?.tag as? String
                list.removeAllViews()
                rows.clear()
                if (all.isEmpty()) {
                    list.addView(emptyState(R.drawable.ic_download, "No downloads yet",
                        "Use the download button next to an add-on stream or on a Jellyfin movie or episode. Downloads continue in the background."))
                }
                all.forEach { list.addView(buildRow(it)) }
                // Same button again, else the same download's first button.
                val again = focusedTag?.let { t -> list.findViewWithTag<View>(t) ?: list.findViewWithTag<View>(t.substringBeforeLast(':') + ":play")
                    ?: list.findViewWithTag<View>(t.substringBeforeLast(':') + ":delete") }
                again?.requestFocus()
            } else {
                for (r in all) {
                    val v = rows[r.id] ?: continue
                    v.bar.isIndeterminate = r.state == DlState.DOWNLOADING && r.totalBytes <= 0
                    v.bar.progress = r.percent
                    v.status.text = downloadStatus(r)
                }
            }
            val active = all.count { it.state.isActive }
            summary.text = listOfNotNull(
                if (active > 0) "$active in progress" else null,
                if (Downloads.wifiOnly()) "Wi-Fi only" else "Any network",
                "Max ${Downloads.maxConcurrent()} at once"
            ).joinToString(" · ")
        }
        downloadsRefresh = { if (screenTag == TAG_DOWNLOADS) refresh() }
        refresh()

        scroll.addView(body)
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        backAction = { onExit() }
        rootContainer.removeAllViews()
        rootContainer.addView(root)
        (list.findViewWithTag<View>(Downloads.list().firstOrNull()?.let { "dl:${it.id}:play" }) ?: top.getChildAt(0)).requestFocus()
    }

    private fun confirmDeleteDownload(r: DownloadRecord) {
        val finished = r.state == DlState.COMPLETED
        val (title, message, button) = when {
            r.exportedUri != null -> Triple("Remove from Downloads?", "The file stays in your Movies folder.", "Remove")
            finished -> Triple("Delete download?", "\"${r.title}\" is deleted from this device.", "Delete")
            else -> Triple("Cancel download?", "What has been downloaded so far is deleted.", "Cancel download")
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(button) { _, _ -> Downloads.delete(r.id) }
            .setNegativeButton(if (finished) "Keep" else "Keep downloading", null)
            .show()
    }

    /** Moves a finished file to the shared Movies collection (MediaStore) in the background. */
    private fun exportDownload(r: DownloadRecord) {
        Toast.makeText(this, "Moving \"${r.title}\" to Movies…", Toast.LENGTH_SHORT).show()
        Thread({
            val err = runCatching { Downloads.exportToMovies(r.id) }.getOrElse { it.message ?: "Couldn't move the file" }
            mainHandler.post {
                if (isDestroyed) return@post
                Toast.makeText(this, err ?: "Moved to Movies/CosmiStream", Toast.LENGTH_SHORT).show()
            }
        }, "cosmistream-export").start()
    }

    private fun onDownloadsSettingsPage(): Boolean = screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_DOWNLOADS

    private fun buildDownloadsSettingsPage(body: LinearLayout) {
        body.addView(group(listOf(
            row("Open downloads", downloadsSummary(), R.drawable.ic_download, trailing = chevron()) {
                renderDownloads { renderShell() }
            }
        ), hasIcons = true))
        body.addView(groupLabel("Network"))
        val maxValue = valueText(Downloads.maxConcurrent().toString())
        body.addView(group(listOf(
            toggleRow("Wi-Fi only", "Pause downloads on mobile data and metered networks", Downloads.PREF_WIFI_ONLY, true) {
                Downloads.settingsChanged()
            },
            row("Downloads at the same time", "Others wait in the queue", trailing = maxValue) {
                val options = listOf("1", "2", "3")
                choose("Downloads at the same time", options, Downloads.maxConcurrent().toString()) { i ->
                    prefs.edit().putInt(Downloads.PREF_MAX_CONCURRENT, i + 1).apply()
                    (maxValue as TextView).text = options[i]
                    Downloads.settingsChanged()
                }
            },
            toggleRow("Seed after download", "Keep sharing finished torrents while downloads run. Uses upload bandwidth; " +
                "your IP address stays visible to peers.", Downloads.PREF_SEED, false) {
                Downloads.settingsChanged()
            }
        ), hasIcons = false))
        body.addView(groupLabel("Storage"))
        val used = valueText("…")
        body.addView(group(listOf(
            row("Storage used", "Downloads are kept in the app's own folder; uninstalling the app deletes them. " +
                "Use \"Move to Movies\" to keep a file.", trailing = used),
            row("Delete finished downloads", "Removes downloaded files from this device") {
                AlertDialog.Builder(this)
                    .setTitle("Delete finished downloads?")
                    .setMessage("Files already moved to Movies stay there.")
                    .setPositiveButton("Delete") { _, _ ->
                        val n = Downloads.clearFinished()
                        Toast.makeText(this, if (n == 0) "Nothing to delete" else "Deleted $n download${if (n == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
                        mainHandler.postDelayed({ if (onDownloadsSettingsPage()) renderShell() }, 600L)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        ), hasIcons = false))
        body.addView(text(Downloads.baseDir(this).path, 12f, mutedColor(), tfRegular).apply { setPadding(dp(24), dp(10), dp(24), 0) })
        val app = applicationContext
        try {
            executor.execute {
                val bytes = runCatching { Downloads.storageUsed(app) }.getOrDefault(0L)
                mainHandler.post { if (onDownloadsSettingsPage() && used.isAttachedToWindow) (used as TextView).text = formatBytes(bytes) }
            }
        } catch (e: RejectedExecutionException) {
            // Activity destroyed.
        }
    }

    // endregion

    // region trakt (android-integrations)

    // Sign-in state (main thread only): the authorize link shown for another device, and the code typed in.
    private var traktOob: String? = null
    private var traktCodeInput = ""
    private var traktFlowSerial = 0
    private var traktBusy = false
    private var traktStatus: Pair<String, Boolean>? = null
    private var traktSection: LinearLayout? = null
    private var traktHomeSection: LinearLayout? = null
    private var traktSyncing = false
    private val traktHomeRefresh = Runnable { traktHomeSection?.takeIf { it.isAttachedToWindow }?.let { s -> rebuildKeepingFocus(s) { buildTraktHomeContent(s) } } }

    private val traktSyncMinMs = 10 * 60_000L

    private fun onTraktPage(): Boolean = screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_TRACKERS

    private fun traktSignedIn(): Boolean = Trakt.isSignedIn(this)

    /** App start: sync when signed in and the last sync is older than a few minutes. */
    private fun traktOnAppStart() {
        if (traktSignedIn() && System.currentTimeMillis() - Trakt.lastSync(this) > traktSyncMinMs) traktSync(interactive = false)
        if (Trackers.anyConnected(this) && System.currentTimeMillis() - Trackers.lastSync(this) > traktSyncMinMs) trackersSync(interactive = false)
    }

    private var trackersSyncing = false
    private var trackersStatus: Pair<String, Boolean>? = null
    private var trackersSection: LinearLayout? = null

    private fun onTrackersPage(): Boolean = screenTag == TAG_SHELL && activeTab == Tab.SETTINGS && settingsPage == PAGE_TRACKERS

    private fun refreshTrackersPage() {
        if (isDestroyed || !onTrackersPage()) return
        val section = trackersSection?.takeIf { it.isAttachedToWindow } ?: return
        if (section.findFocus() is EditText) return
        rebuildKeepingFocus(section) { buildTrackersContent(section) }
    }

    private fun trackersSync(interactive: Boolean) {
        if (trackersSyncing || !Trackers.anyConnected(this)) return
        trackersSyncing = true
        if (interactive) { trackersStatus = "Syncing trackers…" to false; refreshTrackersPage() }
        Trackers.syncAll(this) { outcome ->
            trackersSyncing = false
            if (isDestroyed) return@syncAll
            if (outcome.data.watchlistIds.isNotEmpty()) {
                var added = false
                for (id in outcome.data.watchlistIds) if (libraryIds.add(id)) added = true
                if (added) saveLibrary()
            }
            if (interactive || onTrackersPage()) {
                trackersStatus = if (outcome.warning != null) outcome.warning to true else null
            }
            refreshTrackersPage()
            if (screenTag == TAG_SHELL && activeTab == Tab.LIBRARY) {
                mainHandler.removeCallbacks(libraryRefresh)
                mainHandler.postDelayed(libraryRefresh, 150L)
            }
        }
    }

    private fun refreshTraktPage() {
        refreshTrackersPage()
    }

    /** Pulls watched / up next / watchlist from Trakt, then merges the watchlist with the Library (main thread). */
    private fun traktSync(interactive: Boolean) {
        if (traktSyncing || !traktSignedIn()) return
        traktSyncing = true
        if (interactive) { traktStatus = "Syncing with Trakt…" to false; refreshTraktPage() }
        Trakt.sync(this) { result, error ->
            traktSyncing = false
            if (isDestroyed) return@sync
            if (result != null) traktApplyWatchlist(result.watchlist)
            if (interactive || onTraktPage()) traktStatus = if (error != null) error to true else null
            refreshTraktPage()
            mainHandler.removeCallbacks(traktHomeRefresh)
            mainHandler.post(traktHomeRefresh)
            if (screenTag == TAG_SHELL && activeTab == Tab.LIBRARY) {
                mainHandler.removeCallbacks(libraryRefresh)
                mainHandler.postDelayed(libraryRefresh, 150L)
            }
        }
    }

    /** Two-way watchlist <-> Library merge against the last agreed snapshot. */
    private fun traktApplyWatchlist(remoteList: List<TraktListItem>?) {
        if (remoteList == null || !Trakt.option(this, Trakt.KEY_WATCHLIST_SYNC)) return
        for (w in remoteList) {
            if (w.imdb !in knownItems) {
                knownItems[w.imdb] = ShowItem(w.imdb, w.title, if (w.type == "series") "Series" else "Movie", w.year, "", "", "")
            }
        }
        val remoteTypes = remoteList.associate { it.imdb to it.type }
        // Built-in offline samples (Blender open movies) stay local: never push them to the user's Trakt watchlist.
        val sampleIds = sampleCatalog.map { it.id }.toSet()
        val local = libraryIds.filter { MediaRef.isImdb(it) && it !in sampleIds }.toSet()
        val m = TraktWatchlistSync.merge(local, remoteTypes.keys, Trakt.watchlistBase(this))
        if (m.addToLibrary.isNotEmpty() || m.removeFromLibrary.isNotEmpty()) {
            libraryIds.addAll(m.addToLibrary)
            libraryIds.removeAll(m.removeFromLibrary)
            saveLibrary()
            saveItemCache()
            ReleaseNotifications.followsChanged(this)
            if (screenTag == TAG_SHELL && activeTab == Tab.LIBRARY) {
                mainHandler.removeCallbacks(libraryRefresh)
                mainHandler.postDelayed(libraryRefresh, 150L)
            }
        }
        val add = m.addToTrakt.mapNotNull { id -> knownItems[id]?.takeIf { it.typeKnown }?.let { id to it.stremioType } }
        val remove = m.removeFromTrakt.mapNotNull { id -> remoteTypes[id]?.let { id to it } }
        Trakt.pushWatchlist(this, add, remove)
        // Titles whose type isn't known yet stay out of the snapshot, so the next sync pushes them.
        Trakt.setWatchlistBase(this, m.snapshot - (m.addToTrakt - add.map { it.first }.toSet()))
    }

    /** Library add / remove -> Trakt & connected tracker watchlists. */
    private fun traktLibraryChanged(item: ShowItem, added: Boolean) {
        if (!item.hasImdbId || !item.typeKnown || item.isSample) return
        if (traktSignedIn()) Trakt.setWatchlisted(this, item.id, item.stremioType, added)
        if (Trackers.anyConnected(this)) {
            val hasHistory = watchedIds.any { it == item.id || it.startsWith(item.id + ":") } ||
                watchRecords.any { it.id == item.id }
            Trackers.setWatchlistedAll(this, item.id, item.stremioType, added, hasHistory)
        }
    }

    private fun traktRefOf(item: ShowItem, season: Int? = null, episode: Int? = null): MediaRef? =
        if (item.isSample || !item.typeKnown) null else MediaRef.of(item.id, item.stremioType, season, episode, item.title)

    // region settings page (unified Trackers: Trakt + FOSS & cloud trackers)

    private fun buildTraktContent(body: LinearLayout) {
        val ctx = this
        val errorColor = Color.parseColor("#FF6B6B")
        fun note(msg: String, color: Int = mutedColor()): TextView = text(msg, 14f, color, tfRegular).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            setLineSpacing(0f, 1.15f)
        }
        body.addView(groupLabel("Trakt"))
        val creds = Trakt.credentials(ctx)
        val ownAppRow = row("Use your own Trakt API app",
            when {
                creds?.custom == true -> "Using your app (client ID ${creds.clientId.take(8)}…)"
                Trakt.hasBuildCredentials() -> "Using CosmiStream's app. Optional."
                else -> "Needed to sign in: create a free API app on trakt.tv and enter its client ID"
            }, R.drawable.ic_build, trailing = chevron()) { showTraktCredentialsDialog() }
        when {
            creds == null -> {
                body.addView(group(listOf(
                    row("Trakt isn't set up", "This build has no Trakt API app. Create one at trakt.tv/oauth/applications " +
                        "(redirect URI ${TraktPkce.REDIRECT}), then enter its client ID below.", R.drawable.ic_info),
                    ownAppRow
                ), hasIcons = true))
            }
            traktSignedIn() -> {
                val last = Trakt.lastSync(ctx)
                val pending = Trakt.pendingChanges(ctx)
                val syncSub = listOfNotNull(
                    if (traktSyncing) "Syncing…" else if (last > 0) "Last synced " + android.text.format.DateUtils.getRelativeTimeSpanString(last).toString().lowercase() else "Not synced yet",
                    if (pending > 0) "$pending change${if (pending == 1) "" else "s"} waiting to upload" else null
                ).joinToString(" · ")
                val scrobble = toggle(Trakt.option(ctx, Trakt.KEY_SCROBBLE)) {}
                val watchlist = toggle(Trakt.option(ctx, Trakt.KEY_WATCHLIST_SYNC)) {}
                val upNext = toggle(Trakt.option(ctx, Trakt.KEY_UP_NEXT_HOME)) {}
                body.addView(group(listOf(
                    row("Signed in", Trakt.username(ctx)?.let { "as $it" } ?: "Trakt account connected", R.drawable.ic_person),
                    row("Sync Trakt now", syncSub, R.drawable.ic_sync) { traktSync(interactive = true) },
                    row("Scrobble while watching", "Tell Trakt what you're watching (movies and episodes with an IMDb id)", trailing = scrobble) {
                        val v = !scrobble.isChecked; scrobble.isChecked = v; Trakt.setOption(ctx, Trakt.KEY_SCROBBLE, v)
                    },
                    row("Watchlist ↔ Library", "Keep your Trakt watchlist and the Library in step, both ways", trailing = watchlist) {
                        val v = !watchlist.isChecked; watchlist.isChecked = v; Trakt.setOption(ctx, Trakt.KEY_WATCHLIST_SYNC, v)
                        if (v) traktSync(interactive = true)
                    },
                    row("Up next on Home", "Resume points and next episodes from Trakt", trailing = upNext) {
                        val v = !upNext.isChecked; upNext.isChecked = v; Trakt.setOption(ctx, Trakt.KEY_UP_NEXT_HOME, v)
                    },
                    ownAppRow,
                    row("Disconnect", "Sign out and revoke CosmiStream's access", R.drawable.ic_close) {
                        AlertDialog.Builder(ctx)
                            .setTitle("Disconnect Trakt?")
                            .setMessage("CosmiStream stops scrobbling and syncing, and forgets the synced watch history on this device.")
                            .setPositiveButton("Disconnect") { _, _ ->
                                traktStatus = null
                                Trakt.signOut(ctx) { refreshTraktPage() }
                                refreshTraktPage()
                                traktHomeSection?.let { s -> rebuildKeepingFocus(s) { buildTraktHomeContent(s) } }
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                ), hasIcons = true))
                (Trakt.lastError(ctx)?.takeIf { traktStatus == null })?.let { body.addView(note(it, errorColor)) }
            }
            traktOob != null -> {
                // Other device / no browser: the authorize link as text + QR, and the code Trakt shows after approval.
                val url = traktOob!!
                val card = vbox().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = rounded(surfaceColor(), 20)
                    setPadding(dp(20), dp(20), dp(20), dp(20))
                }
                card.addView(text("Scan with your phone, or open this link on any device, and approve CosmiStream. " +
                    "Trakt then shows a code: type it below.", 14f, mutedColor(), tfMedium).apply {
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.15f)
                })
                traktQrBitmap(url)?.let { bmp ->
                    card.addView(ImageView(this).apply {
                        setImageBitmap(bmp)
                        contentDescription = "QR code of the Trakt sign-in link"
                    }, lp(dp(220), dp(220)) { topMargin = dp(14); bottomMargin = dp(10) })
                }
                card.addView(text(url, 12f, textColor(), tfRegular).apply {
                    setTextIsSelectable(true)
                    setPadding(0, dp(4), 0, dp(12))
                })
                val codeField = jfField("Code from Trakt", traktCodeInput,
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_DONE) { traktCodeInput = it }
                codeField.setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_DONE) { traktSubmitCode(traktCodeInput); true } else false
                }
                card.addView(codeField, lp(MATCH, dp(54)))
                val buttons = hbox().apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }
                buttons.addView(pill(if (traktBusy) "Signing in…" else "Sign in", primary = true) { traktSubmitCode(traktCodeInput) })
                if (traktHasBrowser()) buttons.addView(pill("Open here", primary = false) { openUrl(url) }, lp(WRAP, WRAP) { marginStart = dp(10) })
                buttons.addView(pill("Cancel", primary = false) {
                    traktFlowSerial++
                    traktOob = null
                    traktCodeInput = ""
                    traktStatus = null
                    traktBusy = false
                    Trakt.cancelSignIn(ctx)
                    refreshTraktPage()
                }, lp(WRAP, WRAP) { marginStart = dp(10) })
                card.addView(buttons)
                body.addView(card, lp(MATCH, WRAP) { setMargins(dp(18), dp(6), dp(18), 0) })
            }
            else -> {
                val rows = ArrayList<View>()
                if (traktHasBrowser() && !traktIsTv()) {
                    rows += row(if (traktBusy) "Signing in…" else "Sign in with Trakt", "Scrobbling, watched history, watchlist and Up next. " +
                        "Opens trakt.tv in your browser and comes back here.", R.drawable.ic_link) { traktStartSignIn(otherDevice = false) }
                    rows += row("Sign in on another device", "Show a link and QR code, then type the code Trakt gives you", R.drawable.ic_open_in_new) {
                        traktStartSignIn(otherDevice = true)
                    }
                } else {
                    rows += row(if (traktBusy) "Signing in…" else "Sign in with Trakt", "Scrobbling, watched history, watchlist and Up next. " +
                        "Scan a QR code with your phone, approve, and type the code Trakt shows.", R.drawable.ic_link) { traktStartSignIn(otherDevice = true) }
                }
                rows += ownAppRow
                body.addView(group(rows, hasIcons = true))
            }
        }
        traktStatus?.let { (msg, err) -> body.addView(note(msg, if (err) errorColor else mutedColor())) }
        body.addView(note("CosmiStream uses Trakt but is not endorsed or certified by Trakt."))
    }

    private fun buildTrackersPage(body: LinearLayout) {
        val section = vbox()
        trackersSection = section
        traktSection = section
        buildTrackersContent(section)
        body.addView(section, lp(MATCH, WRAP))
    }

    private fun buildTrackersContent(body: LinearLayout) {
        body.removeAllViews()
        val ctx = this
        val errorColor = Color.parseColor("#FF6B6B")
        val connected = buildList {
            if (traktSignedIn()) add("Trakt" + (Trakt.username(ctx)?.let { " ($it)" } ?: ""))
            addAll(Trackers.connectedNames(ctx))
        }
        val last = maxOf(Trackers.lastSync(ctx), if (traktSignedIn()) Trakt.lastSync(ctx) else 0L)
        val syncSub = when {
            trackersSyncing || traktSyncing -> "Syncing…"
            connected.isEmpty() -> "Connect Trakt or any FOSS self-hosted / cloud tracker below"
            last > 0 -> "Connected: ${connected.joinToString(", ")} · Last synced " +
                android.text.format.DateUtils.getRelativeTimeSpanString(last).toString().lowercase()
            else -> "Connected: ${connected.joinToString(", ")} · Not synced yet"
        }

        body.addView(groupLabel("Sync Status"))
        body.addView(group(listOf(
            row("Sync all now", syncSub, R.drawable.ic_sync) {
                val any = traktSignedIn() || Trackers.anyConnected(ctx)
                if (!any) {
                    toast("Connect a tracker below first")
                } else {
                    if (traktSignedIn()) traktSync(interactive = true)
                    if (Trackers.anyConnected(ctx)) trackersSync(interactive = true)
                }
            }
        ), hasIcons = true))

        trackersStatus?.let { (msg, err) ->
            body.addView(text(msg, 13.5f, if (err) errorColor else mutedColor(), tfRegular).apply {
                setPadding(dp(24), dp(8), dp(24), dp(4))
            })
        }

        buildTraktContent(body)

        body.addView(groupLabel("FOSS & Self-Hosted Trackers"))
        body.addView(group(listOf(
            row("MediaTracker · FOSS (MIT)",
                if (Trackers.mediaTrackerConnected(ctx)) "Connected to ${Trackers.get(ctx, "mediatracker.url")}"
                else "Self-hosted movie & TV tracker with full IMDb history & watchlist sync",
                R.drawable.ic_sync, trailing = chevron()) { showMediaTrackerDialog() },
            row("Ryot · FOSS (GPL-3.0)",
                if (Trackers.ryotConnected(ctx)) "Connected" + (if (Trackers.get(ctx, "ryot.webhookUrl").isNotEmpty()) " · Sink webhook" else "") +
                    (if (Trackers.get(ctx, "ryot.url").isNotEmpty()) " · GraphQL" else "")
                else "Roll Your Own Tracker — Jellyfin sink scrobbling + optional GraphQL history",
                R.drawable.ic_sync, trailing = chevron()) { showRyotDialog() },
            row("Yamtrack · FOSS (AGPL-3.0)",
                if (Trackers.yamtrackConnected(ctx)) "Webhook active · ${Trackers.get(ctx, "yamtrack.webhookUrl").take(38)}…"
                else "Self-hosted tracker — real-time scrobbling via Jellyfin webhook URL",
                R.drawable.ic_sync, trailing = chevron()) { showYamtrackDialog() },
            row("Watcharr · FOSS (MIT)",
                if (Trackers.watcharrConnected(ctx)) "Connected to ${Trackers.get(ctx, "watcharr.url")}"
                else "Lightweight self-hosted watched list — syncs watched & planned titles",
                R.drawable.ic_sync, trailing = chevron()) { showWatcharrDialog() },
            row("Custom Scrobble Webhook · FOSS / Self-Hosted",
                if (Trackers.webhookConnected(ctx)) "Active (${if (Trackers.get(ctx, "webhook.format").equals("json", true)) "CosmiStream JSON" else "Jellyfin Webhook"})"
                else "Send play/pause/stop & watched events to any self-hosted server or Home Assistant",
                R.drawable.ic_link, trailing = chevron()) { showWebhookDialog() }
        ), hasIcons = true))

        body.addView(groupLabel("Cloud Trackers"))
        body.addView(group(listOf(
            row("Letterboxd",
                if (Trackers.letterboxdConnected(ctx)) "Connected as @${Trackers.get(ctx, "letterboxd.username")} · public diary RSS"
                else "Sync your public Letterboxd diary RSS feed by username into Library",
                R.drawable.ic_movie, trailing = chevron()) { showLetterboxdDialog() },
            row("Simkl",
                if (Trackers.simklConnected(ctx)) "Connected" + (Trackers.get(ctx, "simkl.user").takeIf { it.isNotEmpty() }?.let { " as $it" } ?: "")
                else "Movies, TV shows & anime tracker with PIN sign-in, history & scrobbling",
                R.drawable.ic_sync, trailing = chevron()) { showSimklDialog() },
            row("MDBList",
                if (Trackers.mdblistConnected(ctx)) "Connected" + (Trackers.get(ctx, "mdblist.user").takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
                else "Watched history & watchlist sync using your personal MDBList API key",
                R.drawable.ic_star, trailing = chevron()) { showMdblistDialog() }
        ), hasIcons = true))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun trackerDialogInput(hint: String, initial: String, password: Boolean = false): EditText =
        EditText(this).apply {
            this.hint = hint
            setText(initial)
            setSingleLine(true)
            inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }

    private fun showMediaTrackerDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val urlIn = trackerDialogInput("Server URL (https://mediatracker.example.com)", Trackers.get(ctx, "mediatracker.url"))
        val tokIn = trackerDialogInput("Application Token", Trackers.get(ctx, "mediatracker.token"))
        col.addView(urlIn); col.addView(tokIn)
        val b = AlertDialog.Builder(ctx).setTitle("MediaTracker (FOSS)").setView(col)
            .setPositiveButton("Connect") { _, _ ->
                Trackers.connectMediaTracker(ctx, urlIn.text.toString(), tokIn.text.toString()) { err ->
                    if (err != null) toast(err) else { toast("MediaTracker connected"); refreshTrackersPage(); trackersSync(true) }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.mediaTrackerConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectMediaTracker(ctx); refreshTrackersPage()
        }
        b.show()
    }

    private fun showRyotDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val whIn = trackerDialogInput("Jellyfin Sink Webhook URL (https://ryot…/_i/slug)", Trackers.get(ctx, "ryot.webhookUrl"))
        val srvIn = trackerDialogInput("Optional Server URL (for GraphQL history)", Trackers.get(ctx, "ryot.url"))
        val tokIn = trackerDialogInput("Optional API Token", Trackers.get(ctx, "ryot.token"))
        col.addView(whIn); col.addView(srvIn); col.addView(tokIn)
        val b = AlertDialog.Builder(ctx).setTitle("Ryot (FOSS)").setView(col)
            .setPositiveButton("Save") { _, _ ->
                Trackers.connectRyot(ctx, whIn.text.toString(), srvIn.text.toString(), tokIn.text.toString()) { err ->
                    if (err != null) toast(err) else { toast("Ryot saved"); refreshTrackersPage(); trackersSync(true) }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.ryotConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectRyot(ctx); refreshTrackersPage()
        }
        b.show()
    }

    private fun showYamtrackDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val whIn = trackerDialogInput("Jellyfin Webhook URL (https://…/webhook/jellyfin/token)", Trackers.get(ctx, "yamtrack.webhookUrl"))
        col.addView(whIn)
        val b = AlertDialog.Builder(ctx).setTitle("Yamtrack (FOSS)").setView(col)
            .setPositiveButton("Save") { _, _ ->
                Trackers.connectYamtrack(ctx, whIn.text.toString()) { err ->
                    if (err != null) toast(err) else { toast("Yamtrack webhook saved"); refreshTrackersPage() }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.yamtrackConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectYamtrack(ctx); refreshTrackersPage()
        }
        b.show()
    }

    private fun showWatcharrDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val urlIn = trackerDialogInput("Server URL (https://watcharr.example.com)", Trackers.get(ctx, "watcharr.url"))
        val userIn = trackerDialogInput("Username", Trackers.get(ctx, "watcharr.user"))
        val passIn = trackerDialogInput("Password (exchanged for token, never stored)", "", password = true)
        val tokIn = trackerDialogInput("Or existing JWT token", Trackers.get(ctx, "watcharr.token"))
        col.addView(urlIn); col.addView(userIn); col.addView(passIn); col.addView(tokIn)
        val b = AlertDialog.Builder(ctx).setTitle("Watcharr (FOSS)").setView(col)
            .setPositiveButton("Sign in") { _, _ ->
                Trackers.connectWatcharr(ctx, urlIn.text.toString(), userIn.text.toString(), passIn.text.toString(), tokIn.text.toString()) { err ->
                    if (err != null) toast(err) else { toast("Watcharr connected"); refreshTrackersPage(); trackersSync(true) }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.watcharrConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectWatcharr(ctx); refreshTrackersPage()
        }
        b.show()
    }

    private fun showWebhookDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val urlIn = trackerDialogInput("Webhook URL", Trackers.get(ctx, "webhook.url"))
        val tokIn = trackerDialogInput("Optional Bearer Token", Trackers.get(ctx, "webhook.token"))
        val fmtCheck = android.widget.CheckBox(ctx).apply {
            text = "Use CosmiStream JSON format (unchecked = Jellyfin Webhook)"
            isChecked = Trackers.get(ctx, "webhook.format").equals("json", true)
        }
        col.addView(urlIn); col.addView(tokIn); col.addView(fmtCheck)
        val b = AlertDialog.Builder(ctx).setTitle("Custom Scrobble Webhook").setView(col)
            .setPositiveButton("Save") { _, _ ->
                Trackers.connectWebhook(ctx, urlIn.text.toString(), tokIn.text.toString(), if (fmtCheck.isChecked) "json" else "jellyfin") { err ->
                    if (err != null) toast(err) else { toast("Webhook saved"); refreshTrackersPage() }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.webhookConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectWebhook(ctx); refreshTrackersPage()
        }
        b.show()
    }

    private fun showLetterboxdDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val userIn = trackerDialogInput("Letterboxd username (public profile)", Trackers.get(ctx, "letterboxd.username"))
        col.addView(userIn)
        val b = AlertDialog.Builder(ctx).setTitle("Letterboxd")
            .setMessage("Syncs your public Letterboxd diary RSS feed into Library.")
            .setView(col)
            .setPositiveButton("Connect") { _, _ ->
                Trackers.connectLetterboxd(ctx, userIn.text.toString()) { err ->
                    if (err != null) toast(err) else { toast("Letterboxd connected"); refreshTrackersPage(); trackersSync(true) }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.letterboxdConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectLetterboxd(ctx); refreshTrackersPage()
        }
        b.show()
    }

    private fun showSimklDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val cidIn = trackerDialogInput("Simkl App Client ID", Trackers.get(ctx, "simkl.clientId"))
        val tokIn = trackerDialogInput("Access Token (or leave blank to use PIN)", Trackers.get(ctx, "simkl.accessToken"))
        col.addView(cidIn); col.addView(tokIn)
        val b = AlertDialog.Builder(ctx).setTitle("Simkl")
            .setMessage("Enter your Simkl Client ID (from simkl.com/settings/developer/new) to sign in with a PIN, or paste an Access Token.")
            .setView(col)
            .setPositiveButton("Connect / Get PIN") { _, _ ->
                val cid = cidIn.text.toString().trim()
                val tok = tokIn.text.toString().trim()
                if (tok.isNotEmpty()) {
                    Trackers.saveSimklToken(ctx, cid, tok) { err ->
                        if (err != null) toast(err) else { toast("Simkl connected"); refreshTrackersPage(); trackersSync(true) }
                    }
                } else {
                    Trackers.startSimklPin(cid) { pin, err ->
                        if (err != null || pin == null) { toast(err ?: "Simkl error"); return@startSimklPin }
                        AlertDialog.Builder(ctx).setTitle("Simkl PIN: ${pin.userCode}")
                            .setMessage("Open ${pin.verificationUrl} and enter code ${pin.userCode}, then tap \"I approved it\".")
                            .setPositiveButton("I approved it") { _, _ ->
                                Trackers.checkSimklPin(ctx, cid, pin.userCode) { ok, perr ->
                                    if (ok) { toast("Simkl connected"); refreshTrackersPage(); trackersSync(true) }
                                    else toast(perr ?: "Not approved yet — try again")
                                }
                            }
                            .setNeutralButton("Open simkl.com/pin") { _, _ -> openUrl(pin.verificationUrl) }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.simklConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectSimkl(ctx); refreshTrackersPage()
        }
        b.show()
    }

    private fun showMdblistDialog() {
        val ctx = this
        val col = vbox().apply { setPadding(dp(20), dp(10), dp(20), 0) }
        val keyIn = trackerDialogInput("Personal MDBList API Key", Trackers.get(ctx, "mdblist.apiKey"))
        col.addView(keyIn)
        val b = AlertDialog.Builder(ctx).setTitle("MDBList")
            .setMessage("Find your personal API key at mdblist.com/preferences.")
            .setView(col)
            .setPositiveButton("Connect") { _, _ ->
                Trackers.connectMdblist(ctx, keyIn.text.toString()) { err ->
                    if (err != null) toast(err) else { toast("MDBList connected"); refreshTrackersPage(); trackersSync(true) }
                }
            }
            .setNegativeButton("Cancel", null)
        if (Trackers.mdblistConnected(ctx)) b.setNeutralButton("Disconnect") { _, _ ->
            Trackers.disconnectMdblist(ctx); refreshTrackersPage()
        }
        b.show()
    }

    // endregion

    private fun traktIsTv(): Boolean = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    private fun traktHasBrowser(): Boolean = runCatching {
        Intent(Intent.ACTION_VIEW, Uri.parse("https://trakt.tv/")).resolveActivity(packageManager) != null
    }.getOrDefault(false)

    private fun traktQrBitmap(text: String): Bitmap? = runCatching {
        val qr = QrCode.encode(text, QrCode.Ecc.L)
        val quiet = 4
        val n = qr.size + quiet * 2
        val scale = maxOf(1, dp(220) / n)
        val bmp = Bitmap.createBitmap(n * scale, n * scale, Bitmap.Config.RGB_565)
        bmp.eraseColor(Color.WHITE)
        val px = IntArray(scale * scale) { Color.BLACK }
        for (y in 0 until qr.size) for (x in 0 until qr.size) {
            if (qr.get(x, y)) bmp.setPixels(px, 0, scale, (x + quiet) * scale, (y + quiet) * scale, scale, scale)
        }
        bmp
    }.getOrNull()

    /** Starts the PKCE sign-in: in this device's browser (app redirect) or for another device (out-of-band code). */
    private fun traktStartSignIn(otherDevice: Boolean) {
        if (traktBusy) return
        traktFlowSerial++
        traktStatus = null
        traktCodeInput = ""
        val url = Trakt.beginSignIn(this, toApp = !otherDevice)
        if (url == null) {
            traktStatus = "No Trakt API app is configured." to true
        } else if (otherDevice) {
            traktOob = url
        } else {
            traktOob = null
            traktStatus = "Approve CosmiStream in the browser; you'll come back here automatically." to false
            if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isFailure) {
                // No browser after all: fall back to the other-device flow.
                traktOob = Trakt.beginSignIn(this, toApp = false)
                traktStatus = null
            }
        }
        refreshTraktPage()
    }

    private fun traktSubmitCode(raw: String) {
        val code = TraktPkce.cleanTypedCode(raw)
        if (code == null) {
            traktStatus = "Type the code Trakt shows after you approve CosmiStream." to true
            refreshTraktPage()
            return
        }
        traktSection?.findFocus()?.clearFocus()
        traktExchange(code)
    }

    /** cosmistream://trakt/callback?code=…&state=… from the browser. Returns true when it was one. */
    private fun traktHandleCallback(uri: String?): Boolean {
        if (!TraktPkce.isCallback(uri)) return false
        activeTab = Tab.SETTINGS
        settingsPage = PAGE_TRACKERS
        traktOob = null
        when (val r = TraktPkce.parseCallback(uri, Trakt.pendingSignIn(this)?.state)) {
            is TraktCallback.Code -> traktExchange(r.code)
            is TraktCallback.Failed -> traktStatus = r.message to true
        }
        renderShell()
        return true
    }

    /** POST /oauth/token with the code and the pending PKCE verifier, then the first sync. */
    private fun traktExchange(code: String) {
        if (traktBusy) return
        val serial = ++traktFlowSerial
        traktBusy = true
        traktStatus = "Signing in…" to false
        refreshTraktPage()
        val app = applicationContext
        runNet {
            val r = runCatching { Trakt.exchangeCode(app, code) }
            mainHandler.post {
                if (isDestroyed || serial != traktFlowSerial) return@post
                traktBusy = false
                r.onSuccess {
                    traktOob = null
                    traktCodeInput = ""
                    traktStatus = "Signed in" + (Trakt.username(app)?.let { " as $it" } ?: "") + ". Syncing…" to false
                    Toast.makeText(this, "Trakt connected", Toast.LENGTH_SHORT).show()
                    refreshTraktPage()
                    traktSync(interactive = true)
                }.onFailure { e ->
                    traktStatus = (e.message ?: friendlyError(e)) to true
                    refreshTraktPage()
                }
            }
        }
    }

    private fun showTraktCredentialsDialog() {
        val layout = vbox().apply { setPadding(dp(22), dp(8), dp(22), 0) }
        layout.addView(text("Optional. Create an API app at trakt.tv/oauth/applications with the redirect URI " +
            "${TraktPkce.REDIRECT}, then paste its client ID here (no secret needed). " +
            "Leave empty to use CosmiStream's app.", 14f, mutedColor(), tfRegular).apply { setLineSpacing(0f, 1.15f); setPadding(0, 0, 0, dp(8)) })
        val idIn = EditText(this).apply { hint = "Client ID"; setText(Trakt.customClientId(this@CosmiStreamActivity)); setSingleLine() }
        layout.addView(idIn)
        AlertDialog.Builder(this)
            .setTitle("Your own Trakt API app")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                val wasSignedIn = traktSignedIn()
                Trakt.setCustomClientId(this, idIn.text.toString())
                traktFlowSerial++
                traktOob = null
                traktBusy = false
                traktStatus = if (wasSignedIn && !traktSignedIn()) "API app changed: sign in again." to false else null
                refreshTraktPage()
            }
            .setNeutralButton("Open trakt.tv") { _, _ -> openUrl(Trakt.APPS_URL) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // endregion


    // region home & details

    /** Home: "Up next" from Trakt (resume points and next episodes). Rebuilt in place after a sync. */
    private fun buildTraktHome(body: LinearLayout) {
        val section = vbox()
        traktHomeSection = section
        buildTraktHomeContent(section)
        body.addView(section)
    }

    private fun buildTraktHomeContent(section: LinearLayout) {
        section.removeAllViews()
        if (!traktSignedIn() || !Trakt.option(this, Trakt.KEY_UP_NEXT_HOME)) return
        // Local "Keep watching" already shows titles resumed on this device.
        val local = continueWatching().map { it.id }.toSet()
        val list = Trakt.upNext(this).filter { it.ref.imdb !in local && !isUpNextHidden(it) }
        if (list.isEmpty()) return
        val tv = isAndroidTv()
        section.addView(sectionTitle("Up next on Trakt"))
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            clipChildren = false
            setPadding(dp(if (tv && activeTab == Tab.HOME) 88 else 20), dp(if (tv) 10 else 0), dp(24), dp(if (tv) 14 else 0))
        }
        val row = hbox().apply {
            gravity = Gravity.TOP
            clipChildren = false
            clipToPadding = false
        }
        val w = if (tv) dp(268) else minOf((screenW() * 0.6f).toInt(), dp(320))
        val h = (w * 0.5625f).toInt()
        val missing = ArrayList<ShowItem>()
        for (u in list) {
            val known = knownItems[u.ref.imdb]
            val base = known ?: itemForId(u.ref.imdb, u.ref.type, u.title).also { missing += it }
            val epCode = if (u.ref.isEpisode) episodeCode(u.ref.season!!, u.ref.episode!!) else null
            val item = base.copy(epCode = epCode, epTitle = u.episodeTitle, progress = u.progress.toInt())
            val col = vbox().apply {
                if (!tv) background = interactiveBg(Color.TRANSPARENT, 14)
                contentDescription = item.title
                clipChildren = false
                clipToPadding = false
            }
            val art = FrameLayout(this).apply {
                foreground = focusRingForeground(14)
                isDuplicateParentStateEnabled = true
            }
            val artView = ArtView(this).setArt(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex), item.seed)
                .setCornerRadius(dpf(14f))
            art.addView(artView, FrameLayout.LayoutParams(MATCH, MATCH))
            bindArt(artView, item.background ?: item.poster, w, h)
            art.addView(FrameLayout(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(130, 0, 0, 0)) }
                addView(icon(R.drawable.ic_play, 22, Color.WHITE), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            art.addView(stopWatchingCircle(item.title, tv) { stopWatchingUpNext(u) },
                FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.START).apply {
                    setMargins(dp(10), dp(10), 0, 0)
                })
            val remEps = remainingEpisodesCount(item, u.ref.season ?: 0, u.ref.episode ?: 0)
            if (remEps > 0) {
                art.addView(stackedCountBadge(remEps),
                    FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
                        setMargins(0, dp(8), dp(10), 0)
                    })
            }
            shortEp(epCode)?.let { epPill ->
                art.addView(text(epPill, 11.5f, Color.WHITE, tfBold).apply {
                    background = rounded(Color.argb(175, 10, 12, 18), 8)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply {
                    setMargins(dp(10), 0, 0, dp(16))
                })
            }
            if (u.progress >= 1.0) {
                art.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = u.progress.toInt()
                    progressTintList = ColorStateList.valueOf(accentColor())
                    progressBackgroundTintList = ColorStateList.valueOf(withAlpha(Color.WHITE, 60))
                }, FrameLayout.LayoutParams(MATCH, dp(3), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(8)) })
            }
            col.addView(art, lp(w, h))
            val fallbackDetail = listOfNotNull(
                shortEp(epCode)?.let { if (u.progress >= 1.0) it else "Next: $it" },
                u.episodeTitle,
                if (u.progress >= 1.0) "${u.progress.toInt()}% watched" else null
            ).joinToString("  •  ")
            col.addView(stremioLandscapeCaption(item, w, fallbackDetail, tv), lp(w, WRAP))
            val epSel = u.ref.season?.let { s -> u.ref.episode?.let { e -> s to e } }
            clickable(col) { openDetailsView(item, epSel) }
            if (tv) {
                applyTvFocusScale(col, 1.08f) { focused -> if (focused) scheduleTvHeroPreview(item) }
            }
            col.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle(item.title)
                    .setItems(arrayOf("Open details", "Stop watching")) { _, which ->
                        if (which == 0) openDetailsView(item, epSel) else stopWatchingUpNext(u)
                    }
                    .show()
                true
            }
            row.addView(col, lp(w, WRAP) { marginEnd = dp(if (tv) 18 else 14) })
        }
        hsv.addView(row)
        section.addView(hsv)
        for (stub in missing) {
            fetchMeta(stub) { full, _ ->
                if (full == null) return@fetchMeta
                mainHandler.removeCallbacks(traktHomeRefresh)
                if (screenTag == TAG_SHELL && activeTab == Tab.HOME) mainHandler.postDelayed(traktHomeRefresh, 300L)
            }
        }
    }

    /** Poster badge for movies marked watched locally or on Trakt. */
    private fun traktPosterBadge(card: FrameLayout, item: ShowItem) {
        if (item.isSeries) return
        if (!isWatchedLocallyOrTrakt(item)) return
        card.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#22C55E")) }
            addView(icon(R.drawable.ic_check, 14, Color.WHITE), FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
            contentDescription = "Watched"
        }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(8), 0) })
    }

    /** Details watched action slot (works locally and mirrors to Trakt when signed in). */
    private fun traktDetailsSlot(actions: LinearLayout): FrameLayout? {
        val slot = FrameLayout(this)
        actions.addView(slot, lp(0, WRAP) { weight = 1f })
        return slot
    }

    /**
     * Details "Watched" action for the movie or the selected episode: click toggles local watched state
     * (and Trakt history when signed in); long-press rates on Trakt when signed in.
     * [onChanged] refreshes the episode list.
     */
    private fun traktRefreshDetails(slot: FrameLayout?, item: ShowItem, selected: Pair<Int, Int>?, onChanged: () -> Unit) {
        slot ?: return
        val hadFocus = slot.hasFocus()
        slot.removeAllViews()
        val season = if (item.isSeries) (selected?.first ?: return) else 0
        val episode = if (item.isSeries) (selected?.second ?: return) else 0
        val watched = isWatchedLocallyOrTrakt(item, season, episode)
        val label = when {
            item.isSeries -> if (watched) "Ep. watched" else "Mark ep."
            else -> if (watched) "Watched" else "Mark watched"
        }
        val view = roundAction(R.drawable.ic_check, label, watched) {
            setWatchedState(item, season, episode, !watched)
            val msg = if (traktSignedIn()) {
                if (watched) "Marked unwatched (synced to Trakt)" else "Marked watched (synced to Trakt)"
            } else {
                if (watched) "Marked unwatched" else "Marked watched"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            traktRefreshDetails(slot, item, selected, onChanged)
            onChanged()
        }
        val circle = (view as ViewGroup).getChildAt(0)
        circle.contentDescription = if (traktSignedIn()) "$label. Long-press to rate on Trakt" else label
        if (traktSignedIn()) {
            val ref = if (item.isSeries) traktRefOf(item, season, episode) else traktRefOf(item)
            if (ref != null) circle.setOnLongClickListener { showTraktRating(ref, item.title); true }
        }
        slot.addView(view, FrameLayout.LayoutParams(MATCH, WRAP))
        if (hadFocus) circle.requestFocus()
    }

    private fun showTraktRating(ref: MediaRef, title: String) {
        val labels = listOf("Remove rating") + (10 downTo 1).map { r ->
            "$r · " + when (r) { 10 -> "Totally ninja!"; 9 -> "Superb"; 8 -> "Great"; 7 -> "Good"; 6 -> "Fair"; 5 -> "Meh"; 4 -> "Poor"; 3 -> "Bad"; 2 -> "Terrible"; else -> "Weak sauce :(" }
        }
        AlertDialog.Builder(this)
            .setTitle("Rate " + (if (ref.isEpisode) "S${ref.season} E${ref.episode} of " else "") + title)
            .setItems(labels.toTypedArray()) { _, which ->
                val rating = if (which == 0) null else 11 - which
                Trakt.rate(this, ref, rating)
                Toast.makeText(this, if (rating == null) "Rating removed" else "Rated $rating/10 on Trakt", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // endregion

    // endregion

    // region online subtitles (android-integrations)

    /**
     * Per-player online subtitles (Stremio subtitle add-ons) and Trakt scrobbling. Created by [openPlayer]; every
     * callback checks that its player is still the open one.
     */
    private inner class PlayerExtras(
        private val player: MpvPlayer,
        private val item: ShowItem?,
        private val jellyfin: JfPlayback?,
        /** Re-renders the subtitle sheet when it is open. */
        private val refreshSheet: () -> Unit
    ) {
        var ref: MediaRef? = null; private set
        private var resolving = false
        private var searching = false
        private var searched = false
        private var subs: List<OnlineSubtitle> = emptyList()
        private var errors: List<String> = emptyList()
        private var addonCount = 0
        private val expanded = HashSet<String>()
        private var expandedInit = false
        /** Downloaded online subtitles (key -> file) and their mpv track ids in the current file. */
        private val files = LinkedHashMap<String, Pair<OnlineSubtitle, File>>()
        private val trackOf = HashMap<String, Int>()
        private var selectedKey: String? = null
        private var seenSerial = 0
        private var autoDone = false
        private var downloading: String? = null
        private var scrobbling = false
        private var everScrobbled = false

        private fun current() = mpvPlayer === player && !isDestroyed

        fun start() {
            val it = item
            when {
                jellyfin != null -> resolveJellyfin(jellyfin)
                it != null && it.hasImdbId && !it.isSample -> {
                    val ep = parseEp(it.epCode)
                    setRef(MediaRef.of(it.id, it.stremioType, ep?.first, ep?.second, it.title))
                }
            }
        }

        private fun resolveJellyfin(jf: JfPlayback) {
            val x = jf.item
            if (!x.isMovie && !x.isEpisode) return
            resolving = true
            val c = jf.client
            runJf {
                val imdb = runCatching { if (x.isEpisode) x.seriesId?.let { c.imdbId(it) } else c.imdbId(x.id) }.getOrNull()
                mainHandler.post {
                    if (!current()) return@post
                    resolving = false
                    val r = if (x.isEpisode) MediaRef.of(imdb, "series", x.parentIndexNumber, x.indexNumber, x.seriesName.orEmpty())
                        else MediaRef.of(imdb, "movie", title = x.name)
                    if (r != null) setRef(r) else refreshSheet()
                }
            }
        }

        fun setRef(r: MediaRef?) {
            ref = r
            if (r != null) search()
            onState()
            refreshSheet()
        }

        private fun search() {
            val r = ref ?: return
            if (searching) return
            searching = true
            val ua = USER_AGENT
            val custom = customAddonUrls.toList()
            try {
                executor.execute {
                    val addons = OnlineSubtitles.addons(prefs, custom, ua)
                    val result = OnlineSubtitles.search(addons, r.type, r.stremioId, emptyMap(), ua)
                    mainHandler.post {
                        if (!current() || ref != r) return@post
                        searching = false
                        searched = true
                        subs = result.subtitles
                        errors = result.errors
                        addonCount = result.addons
                        maybeAutoLoad()
                        refreshSheet()
                    }
                }
            } catch (e: RejectedExecutionException) {
                searching = false
            }
        }

        /** A new file was loaded (first load, retry, stream switch): add the downloaded subtitles again. */
        fun onTracks() {
            if (!player.fileLoaded) return
            if (player.loadSerial != seenSerial) {
                seenSerial = player.loadSerial
                trackOf.clear()
                for ((key, pair) in files) {
                    val (sub, file) = pair
                    player.addOnlineSubtitle(file.path, trackTitle(sub), trackLang(sub), select = key == selectedKey)?.let { trackOf[key] = it }
                }
            }
            maybeAutoLoad()
        }

        private fun maybeAutoLoad() {
            if (autoDone || !searched || !player.fileLoaded || !OnlineSubtitles.autoLoad(prefs)) return
            autoDone = true
            val embedded = player.tracks.filter { it.type == "sub" }.map { it.lang }
            val pick = SubtitlesCore.pickAuto(subs, OnlineSubtitles.preferred(prefs), embedded) ?: return
            selectOnline(pick, announce = true)
        }

        private fun trackTitle(sub: OnlineSubtitle) = (if (sub.lang == "pob") "Brazil · " else "") + sub.source + " (online)"
        private fun trackLang(sub: OnlineSubtitle) = if (sub.lang == "pob") "por" else sub.lang.takeIf { it != "und" }

        /** Downloads (once) and selects [sub]. */
        fun selectOnline(sub: OnlineSubtitle, announce: Boolean = false) {
            trackOf[sub.key]?.let { id ->
                selectedKey = sub.key
                player.selectTrack("sub", id)
                return
            }
            if (downloading == sub.key) return
            downloading = sub.key
            val app = applicationContext
            if (!announce) Toast.makeText(app, "Loading subtitle…", Toast.LENGTH_SHORT).show()
            try {
                executor.execute {
                    val r = runCatching { OnlineSubtitles.download(app, sub, USER_AGENT) }
                    mainHandler.post {
                        if (downloading == sub.key) downloading = null
                        if (!current()) return@post
                        val file = r.getOrElse { e ->
                            if (!announce) Toast.makeText(app, "Couldn't load that subtitle: ${e.message ?: "error"}", Toast.LENGTH_SHORT).show()
                            return@post
                        }
                        files[sub.key] = sub to file
                        val id = player.addOnlineSubtitle(file.path, trackTitle(sub), trackLang(sub), select = true)
                        if (id == null) {
                            Toast.makeText(app, "The player couldn't read that subtitle", Toast.LENGTH_SHORT).show()
                            return@post
                        }
                        trackOf[sub.key] = id
                        selectedKey = sub.key
                        if (announce) Toast.makeText(app, "Subtitles: ${SubtitlesCore.languageName(sub.lang)} (${sub.source})", Toast.LENGTH_SHORT).show()
                        refreshSheet()
                    }
                }
            } catch (e: RejectedExecutionException) {
                downloading = null
            }
        }

        /** Rows appended to the player's subtitle sheet. */
        fun rows(): List<SheetRow> {
            val out = ArrayList<SheetRow>()
            val r = ref
            val status = when {
                r == null && resolving -> "Looking up the title…"
                r == null -> "Needs the title's IMDb id"
                searching -> "Searching subtitle add-ons…"
                !searched -> ""
                subs.isEmpty() && errors.isNotEmpty() -> "Couldn't reach: " + errors.joinToString("; ")
                subs.isEmpty() && addonCount == 0 -> "No subtitle add-ons enabled (Settings → Player)"
                subs.isEmpty() -> "None found"
                else -> "${subs.size} found in ${subs.map { it.lang }.distinct().size} languages" +
                    if (errors.isNotEmpty()) " · some add-ons failed" else ""
            }
            out += SheetRow("Online subtitles", status, keepOpen = true) {
                when {
                    r == null && !resolving -> askImdbId()
                    r != null && searched && subs.isEmpty() -> { searched = false; search() }
                }
            }
            if (r == null || subs.isEmpty()) return out
            val groups = SubtitlesCore.group(subs, OnlineSubtitles.preferred(prefs), OnlineSubtitles.maxPerLanguage(prefs))
            if (!expandedInit) {
                expandedInit = true
                groups.firstOrNull { (lang, _) -> lang in OnlineSubtitles.preferred(prefs) }?.let { expanded += it.first }
            }
            val selectedTrack = player.tracks.firstOrNull { it.type == "sub" && it.selected }?.id
            for ((lang, list) in groups) {
                val open = lang in expanded
                val total = subs.count { it.lang == lang }
                out += SheetRow((if (open) "▾ " else "▸ ") + SubtitlesCore.languageName(lang), "$total available", keepOpen = true) {
                    if (!expanded.remove(lang)) expanded += lang
                }
                if (!open) continue
                list.forEachIndexed { i, sub ->
                    val on = selectedTrack != null && trackOf[sub.key] == selectedTrack
                    out += SheetRow("    " + (sub.release ?: "Subtitle ${i + 1}"),
                        "    ${SubtitlesCore.languageName(lang)} · ${sub.source}" + if (downloading == sub.key) " · loading…" else "",
                        selected = on) { selectOnline(sub) }
                }
            }
            return out
        }

        /** Local files / downloads: let the user say which title it is. */
        private fun askImdbId() {
            val input = EditText(this@CosmiStreamActivity).apply {
                hint = "tt0903747  or  tt0903747 1 2"
                setSingleLine()
            }
            val box = vbox().apply { setPadding(dp(22), dp(8), dp(22), 0) }
            box.addView(text("Enter the IMDb id (from the title's imdb.com address). For an episode add season and episode numbers.",
                14f, mutedColor(), tfRegular).apply { setPadding(0, 0, 0, dp(6)) })
            box.addView(input)
            AlertDialog.Builder(this@CosmiStreamActivity)
                .setTitle("Find online subtitles")
                .setView(box)
                .setPositiveButton("Search") { _, _ ->
                    val m = Regex("""(tt\d{1,12})(?:\D+(\d{1,4})\D+(\d{1,5}))?""").find(input.text.toString().trim())
                    val r = m?.let {
                        val s = it.groupValues[2].toIntOrNull()
                        val e = it.groupValues[3].toIntOrNull()
                        MediaRef.of(it.groupValues[1], if (s != null && e != null) "series" else "movie", s, e)
                    }
                    if (r == null) Toast.makeText(this@CosmiStreamActivity, "That isn't an IMDb id (tt…)", Toast.LENGTH_SHORT).show()
                    else if (current()) { searched = false; autoDone = false; setRef(r) }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        private fun progress(): Double {
            val dur = player.durationMs
            return if (dur > 0L) (player.positionMs * 100.0 / dur).coerceIn(0.0, 100.0) else 0.0
        }

        /** Play / pause changed: scrobble start / pause (Trakt, when signed in). */
        fun onState() {
            val r = ref ?: return
            if (!player.fileLoaded || player.durationMs <= 0L) return
            val playing = !player.paused && !player.eofReached
            if (playing && !scrobbling) {
                scrobbling = true
                everScrobbled = true
                Trakt.scrobble(this@CosmiStreamActivity, "start", r, progress())
                Trackers.scrobbleAll(this@CosmiStreamActivity, "start", r, progress())
            } else if (!playing && scrobbling) {
                scrobbling = false
                Trakt.scrobble(this@CosmiStreamActivity, "pause", r, progress())
                Trackers.scrobbleAll(this@CosmiStreamActivity, "pause", r, progress())
            }
        }

        /** Player closing (after a final poll): scrobble stop. */
        fun onRelease() {
            val r = ref ?: return
            if (!everScrobbled) return
            scrobbling = false
            Trakt.scrobble(this@CosmiStreamActivity, "stop", r, progress())
            Trackers.scrobbleAll(this@CosmiStreamActivity, "stop", r, progress())
        }
    }

    /** Released with the player (see [releasePlayer]). */
    private var playerExtrasRelease: (() -> Unit)? = null

    // endregion

    // region subtitles settings (android-integrations)

    private fun buildSubtitleSettings(body: LinearLayout) {
        body.addView(groupLabel("Subtitles"))
        val preferred = OnlineSubtitles.preferred(prefs)
        val prefText = preferred.joinToString(", ") { SubtitlesCore.languageName(it) }.ifBlank { "None" }
        val maxValues = listOf(3, 5, 10, 0)
        val maxLabels = listOf("3", "5", "10", "All")
        val curMax = OnlineSubtitles.maxPerLanguage(prefs)
        body.addView(group(listOf(
            row("Preferred languages", prefText, trailing = chevron()) { showSubtitleLanguages() },
            toggleRow("Auto-load online subtitles", "When a video has no subtitles in a preferred language, add the best online match",
                OnlineSubtitles.KEY_AUTO, true),
            row("Results per language", "Online subtitles listed per language in the player",
                trailing = valueText(maxLabels[maxValues.indexOf(curMax).takeIf { it >= 0 } ?: 1])) {
                choose("Results per language", maxLabels, maxLabels[maxValues.indexOf(curMax).takeIf { it >= 0 } ?: 1]) { i ->
                    prefs.edit().putInt(OnlineSubtitles.KEY_MAX, maxValues[i]).apply(); renderShell()
                }
            },
            toggleRow("OpenSubtitles v3", "Built-in Stremio subtitle add-on (no account needed). Installed add-ons that provide " +
                "subtitles are asked too.", OnlineSubtitles.KEY_BUILTIN, true)
        ), hasIcons = false))
    }

    /** Ordered preferred subtitle languages: tap one to move it up or remove it; add more from a list. */
    private fun showSubtitleLanguages() {
        val current = OnlineSubtitles.preferred(prefs).toMutableList()
        fun save() {
            prefs.edit().putString(OnlineSubtitles.KEY_PREFERRED, SubtitlesCore.encodePreferred(current)).apply()
            if (screenTag == TAG_SHELL && (settingsPage == PAGE_SUBTITLES || settingsPage == PAGE_PLAYER)) renderShell()
        }
        val labels = current.mapIndexed { i, c -> "${i + 1}. ${SubtitlesCore.languageName(c)}" } + "+ Add language" + "Reset to default"
        AlertDialog.Builder(this)
            .setTitle("Preferred subtitle languages")
            .setItems(labels.toTypedArray()) { _, which ->
                when {
                    which < current.size -> {
                        val code = current[which]
                        val options = listOfNotNull(if (which > 0) "Move up" else null, "Remove")
                        AlertDialog.Builder(this)
                            .setTitle(SubtitlesCore.languageName(code))
                            .setItems(options.toTypedArray()) { _, o ->
                                if (options[o] == "Move up") { current.removeAt(which); current.add(which - 1, code) } else current.removeAt(which)
                                save()
                                showSubtitleLanguages()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                    which == current.size -> {
                        val choices = SubtitlesCore.COMMON_LANGUAGES.filter { it !in current }
                            .sortedBy { SubtitlesCore.languageName(it).lowercase() }
                        AlertDialog.Builder(this)
                            .setTitle("Add language")
                            .setItems(choices.map { SubtitlesCore.languageName(it) }.toTypedArray()) { _, i ->
                                current += choices[i]
                                save()
                                showSubtitleLanguages()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                    else -> {
                        prefs.edit().remove(OnlineSubtitles.KEY_PREFERRED).apply()
                        current.clear(); current += SubtitlesCore.defaultPreferred()
                        save()
                    }
                }
            }
            .setNegativeButton("Done", null)
            .show()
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
                // The list endpoint (newest first) includes pre-releases; /releases/latest would skip them.
                val json = org.json.JSONArray(body).optJSONObject(0) ?: JSONObject()
                val tag = json.optString("tag_name").removePrefix("v").removePrefix("V")
                val htmlUrl = json.optString("html_url", RELEASES_PAGE_URL)
                var apkUrl: String? = null
                var sumsUrl: String? = null
                var sumsSigUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    // Prefer the APK matching this device's primary ABI (much smaller than the universal APK),
                    // falling back to universal, then any signed APK.
                    val apks = ArrayList<Pair<String, String>>()
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name")
                        val dl = a.optString("browser_download_url")
                        // Only this project's release downloads (CodeFloe or the GitHub mirror), like the desktop.
                        if (!isAllowedReleaseAssetUrl(dl)) continue
                        if (name == "SHA256SUMS") sumsUrl = dl
                        if (name == "SHA256SUMS.sig") sumsSigUrl = dl
                        if (name.endsWith(".apk", ignoreCase = true) &&
                            !name.contains("unsigned", ignoreCase = true) &&
                            !name.contains("debug", ignoreCase = true)
                        ) {
                            apks += name to dl
                        }
                    }
                    for (abi in Build.SUPPORTED_ABIS) {
                        val match = apks.firstOrNull { it.first.contains(abi, ignoreCase = true) }
                        if (match != null) {
                            apkUrl = match.second
                            break
                        }
                    }
                    if (apkUrl == null) {
                        apkUrl = apks.firstOrNull { it.first.contains("universal", ignoreCase = true) }?.second
                            ?: apks.firstOrNull()?.second
                    }
                }
                mainHandler.post {
                    val dismissed = prefs.getString("dismissed_update_version", null)
                    if (tag.isNotBlank() && ReleaseAssetMatcher.isNewer(CURRENT_VERSION, tag)) {
                        latestApkUrl = apkUrl
                        latestSumsUrl = sumsUrl
                        latestSumsSigUrl = sumsSigUrl
                        latestReleaseUrl = htmlUrl
                        if (interactive || dismissed != tag) {
                            latestVersion = tag
                            rerender()
                        }
                        if (interactive) {
                            if (apkUrl != null) startAndroidUpdate(tag, apkUrl)
                            else openUrl(htmlUrl)
                        }
                    } else {
                        if (latestVersion != null) {
                            latestVersion = null
                            latestApkUrl = null
                            rerender()
                        }
                        if (interactive) {
                            Toast.makeText(this, AppI18n.t("CosmiStream v$CURRENT_VERSION is up to date."), Toast.LENGTH_SHORT).show()
                        }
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

    /** Sleek themed in-app APK updater: downloads the ABI-matched APK and launches Android's installer automatically. */
    private fun startAndroidUpdate(version: String, apkUrl: String) {
        if (!isAllowedReleaseAssetUrl(apkUrl)) {
            openUrl(latestReleaseUrl)
            return
        }
        val sumsUrl = latestSumsUrl
        val sumsSigUrl = latestSumsSigUrl
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)

        val card = vbox().apply {
            background = rounded(surfaceColor(), 22, strokeColor = dividerColor(), strokeDp = 1)
            setPadding(dp(22), dp(22), dp(22), dp(20))
        }
        val head = hbox()
        val badgeIcon = FrameLayout(this).apply {
            background = rounded(withAlpha(accentColor(), 46), 14)
            addView(icon(R.drawable.ic_download, 22, accentColor()), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        head.addView(badgeIcon, lp(dp(44), dp(44)) { marginEnd = dp(14) })
        val headCol = vbox()
        val heading = text("Updating CosmiStream", 18f, textColor(), tfBold)
        val verPill = text("v$CURRENT_VERSION  →  v$version", 12f, accentColor(), tfBold).apply {
            background = rounded(withAlpha(accentColor(), 36), 999)
            setPadding(dp(10), dp(3), dp(10), dp(3))
        }
        headCol.addView(heading)
        headCol.addView(verPill, lp(WRAP, WRAP) { topMargin = dp(5) })
        head.addView(headCol, lp(0, WRAP) { weight = 1f })
        card.addView(head)

        val statusTxt = text("Connecting to CodeFloe Releases…", 14f, textColor(), tfMedium).apply {
            setPadding(0, dp(16), 0, dp(4))
        }
        val detailTxt = text("Selecting matching ABI package", 12.5f, mutedColor(), tfRegular)
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
            progressTintList = ColorStateList.valueOf(accentColor())
            indeterminateTintList = ColorStateList.valueOf(accentColor())
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(textColor(), 36))
        }
        card.addView(statusTxt)
        card.addView(detailTxt)
        card.addView(progress, lp(MATCH, dp(6)) { topMargin = dp(14); bottomMargin = dp(18) })

        val btnRow = hbox().apply { gravity = Gravity.END }
        card.addView(btnRow, lp(MATCH, WRAP))

        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setCancelable(false)
            setContentView(card)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window?.setLayout((contentWidthPx() * 0.88f).toInt().coerceAtMost(dp(460)), WRAP)
        }

        val cancelBtn = pill("Cancel", primary = false) {
            cancelled.set(true)
            detailTxt.text = "Cancelling…"
            dialog.dismiss()
        }
        btnRow.addView(cancelBtn)
        dialog.show()

        fun launchInstaller(apkFile: File) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                heading.text = "Allow App Installs"
                statusTxt.text = "Enable \"Install unknown apps\" for CosmiStream, then tap Install Now."
                detailTxt.text = apkFile.name
                btnRow.removeAllViews()
                btnRow.addView(pill("Close", primary = false) { dialog.dismiss() })
                btnRow.addView(pill("Open Settings", primary = false) {
                    runCatching {
                        startActivity(Intent(
                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName")
                        ))
                    }
                }, lp(WRAP, WRAP) { marginStart = dp(8) })
                btnRow.addView(pill("Install Now", primary = true) { launchInstaller(apkFile) }, lp(WRAP, WRAP) { marginStart = dp(8) })
                return
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                startActivity(intent)
                dialog.dismiss()
            }.onFailure { ex ->
                heading.text = "Installer Failed"
                statusTxt.text = ex.message ?: "Could not open Android package installer."
                btnRow.removeAllViews()
                btnRow.addView(pill("Open Releases", primary = false) { openUrl(latestReleaseUrl) })
                btnRow.addView(pill("Close", primary = true) { dialog.dismiss() }, lp(WRAP, WRAP) { marginStart = dp(8) })
            }
        }

        executor.execute {
            val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
            val dest = File(updatesDir, "CosmiStream-v$version.apk")
            val part = File(updatesDir, "CosmiStream-v$version.apk.part")
            try {
                // Clear old cached APKs to avoid filling cache.
                updatesDir.listFiles()?.forEach { if (it != part) it.delete() }
                mainHandler.post { if (!cancelled.get() && !isDestroyed) detailTxt.text = "Verifying release checksums…" }
                val expectedSha = fetchVerifiedApkSha256(apkUrl, sumsUrl, sumsSigUrl)
                val sha = java.security.MessageDigest.getInstance("SHA-256")
                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "CosmiStream-Android/$CURRENT_VERSION")
                }
                val code = conn.responseCode
                if (!isAllowedReleaseRedirect(conn.url)) {
                    conn.disconnect()
                    throw java.io.IOException("Refusing untrusted redirect host: ${conn.url?.host}")
                }
                if (code !in 200..299) throw java.io.IOException("Download failed (HTTP $code)")
                val total = conn.contentLengthLong
                val maxBytes = 400L * 1024L * 1024L
                conn.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(32 * 1024)
                        var copied = 0L
                        var lastUi = 0L
                        while (true) {
                            if (cancelled.get()) throw InterruptedException("Cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            copied += n
                            if (copied > maxBytes) throw java.io.IOException("APK exceeded size limit")
                            out.write(buf, 0, n)
                            sha.update(buf, 0, n)
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastUi >= 120L || copied == total) {
                                lastUi = now
                                val c = copied
                                mainHandler.post {
                                    if (cancelled.get() || isDestroyed) return@post
                                    statusTxt.text = "Downloading CosmiStream v$version…"
                                    if (total > 0L) {
                                        val pct = ((c * 100L) / total).toInt().coerceIn(0, 100)
                                        progress.isIndeterminate = false
                                        progress.progress = pct
                                        detailTxt.text = String.format(
                                            java.util.Locale.US,
                                            "%.1f / %.1f MB · %d%%",
                                            c / (1024.0 * 1024.0),
                                            total / (1024.0 * 1024.0),
                                            pct
                                        )
                                    } else {
                                        detailTxt.text = String.format(
                                            java.util.Locale.US,
                                            "%.1f MB downloaded",
                                            c / (1024.0 * 1024.0)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val actualSha = sha.digest().joinToString("") { b -> (b.toInt() and 0xff).toString(16).padStart(2, '0') }
                if (!java.security.MessageDigest.isEqual(actualSha.toByteArray(Charsets.US_ASCII), expectedSha.toByteArray(Charsets.US_ASCII))) {
                    throw java.io.IOException("Downloaded update does not match the release SHA-256 checksum; it was discarded.")
                }
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) throw java.io.IOException("Could not finalize downloaded APK")
                mainHandler.post {
                    if (cancelled.get() || isDestroyed) return@post
                    progress.isIndeterminate = false
                    progress.progress = 100
                    heading.text = "Ready to Install"
                    statusTxt.text = "Launching installer…"
                    detailTxt.text = dest.name
                    launchInstaller(dest)
                }
            } catch (_: InterruptedException) {
                part.delete()
            } catch (t: Throwable) {
                part.delete()
                mainHandler.post {
                    if (cancelled.get() || isDestroyed) return@post
                    progress.visibility = View.GONE
                    heading.text = "Update Failed"
                    statusTxt.text = t.message ?: "Download error"
                    detailTxt.text = "You can also download directly from CodeFloe Releases."
                    btnRow.removeAllViews()
                    btnRow.addView(pill("Open Releases", primary = false) { openUrl(latestReleaseUrl) })
                    btnRow.addView(pill("Close", primary = true) { dialog.dismiss() }, lp(WRAP, WRAP) { marginStart = dp(8) })
                }
            }
        }
    }

    // region update verification (same scheme as desktop AutoUpdateClient)

    /** Release asset URLs the updater accepts: this project's release downloads on CodeFloe or the GitHub mirror. */
    private fun isAllowedReleaseAssetUrl(url: String?): Boolean {
        if (url == null || !url.startsWith("https://")) return false
        return runCatching {
            val u = java.net.URI(url)
            val h = u.host?.lowercase(Locale.ROOT)
            val path = u.path.orEmpty()
            h != null && u.rawUserInfo == null && (u.port == -1 || u.port == 443) &&
                (h == "codefloe.com" || h == "github.com") &&
                path.startsWith(RELEASE_DOWNLOAD_PATH) && !path.contains("/../")
        }.getOrDefault(false)
    }

    /** Where a release download may end up after redirects (Forgejo attachments / GitHub's asset CDN). */
    private fun isAllowedReleaseRedirect(url: URL?): Boolean {
        if (url == null || !url.protocol.equals("https", ignoreCase = true)) return false
        if (isAllowedReleaseAssetUrl(url.toString())) return true
        val h = url.host?.lowercase(Locale.ROOT) ?: return false
        return h == "codefloe.com" || h.endsWith(".codefloe.com") ||
            h == "objects.githubusercontent.com" || h == "release-assets.githubusercontent.com"
    }

    /** Small release file (SHA256SUMS / .sig) from an allowed release URL, at most [maxBytes]. Blocking. */
    private fun fetchReleaseBytes(url: String, maxBytes: Int): ByteArray {
        if (!isAllowedReleaseAssetUrl(url)) throw java.io.IOException("Untrusted release URL: $url")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CosmiStream-Android/$CURRENT_VERSION")
        }
        try {
            val code = conn.responseCode
            if (!isAllowedReleaseRedirect(conn.url)) throw java.io.IOException("Refusing untrusted redirect host: ${conn.url?.host}")
            if (code !in 200..299) throw java.io.IOException("HTTP $code for $url")
            val out = java.io.ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > maxBytes) throw java.io.IOException("Release file too large: $url")
                    out.write(buf, 0, n)
                }
            }
            return out.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    /** Platform Ed25519 verifier initialised with the release-signing key, or null when unavailable (Android < 13). */
    private fun releaseSignatureVerifier(): java.security.Signature? = runCatching {
        val keyBytes = android.util.Base64.decode(RELEASE_SIGNING_KEY, android.util.Base64.DEFAULT)
        val key = java.security.KeyFactory.getInstance("Ed25519")
            .generatePublic(java.security.spec.X509EncodedKeySpec(keyBytes))
        java.security.Signature.getInstance("Ed25519").apply { initVerify(key) }
    }.getOrNull()

    /**
     * Downloads SHA256SUMS (+ SHA256SUMS.sig), verifies the Ed25519 signature when this Android version has Ed25519
     * (API 33+; older devices rely on the allow-listed HTTPS release hosts only), and returns the lower-case hex
     * SHA-256 listed for the APK's file name. Throws when anything is missing or doesn't verify. Blocking.
     */
    private fun fetchVerifiedApkSha256(apkUrl: String, sumsUrl: String?, sumsSigUrl: String?): String {
        if (sumsUrl == null) {
            throw java.io.IOException("This release has no SHA256SUMS; refusing to install it automatically. Download it from the releases page.")
        }
        val sums = fetchReleaseBytes(sumsUrl, 256 * 1024)
        val verifier = releaseSignatureVerifier()
        if (verifier != null) {
            if (sumsSigUrl == null) {
                throw java.io.IOException("This release has no SHA256SUMS.sig; refusing to install it automatically.")
            }
            val sigText = String(fetchReleaseBytes(sumsSigUrl, 4096), Charsets.US_ASCII).filterNot { it.isWhitespace() }
            val sig = runCatching { android.util.Base64.decode(sigText, android.util.Base64.DEFAULT) }.getOrNull()
            val ok = sig != null && sig.size == 64 &&
                runCatching { verifier.update(sums); verifier.verify(sig) }.getOrDefault(false)
            if (!ok) throw java.io.IOException("The release signature (SHA256SUMS.sig) is invalid; refusing to install this update.")
        }
        val basename = Uri.parse(apkUrl).lastPathSegment.orEmpty()
        val lineRe = Regex("^([0-9a-fA-F]{64}) [ *](.+)$")
        val expected = String(sums, Charsets.UTF_8).lineSequence().mapNotNull { line ->
            val m = lineRe.matchEntire(line.trim()) ?: return@mapNotNull null
            val name = m.groupValues[2].trim().substringAfterLast('/')
            if (name == basename) m.groupValues[1].lowercase(Locale.ROOT) else null
        }.firstOrNull()
        return expected ?: throw java.io.IOException("SHA256SUMS has no entry for $basename; refusing to install this update.")
    }

    // endregion

    /** Diagnostics for a bug report: nothing personal (no accounts, add-ons or history). */
    private fun bugReportInfo(): String {
        val engine = when (prefs.getString("player_engine", "mpv")) { "vlc" -> "VLC"; "justplayer" -> "Just Player"; else -> "mpv" }
        val tv = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
        return buildString {
            append("- CosmiStream: v").append(CURRENT_VERSION).append(" (Android)\n")
            append("- Android: ").append(android.os.Build.VERSION.RELEASE).append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
            append("- Device: ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
            append(if (tv) " (TV)" else "").append("\n")
            append("- ABI: ").append(android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "?").append("\n")
            append("- Player: ").append(engine).append("\n")
            append("- UI language: ").append(java.util.Locale.getDefault().toLanguageTag())
        }
    }

    /**
     * The app's own recent logcat lines (an app may read its own log without any permission), redacted: URLs,
     * tokens, magnets, info hashes and IP addresses are masked. Call off the main thread.
     */
    private fun recentDebugLog(maxLines: Int = 60, maxChars: Int = 3500): String = runCatching {
        val proc = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "300", "--pid=" + android.os.Process.myPid())
            .redirectErrorStream(true).start()
        val lines = proc.inputStream.bufferedReader().readLines()
        proc.waitFor()
        val out = ArrayDeque<String>()
        var total = 0
        for (raw in lines.asReversed()) {
            if (out.size >= maxLines) break
            if (raw.isBlank() || raw.startsWith("-----")) continue
            var l = LogRedact.text(raw)
                .replace(Regex("(?i)magnet:\\?\\S+"), "magnet:?…")
                .replace(Regex("(?i)\\b[0-9a-f]{40}\\b"), "<hash>")
                .replace(Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b"), "<ip>")
            if (l.length > 300) l = l.take(300) + "…"
            if (total + l.length + 1 > maxChars) break
            total += l.length + 1
            out.addFirst(l)
        }
        out.joinToString("\n")
    }.getOrDefault("")

    private fun bugReportUrl(): String {
        val log = recentDebugLog()
        val body = "**What happened?**\n\n\n**What did you expect?**\n\n\n**Steps to reproduce**\n1. \n\n**Environment**\n" + bugReportInfo() +
            (if (log.isEmpty()) "" else "\n\n<details><summary>Debug log (last lines, secrets removed; check before posting)</summary>\n\n```\n$log\n```\n</details>")
        val enc = { v: String -> java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
        return "https://codefloe.com/BarisBayraktar/CosmiStream/issues/new?title=" + enc("[Android] ") + "&body=" + enc(body)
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
        /** Broadcast from the PiP window's play / pause action (package-scoped, receiver not exported). */
        private const val ACTION_PIP_TOGGLE = "app.cosmistream.android.action.PIP_TOGGLE"
        /** One-time acknowledgements of security notices. */
        private const val PREF_ADDON_TRUST_ACK = "ack_addon_code_trust"
        private const val PREF_CLEARTEXT_CRED_ACK = "ack_cleartext_credentials"
        private const val PREF_WT_REQUIRE_TLS = "wt_require_tls"
        private const val PREF_TORRENT_OPEN_PORTS = "torrent_open_router_ports"
        /** Optional public torrent-index search (Bitsearch, BT4G) on Details; off by default. */
        private const val PREF_TORRENT_SEARCH = "streaming_torrent_search"
        /** Fetch a torrent row's metadata when it is focused / hovered (on by default). */
        private const val PREF_TORRENT_PREFETCH = "streaming_torrent_prefetch"
        private const val TORRENT_PREFETCH_DELAY_MS = 350L
        private const val PREF_WT_HIDE_TITLE = "wt_hide_title"
        private const val PAGE_INTERFACE = "Interface"
        private const val PAGE_PROFILE = "Manage Profiles"
        private const val PAGE_THEME = "Themes"
        private const val PAGE_SOURCES = "Sources & Add-ons"
        private const val PAGE_METADATA = "Metadata"
        private const val PAGE_PLAYER = "Player"
        private const val PAGE_STREAMING = "Streaming"
        private const val PAGE_SUBTITLES = "Subtitles"
        private const val PAGE_WATCH_TOGETHER = "Watch Together"
        private const val PAGE_SYNC = "Sync & Ratings"
        private const val PAGE_TRACKERS = "Trackers"
        private const val PAGE_YOUTUBE = "YouTube"
        private const val PAGE_ABOUT = "About"
        private const val PAGE_JELLYFIN = "Jellyfin / Emby / Silo"
        private const val PAGE_NOTIFY = "Notifications"
        private const val PAGE_DOWNLOADS = "Downloads"
        private const val PAGE_MARKETPLACE = "Marketplace"
        private const val PAGE_CLOUDSTREAM = "CloudStream"
        private const val TAG_DOWNLOADS = "downloads"
        private const val NO_DISTRIBUTOR_TEXT = "No UnifiedPush distributor found. Install one, such as Sunup, ntfy or NextPush " +
            "(F-Droid or Play Store), then come back here."
        private const val NOTIFY_ROLES_TEXT = "Instant alerts need two parts: a UnifiedPush distributor app on this device (Sunup, ntfy, " +
            "NextPush…) delivers the pushes, and the CosmiStream notifier, a small server you host yourself, sends them. " +
            "Until a notifier is connected, CosmiStream checks for new releases on this device every few hours."
        private const val JF_LOG_TAG = "CosmiStreamJellyfin"
        private const val JF_PAGE_SIZE = 60
        /** View collection types that get a "Latest in …" row on Home. */
        private val JF_LATEST_TYPES = setOf("movies", "tvshows", "homevideos", "boxsets", "musicvideos", "music", "")
        /** View collection types with a library screen (movies + series grid, music, photo / home-video folders, books). */
        private val JF_BROWSABLE_TYPES = setOf("movies", "tvshows", "boxsets", "", "music", "photos", "homevideos", "books")
        /** Quality menu caps (bit/s); anything below the original forces a server transcode. */
        private val JF_BITRATES = listOf(20_000_000L, 10_000_000L, 8_000_000L, 4_000_000L, 2_000_000L, 1_000_000L)
        private const val JF_PROGRESS_INTERVAL_MS = 10_000L
        private const val JF_BOOK_DIR = "jellyfin-books"
        private const val JF_BOOK_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val AVATAR_PX = 256
        private const val SAMPLE_SINTEL = "https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4"
        private const val SAMPLE_TEARS = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8"
        private const val SAMPLE_BUNNY = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
        private const val SAMPLE_BIPBOP = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
        private const val SAMPLE_LIVE = "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8"
        private const val PRESET_PLAYLIST = "https://iptv-org.github.io/iptv/categories/science.m3u"
        private val CURRENT_VERSION: String get() = BuildConfig.VERSION_NAME
        private val STREAM_RES_REGEX = Regex("\\b(2160p|4k|1440p|1080p|720p|480p)\\b", RegexOption.IGNORE_CASE)
        /** Resolution tabs of the stream picker, best first ("Other" = no resolution in the text; "HDR" alone isn't one). */
        private val STREAM_RES_BUCKETS = listOf("4K", "1440p", "1080p", "720p", "SD", "Other")
        private val RES_4K_REGEX = Regex("\\b(2160p|4k|uhd)\\b", RegexOption.IGNORE_CASE)
        private val RES_1440_REGEX = Regex("\\b(1440p|2k)\\b", RegexOption.IGNORE_CASE)
        private val RES_1080_REGEX = Regex("\\b(1080p|1080i|fhd)\\b", RegexOption.IGNORE_CASE)
        private val RES_720_REGEX = Regex("\\b720p\\b", RegexOption.IGNORE_CASE)
        private val RES_SD_REGEX = Regex("\\b(576p|540p|480p|360p|240p|sd|dvdrip|dvdscr|dvd)\\b", RegexOption.IGNORE_CASE)

        /** Which resolution tab a stream belongs to, from its quality / name / title / description text. */
        private fun streamResolutionOf(vararg parts: String?): String {
            val t = parts.filterNotNull().joinToString(" ")
            return when {
                RES_4K_REGEX.containsMatchIn(t) -> "4K"
                RES_1440_REGEX.containsMatchIn(t) -> "1440p"
                RES_1080_REGEX.containsMatchIn(t) -> "1080p"
                RES_720_REGEX.containsMatchIn(t) -> "720p"
                RES_SD_REGEX.containsMatchIn(t) -> "SD"
                else -> "Other"
            }
        }
        private val STREAM_SIZE_REGEX = Regex("(\\d+(?:[.,]\\d+)?)\\s?(GB|MB|GiB|MiB)\\b", RegexOption.IGNORE_CASE)
        private val STREAM_SEEDS_REGEX = Regex("(?:👤\\s*|\\bseeds?:?\\s*)(\\d+)", RegexOption.IGNORE_CASE)
        private val STREAM_SOURCE_REGEX = Regex("⚙️?\\s*([^\\n👤💾]+)")
        private val STREAM_DV_REGEX = Regex("\\b(?:DV|DoVi|Dolby[ ._-]?Vision)\\b", RegexOption.IGNORE_CASE)
        private val STREAM_HDR_REGEX = Regex("\\bHDR(?:10\\+?)?\\b", RegexOption.IGNORE_CASE)
        private val STREAM_HEVC_REGEX = Regex("\\b(?:HEVC|x265|H\\.?265)\\b", RegexOption.IGNORE_CASE)
        private val STREAM_ATMOS_REGEX = Regex("\\bAtmos\\b", RegexOption.IGNORE_CASE)
        private const val HERO_ROTATE_MS = 8_000L
        /** Most channels read from one M3U playlist (the list itself only renders the first few hundred matches). */
        private const val M3U_MAX_CHANNELS = 20_000
        private val USER_AGENT: String get() = "CosmiStream-Android/" + BuildConfig.VERSION_NAME
        private const val TAG_SHELL = "shell"
        private const val HOME_ROW_SIZE = 25
        private const val SEARCH_DEBOUNCE_MS = 400L
        private const val STREAM_CACHE_MS = 5 * 60_000L
        private const val SEEK_STEP_MS = 10_000L
        private const val LONG_SEEK_MS = 30_000L
        private const val CONTROLS_HIDE_MS = 4_000L
        private const val DELAY_STEP_MS = 100L
        private val SPEEDS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)
        /** Made-up ids that older builds gave some samples, mapped to the corrected sample ids (one-time migration). */
        private val LEGACY_SAMPLE_IDS = mapOf(
            "tt4821368" to "tt4957236",
            "tt9054692" to "blender:spring",
            "tt2184991" to "blender:charge",
            "tt3091421" to "blender:wing-it"
        )
        private const val RELEASES_API_URL =
            "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases?limit=1"
        private const val RELEASES_PAGE_URL =
            "https://codefloe.com/BarisBayraktar/CosmiStream/releases"
        /** Release path prefix every update asset URL must live under (CodeFloe and the GitHub mirror). */
        private const val RELEASE_DOWNLOAD_PATH = "/BarisBayraktar/CosmiStream/releases/download/"
        /** Ed25519 release-signing public key (X.509 SubjectPublicKeyInfo, base64) — same key the desktop embeds. */
        private const val RELEASE_SIGNING_KEY = "MCowBQYDK2VwAyEAF+/pTC+j3UfRGR5ZEtEHfpyjvFBwRv+vnyp9eLb023U="
    }
}

private val ART_PALETTE = listOf(
    "#7A2B45" to "#12162A", "#1A4A70" to "#0D1222", "#3A3488" to "#101428", "#24635A" to "#0F1822",
    "#7A4A1C" to "#131524", "#4A3F7A" to "#0E1120", "#2F6B3F" to "#0E181C", "#74407A" to "#121324"
)

/** Stable generated-art colours per title id (used while artwork loads, or when there is none). */
private fun artPalette(id: String): Pair<String, String> = ART_PALETTE[(id.hashCode() and 0x7FFFFFFF) % ART_PALETTE.size]

/** (1, 2) -> "S01E02" (ASCII digits regardless of locale). */
private fun episodeCode(season: Int, episode: Int): String =
    "S" + season.toString().padStart(2, '0') + "E" + episode.toString().padStart(2, '0')

/** "S01E02" -> (1, 2). */
private fun parseEp(code: String?): Pair<Int, Int>? {
    val m = Regex("""S(\d+)E(\d+)""").find(code ?: return null) ?: return null
    val season = m.groupValues[1].toIntOrNull() ?: return null
    val episode = m.groupValues[2].toIntOrNull() ?: return null
    return season to episode
}

/** "S01E02" -> "S1 E2". */
private fun shortEp(code: String?): String? {
    val (season, episode) = parseEp(code) ?: return code
    return "S$season E$episode"
}

/** Just Player (github.com/moneytoo/Player), offered as an external engine with resume. */
private const val JUST_PLAYER_PKG = "com.brouken.player"

/** Stream names that announce Dolby Vision or HDR10+ (DV, DoVi, Dolby Vision, HDR10+, HDR10Plus); not DVD / plain HDR10. */
private val DV_OR_HDR10P = Regex("""(?<![a-z0-9])(dv|dovi|dolby[ ._-]?vision|hdr10\+|hdr10[ ._-]?plus)(?![a-z0-9])""", RegexOption.IGNORE_CASE)

private fun isDolbyVisionOrHdr10Plus(text: String?): Boolean = text != null && DV_OR_HDR10P.containsMatchIn(text)
