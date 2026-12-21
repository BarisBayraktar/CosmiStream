package app.cosmistream.android

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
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
        val duration: String,
        val synopsis: String,
        val epCode: String?,
        val nextEpCode: String?,
        val nextEpTitle: String?,
        val progress: Int,
        val artTopHex: String,
        val artBottomHex: String
    )

    private val catalog = listOf(
        ShowItem("tt1727587", "Sintel", "Series", 2026, "8.9", "4K · DV", "42m",
            "A lone wanderer crosses frozen realms searching for the dragon she once rescued.",
            "S01E02", "S01E03", "The Obsidian Gate", 64, "#582438", "#12162A"),
        ShowItem("tt2285752", "Tears of Steel", "Movie", 2025, "8.4", "4K · HDR10", "1h 54m",
            "Scientists race to rewrite a crucial memory inside a neon-drenched Amsterdam.",
            null, null, null, 38, "#1A3E5C", "#0D1222"),
        ShowItem("tt4821368", "Cosmos Laundromat", "Series", 2026, "8.7", "4K · HDR10+", "38m",
            "A strange traveler offers a chance to live any life across infinite worlds.",
            "S01E04", "S01E05", "First Cycle", 82, "#2D2A66", "#101428"),
        ShowItem("tt9054692", "Spring", "Movie", 2024, "8.6", "4K · HDR10", "1h 28m",
            "A shepherdess and her hound confront ancient spirits above the mist.",
            null, null, null, 0, "#204E48", "#0F1822"),
        ShowItem("tt2184991", "Charge", "Series", 2026, "8.5", "4K · DV", "48m",
            "An intruder outsmarts autonomous guardians inside an orbital power plant.",
            "S02E01", "S02E02", "High Voltage", 21, "#623E1A", "#131524")
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("cosmistream_prefs", MODE_PRIVATE) }

    private var activeTab = "Home"
    private var activeProfile = "Default"
    private var profiles = mutableListOf("Default")
    private var heroIndex = 0
    private var libraryFilter = "All"
    private var librarySort = "Last Watched"
    private var activeTheme: AppTheme = AppTheme.BUILT_IN.firstOrNull { it.id == "oled-obsidian" } ?: AppTheme.BUILT_IN.first()
    private var customThemes = mutableListOf<AppTheme>()
    private var customWebSources = mutableListOf<WebSource>()
    private var libraryIds = mutableSetOf("tt1727587", "tt4821368")
    private var latestVersion: String? = null
    private var latestApkUrl: String? = null
    private var latestReleaseUrl: String = RELEASES_PAGE_URL
    private var deepLinkNotice: String? = null
    private var playerTickRunnable: Runnable? = null

    private lateinit var rootContainer: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadSavedState()
        deepLinkNotice = parseMediaDeepLink(intent?.data)
        rootContainer = FrameLayout(this)
        setContentView(rootContainer)
        if (deepLinkNotice != null) renderShell() else renderProfileGate()

        if (prefs.getBoolean("update_auto", true)) {
            checkForUpdates(interactive = false)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPlayerTick()
        executor.shutdownNow()
    }

    private fun loadSavedState() {
        customThemes.clear()
        val rawCustom = prefs.getStringSet("custom_themes", emptySet()).orEmpty()
        for (entry in rawCustom) {
            runCatching { AppTheme.fromJson(entry) }.getOrNull()?.let { customThemes += it }
        }
        val savedThemeId = prefs.getString("theme_id", "oled-obsidian") ?: "oled-obsidian"
        activeTheme = allThemes().firstOrNull { it.id == savedThemeId } ?: AppTheme.BUILT_IN.first()
        prefs.getStringSet("library_ids", null)?.let { libraryIds = it.toMutableSet() }
        val savedProfiles = prefs.getStringSet("profiles", null)?.filter { it.isNotBlank() }?.sorted()
        if (!savedProfiles.isNullOrEmpty()) {
            profiles = savedProfiles.toMutableList()
        }
        activeProfile = prefs.getString("active_profile", profiles.first()) ?: profiles.first()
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

    private fun activeMetadataProviderFor(item: ShowItem): MetadataProvider {
        val override = prefs.getString("meta_override_${item.id}", null)
        val raw = override ?: if (item.type.equals("Series", ignoreCase = true)) {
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

    private fun bgColor() = Color.parseColor(activeTheme.backgroundHex)
    private fun sidebarColor() = Color.parseColor(activeTheme.sidebarHex)
    private fun surfaceColor() = Color.parseColor(activeTheme.surfaceHex)
    private fun accentColor() = Color.parseColor(activeTheme.accentHex)
    private fun secondaryColor() = Color.parseColor(activeTheme.secondaryAccentHex)
    private fun textColor() = Color.parseColor(activeTheme.textHex)
    private fun mutedColor() = Color.parseColor(activeTheme.mutedTextHex)

    private fun onAccentColor(): Int {
        val c = accentColor()
        val lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
        return if (lum > 0.52) Color.parseColor("#0B132B") else Color.parseColor("#F8FAFC")
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(fill: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
        }

    private fun focusableBg(normalFill: Int, radiusDp: Int, borderColor: Int = Color.parseColor("#2A3554")): StateListDrawable {
        val focused = roundedBg(normalFill, radiusDp, accentColor(), 2)
        val normal = roundedBg(normalFill, radiusDp, borderColor, 1)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun renderShell() {
        stopPlayerTick()
        window.statusBarColor = bgColor()
        window.navigationBarColor = bgColor()

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor())
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top Navigation Bar (Phone + Android TV D-pad friendly)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(sidebarColor())
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }

        val isLightSidebar = (0.299 * Color.red(sidebarColor()) + 0.587 * Color.green(sidebarColor()) + 0.114 * Color.blue(sidebarColor())) / 255.0 > 0.52
        val iconView = ImageView(this).apply {
            setImageResource(if (isLightSidebar) R.drawable.ic_logo_light else R.drawable.ic_logo_dark)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        val brand = TextView(this).apply {
            text = "CosmiStream"
            setTextColor(textColor())
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), 0, dp(18), 0)
        }
        topBar.addView(iconView)
        topBar.addView(brand)

        val navScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (tab in listOf("Home", "Discover", "Library", "Sources", "IPTV", "Settings")) {
            val active = tab == activeTab
            val pill = TextView(this).apply {
                text = tab
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (active) onAccentColor() else mutedColor())
                background = if (active) roundedBg(accentColor(), 999) else focusableBg(surfaceColor(), 999)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    activeTab = tab
                    renderShell()
                }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(8)
            navRow.addView(pill, lp)
        }
        navScroll.addView(navRow)
        topBar.addView(navScroll)

        // Top-right Profile Switcher Pill (Screenshot 1 inspired)
        val profilePill = pillButton("◉ $activeProfile ▾", primary = false) {
            showProfileSwitcherDialog()
        }
        topBar.addView(profilePill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(8)
        })
        shell.addView(topBar)

        // Optional Auto-Update Banner
        if (latestVersion != null) {
            shell.addView(buildUpdateBanner())
        }

        // Optional Deep-Link Banner
        deepLinkNotice?.let { mediaId ->
            val notice = TextView(this).apply {
                text = "Deep link opened: $mediaId"
                setTextColor(accentColor())
                textSize = 13f
                setPadding(dp(20), dp(8), dp(20), dp(4))
            }
            shell.addView(notice)
        }

        // Scrollable Body
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(28))
        }

        when (activeTab) {
            "Home" -> buildHome(body)
            "Discover" -> buildGridSection(body, "Discover", catalog)
            "Library" -> buildLibrarySection(body)
            "Sources" -> buildSourcesSection(body)
            "IPTV" -> buildIptv(body)
            "Settings" -> buildSettings(body)
        }

        scroll.addView(body)
        shell.addView(scroll)

        rootContainer.removeAllViews()
        rootContainer.addView(shell)
    }

    private fun buildUpdateBanner(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(Color.parseColor("#2A2215"), 12, accentColor(), 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(18), dp(10), dp(18), 0)
            layoutParams = lp
        }
        val msg = TextView(this).apply {
            text = "✦ CosmiStream v$latestVersion is available"
            setTextColor(accentColor())
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btn = pillButton("Download APK", primary = true) {
            openUrl(latestApkUrl ?: latestReleaseUrl)
        }
        bar.addView(msg)
        bar.addView(btn)
        return bar
    }

    private fun renderProfileGate() {
        stopPlayerTick()
        window.statusBarColor = bgColor()
        window.navigationBarColor = bgColor()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(bgColor())
            setPadding(dp(24), dp(36), dp(24), dp(32))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        root.addView(TextView(this).apply {
            text = "Who's watching?"
            setTextColor(textColor())
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(32))
        })

        val rowScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val avatarPalette = listOf("#3E60B2", "#AC722E", "#308A6C", "#8E4286", "#B83E4A")
        for ((idx, name) in profiles.withIndex()) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isFocusable = true
                isClickable = true
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener {
                    activeProfile = name
                    prefs.edit().putString("active_profile", name).apply()
                    renderShell()
                }
            }
            val circle = TextView(this).apply {
                text = name.first().uppercaseChar().toString()
                textSize = 32f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = focusableBg(Color.parseColor(avatarPalette[idx % avatarPalette.size]), 999, Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(dp(92), dp(92))
            }
            col.addView(circle)
            col.addView(TextView(this).apply {
                text = name
                setTextColor(textColor())
                textSize = 15f
                setPadding(0, dp(10), 0, 0)
            })
            row.addView(col)
        }

        // Circular "+ Add New" profile item
        val addCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true
            isClickable = true
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { showAddProfileDialog { renderProfileGate() } }
        }
        addCol.addView(TextView(this).apply {
            text = "+"
            textSize = 36f
            setTextColor(mutedColor())
            gravity = Gravity.CENTER
            background = focusableBg(surfaceColor(), 999)
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92))
        })
        addCol.addView(TextView(this).apply {
            text = "Add New"
            setTextColor(mutedColor())
            textSize = 15f
            setPadding(0, dp(10), 0, 0)
        })
        row.addView(addCol)
        rowScroll.addView(row)
        root.addView(rowScroll)

        // Bottom logo anchor
        val isLightBg = (0.299 * Color.red(bgColor()) + 0.587 * Color.green(bgColor()) + 0.114 * Color.blue(bgColor())) / 255.0 > 0.52
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(44), 0, 0)
            addView(ImageView(this@CosmiStreamActivity).apply {
                setImageResource(if (isLightBg) R.drawable.ic_logo_light else R.drawable.ic_logo_dark)
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            })
            addView(TextView(this@CosmiStreamActivity).apply {
                text = "CosmiStream"
                setTextColor(textColor())
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), 0, 0, 0)
            })
        }
        root.addView(brandRow)

        rootContainer.removeAllViews()
        rootContainer.addView(root)
    }

    private fun showProfileSwitcherDialog() {
        val options = (profiles + "+ Add Profile" + "Profile Picker Screen").toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Switch Profile ($activeProfile)")
            .setItems(options) { _, which ->
                when {
                    which < profiles.size -> {
                        activeProfile = profiles[which]
                        prefs.edit().putString("active_profile", activeProfile).apply()
                        renderShell()
                    }
                    which == profiles.size -> showAddProfileDialog { renderShell() }
                    else -> renderProfileGate()
                }
            }
            .show()
    }

    private fun showAddProfileDialog(onDone: () -> Unit) {
        val input = EditText(this).apply { hint = "Profile name" }
        AlertDialog.Builder(this)
            .setTitle("Add Profile")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val clean = input.text.toString().trim()
                if (clean.isNotEmpty() && profiles.none { it.equals(clean, ignoreCase = true) }) {
                    profiles.add(clean)
                    activeProfile = clean
                    prefs.edit()
                        .putStringSet("profiles", profiles.toSet())
                        .putString("active_profile", clean)
                        .apply()
                    onDone()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun buildHome(body: LinearLayout) {
        val hero = catalog[heroIndex.mod(catalog.size)]
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor(hero.artTopHex), bgColor())
            ).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), accentColor())
            }
            setPadding(dp(20), dp(22), dp(20), dp(18))
        }

        val badgeRow = TextView(this).apply {
            text = "★ ${hero.rating}   ·   ${hero.quality}   ·   ${hero.type}   ·   INTRO SKIP"
            setTextColor(accentColor())
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
        }
        val heroTitle = TextView(this).apply {
            text = hero.title
            setTextColor(textColor())
            textSize = 30f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(4))
        }
        val heroSyn = TextView(this).apply {
            text = hero.synopsis
            setTextColor(mutedColor())
            textSize = 14f
            setPadding(0, 0, 0, dp(16))
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val playBtn = pillButton("▶  Play ${hero.epCode ?: "Now"}", primary = true) {
            openPlayerOverlay(hero)
        }
        val detailsBtn = pillButton("View Details", primary = false) {
            openDetailsView(hero)
        }
        val inLib = hero.id in libraryIds
        val libBtn = pillButton(if (inLib) "✓ Library" else "+ Library", primary = false) {
            if (hero.id in libraryIds) libraryIds.remove(hero.id) else libraryIds.add(hero.id)
            prefs.edit().putStringSet("library_ids", libraryIds).apply()
            renderShell()
        }
        btnRow.addView(playBtn)
        btnRow.addView(detailsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(8)
        })
        btnRow.addView(libBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(8)
        })

        // Carousel prev / dots / next row
        val carouselRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        carouselRow.addView(pillButton("‹", primary = false) {
            heroIndex = (heroIndex - 1).mod(catalog.size)
            renderShell()
        })
        val dots = TextView(this).apply {
            text = catalog.indices.joinToString("  ") { if (it == heroIndex.mod(catalog.size)) "●" else "○" }
            setTextColor(accentColor())
            textSize = 12f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        carouselRow.addView(dots)
        carouselRow.addView(pillButton("›", primary = false) {
            heroIndex = (heroIndex + 1).mod(catalog.size)
            renderShell()
        })

        heroCard.addView(badgeRow)
        heroCard.addView(heroTitle)
        heroCard.addView(heroSyn)
        heroCard.addView(btnRow)
        heroCard.addView(carouselRow)
        body.addView(heroCard)

        // Continue Watching row
        body.addView(sectionTitle("Continue Watching"))
        body.addView(horizontalRow(catalog.filter { it.progress > 0 }, wide = true))

        // Trending row
        body.addView(sectionTitle("Trending on CosmiStream"))
        body.addView(horizontalRow(catalog, wide = false))
    }

    private fun buildLibrarySection(body: LinearLayout) {
        body.addView(sectionTitle("Library · $activeProfile"))
        val filterScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (f in listOf("All", "Movie", "Series")) {
            filterRow.addView(pillButton(f, primary = f == libraryFilter) {
                libraryFilter = f
                renderShell()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
            })
        }
        for (s in listOf("Last Watched", "A-Z", "Z-A")) {
            filterRow.addView(pillButton(s, primary = s == librarySort) {
                librarySort = s
                renderShell()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
            })
        }
        filterScroll.addView(filterRow)
        body.addView(filterScroll)

        var items = catalog.filter { it.id in libraryIds && (libraryFilter == "All" || it.type.equals(libraryFilter, ignoreCase = true)) }
        items = when (librarySort) {
            "A-Z" -> items.sortedBy { it.title }
            "Z-A" -> items.sortedByDescending { it.title }
            else -> items
        }
        if (items.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "Nothing in $activeProfile's library for this filter."
                setTextColor(mutedColor())
                textSize = 14f
                setPadding(0, dp(14), 0, 0)
            })
        } else {
            body.addView(horizontalRow(items, wide = false).apply { setPadding(0, dp(14), 0, 0) })
        }
    }

    /** Full-screen Nuvio / Stremio Kai-style Details + Episodes + Stream Sources view. */
    private fun openDetailsView(item: ShowItem) {
        stopPlayerTick()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bgColor())
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(32))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(pillButton("← Back", primary = false) { renderShell() })
        val curProv = activeMetadataProviderFor(item)
        val curLang = prefs.getString("meta_language", "en-US") ?: "en-US"
        topRow.addView(pillButton("Metadata: ${curProv.name} ($curLang) ▾", primary = false) {
            val allProvs = MetadataProvider.entries
            val labels = (listOf("Auto (Settings Default)") + allProvs.map { it.displayName }).toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Metadata Picker · ${item.title}")
                .setItems(labels) { _, which ->
                    val ed = prefs.edit()
                    if (which == 0) ed.remove("meta_override_${item.id}")
                    else ed.putString("meta_override_${item.id}", allProvs[which - 1].name)
                    ed.apply()
                    openDetailsView(item)
                }
                .show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            }
        })
        col.addView(topRow)
        col.addView(TextView(this).apply {
            text = item.title
            setTextColor(textColor())
            textSize = 30f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(4))
        })
        val mdblistSuffix = if (prefs.getBoolean("meta_mdblist", true)) "  ·  🍅 91%  ·  MC 84" else ""
        col.addView(TextView(this).apply {
            text = "${item.year}  ·  ${item.type}  ·  ${item.duration}  ·  ★ ${item.rating}$mdblistSuffix  ·  ${curProv.name}"
            setTextColor(accentColor())
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = item.synopsis
            setTextColor(mutedColor())
            textSize = 14.5f
            setPadding(0, dp(10), 0, dp(16))
        })

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(pillButton("▶ Play ${item.epCode ?: "Now"}", primary = true) { openPlayerOverlay(item) })
        val inLib = item.id in libraryIds
        actions.addView(pillButton(if (inLib) "✓ In Library" else "+ Library", primary = false) {
            if (item.id in libraryIds) libraryIds.remove(item.id) else libraryIds.add(item.id)
            prefs.edit().putStringSet("library_ids", libraryIds).apply()
            openDetailsView(item)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            }
        })
        col.addView(actions)

        col.addView(sectionTitle("Available Streams"))
        val streams = listOf(
            Triple("Open Cinema · 4K DV", "${item.title}.2160p.DV.HDR10+.HEVC", "4.8 GB · Direct HTTPS · IntroDB Skip"),
            Triple("Torrentio · 4K HDR", "${item.title}.2160p.WEB-DL.x265", "6.2 GB · 284 seeders · Multi-Sub"),
            Triple("Jellyfin · Direct Play", "${item.title} (Local Server)", "5.4 GB · Zero Transcoding")
        )
        for ((tag, title, sub) in streams) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = focusableBg(surfaceColor(), 14)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isFocusable = true
                isClickable = true
                setOnClickListener { openPlayerOverlay(item) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                }
            }
            card.addView(TextView(this).apply {
                text = tag
                setTextColor(accentColor())
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
            })
            card.addView(TextView(this).apply {
                text = title
                setTextColor(textColor())
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
            card.addView(TextView(this).apply {
                text = sub
                setTextColor(mutedColor())
                textSize = 12f
            })
            col.addView(card)
        }

        scroll.addView(col)
        rootContainer.removeAllViews()
        rootContainer.addView(scroll)
    }

    private fun buildGridSection(body: LinearLayout, title: String, items: List<ShowItem>) {
        body.addView(sectionTitle(title))
        if (items.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "Nothing here yet."
                setTextColor(mutedColor())
                textSize = 14f
                setPadding(0, dp(12), 0, 0)
            })
            return
        }
        body.addView(horizontalRow(items, wide = false))
    }

    private fun buildSourcesSection(body: LinearLayout) {
        body.addView(sectionTitle("Open & Custom Web Sources"))
        body.addView(pillButton("+ Add HTTPS Web Source", primary = true) { showAddWebSourceDialog() })
        for (src in allWebSources()) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = focusableBg(surfaceColor(), 14)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                isFocusable = true
                isClickable = true
                setOnClickListener { openUrl(src.url) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                }
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "${src.name}  ·  ${src.category}"
                setTextColor(textColor())
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })
            info.addView(TextView(this).apply {
                text = src.description
                setTextColor(mutedColor())
                textSize = 12.5f
            })
            card.addView(info)
            card.addView(TextView(this).apply {
                text = "OPEN ↗"
                setTextColor(accentColor())
                setTypeface(null, Typeface.BOLD)
                textSize = 12.5f
            })
            body.addView(card)
        }
    }

    private fun showAddWebSourceDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(6))
        }
        val nameIn = EditText(this).apply { hint = "Source name" }
        val urlIn = EditText(this).apply { hint = "https://..."; setText("https://") }
        val catIn = EditText(this).apply { hint = "Category"; setText("Web Media") }
        layout.addView(nameIn); layout.addView(urlIn); layout.addView(catIn)
        AlertDialog.Builder(this)
            .setTitle("Add Custom Web Source")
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

    private fun buildIptv(body: LinearLayout) {
        body.addView(sectionTitle("Live IPTV & XMLTV EPG"))
        val channels = listOf(
            Triple("NASA TV UHD", "Science & Space", "ISS Live Earth Views (4K)"),
            Triple("Blender Open Cinema", "Movies", "Sintel · Director's Cut"),
            Triple("World News 24", "News", "Global Evening Briefing")
        )
        for ((name, group, now) in channels) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = focusableBg(surfaceColor(), 14)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                isFocusable = true
                isClickable = true
                setOnClickListener { openPlayerOverlay(catalog.first()) }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(10)
                layoutParams = lp
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "$name  ·  $group"
                setTextColor(textColor())
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })
            info.addView(TextView(this).apply {
                text = "Now: $now"
                setTextColor(mutedColor())
                textSize = 13f
            })
            card.addView(info)
            card.addView(TextView(this).apply {
                text = "▶ LIVE"
                setTextColor(accentColor())
                setTypeface(null, Typeface.BOLD)
                textSize = 12.5f
            })
            body.addView(card)
        }
    }

    private fun buildSettings(body: LinearLayout) {
        // 1. Appearance & Custom Themes
        body.addView(sectionTitle("Appearance & Custom Themes"))
        val themeRowScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val themeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (theme in allThemes()) {
            val selected = theme.id == activeTheme.id
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(
                    Color.parseColor(theme.surfaceHex),
                    14,
                    if (selected) Color.parseColor(theme.accentHex) else Color.parseColor("#2A3554"),
                    if (selected) 2 else 1
                )
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    activeTheme = theme
                    prefs.edit().putString("theme_id", theme.id).apply()
                    renderShell()
                }
                val lp = LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.marginEnd = dp(10)
                layoutParams = lp
            }
            card.addView(View(this).apply {
                background = roundedBg(Color.parseColor(theme.accentHex), 999)
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(8))
            })
            card.addView(TextView(this).apply {
                text = theme.name
                setTextColor(Color.parseColor(theme.textHex))
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(8), 0, 0)
            })
            card.addView(TextView(this).apply {
                text = if (selected) "ACTIVE" else if (theme.builtIn) "Preset" else "Custom"
                setTextColor(Color.parseColor(theme.accentHex))
                textSize = 11f
            })
            themeRow.addView(card)
        }
        themeRowScroll.addView(themeRow)
        body.addView(themeRowScroll)

        body.addView(pillButton("+ Add Custom Theme", primary = true) { showCreateThemeDialog() }.apply {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(12)
            layoutParams = lp
        })

        // 2. Metadata Picker (Nuvio-Style)
        body.addView(sectionTitle("Metadata Picker (Nuvio-Style)"))
        val movieProv = prefs.getString("meta_movie_provider", MetadataProvider.TMDB.name) ?: MetadataProvider.TMDB.name
        body.addView(settingToggleCard("Movies Metadata Provider", "Tap to cycle TMDB / CINEMETA / TVDB / ADDON_NATIVE", movieProv) {
            val vals = MetadataProvider.entries
            val next = vals[(vals.indexOfFirst { it.name == movieProv } + 1) % vals.size]
            prefs.edit().putString("meta_movie_provider", next.name).apply()
            renderShell()
        })
        val seriesProv = prefs.getString("meta_series_provider", MetadataProvider.TMDB.name) ?: MetadataProvider.TMDB.name
        body.addView(settingToggleCard("Series Metadata Provider", "Tap to cycle provider for TV series & episodes", seriesProv) {
            val vals = MetadataProvider.entries
            val next = vals[(vals.indexOfFirst { it.name == seriesProv } + 1) % vals.size]
            prefs.edit().putString("meta_series_provider", next.name).apply()
            renderShell()
        })
        val langs = listOf("en-US", "tr-TR", "de-DE", "es-ES", "fr-FR", "ja-JP")
        val curLang = prefs.getString("meta_language", "en-US") ?: "en-US"
        body.addView(settingToggleCard("Metadata Language", "Preferred language for titles, synopses & artwork", curLang) {
            val next = langs[(langs.indexOf(curLang) + 1) % langs.size]
            prefs.edit().putString("meta_language", next).apply()
            renderShell()
        })
        val artProv = prefs.getString("meta_artwork_provider", ArtworkProvider.PRIMARY_PROVIDER.name) ?: ArtworkProvider.PRIMARY_PROVIDER.name
        body.addView(settingToggleCard("Poster / Artwork Provider", "Match primary, TMDB, RPDB, or Fanart.tv", artProv) {
            val vals = ArtworkProvider.entries
            val next = vals[(vals.indexOfFirst { it.name == artProv } + 1) % vals.size]
            prefs.edit().putString("meta_artwork_provider", next.name).apply()
            renderShell()
        })
        val mdblistOn = prefs.getBoolean("meta_mdblist", true)
        body.addView(settingToggleCard("MDBList Multi-Source Ratings", "Show IMDb, Rotten Tomatoes & Metacritic ratings", if (mdblistOn) "ON" else "OFF") {
            prefs.edit().putBoolean("meta_mdblist", !mdblistOn).apply()
            renderShell()
        })

        // 3. Intro Skip & Next Episode
        body.addView(sectionTitle("Intro Skip & Next Episode (Nuvio-Style)"))
        val introMode = prefs.getString("skip_intro", "PROMPT") ?: "PROMPT"
        body.addView(settingToggleCard("Skip Intro Mode", "Tap to cycle PROMPT / AUTO_SKIP / OFF", introMode) {
            val next = when (introMode) {
                "PROMPT" -> "AUTO_SKIP"
                "AUTO_SKIP" -> "OFF"
                else -> "PROMPT"
            }
            prefs.edit().putString("skip_intro", next).apply()
            renderShell()
        })
        val autoNext = prefs.getBoolean("next_autoplay", true)
        body.addView(settingToggleCard("Auto-play Next Episode", "Show Up Next countdown at credits", if (autoNext) "ON" else "OFF") {
            prefs.edit().putBoolean("next_autoplay", !autoNext).apply()
            renderShell()
        })

        // 3. Auto-Update
        body.addView(sectionTitle("Auto-Update"))
        val autoUpd = prefs.getBoolean("update_auto", true)
        body.addView(settingToggleCard("Auto-check on Startup", "Current version: v$CURRENT_VERSION", if (autoUpd) "ON" else "OFF") {
            prefs.edit().putBoolean("update_auto", !autoUpd).apply()
            renderShell()
        })
        body.addView(pillButton("Check for Updates Now", primary = true) { checkForUpdates(interactive = true) }.apply {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(10)
            layoutParams = lp
        })
    }

    private fun showCreateThemeDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(6))
        }
        val nameIn = EditText(this).apply { hint = "Theme name (e.g. Sunset Gold)"; setText("My Theme") }
        val bgIn = EditText(this).apply { hint = "Background (#RRGGBB)"; setText(activeTheme.backgroundHex) }
        val surfIn = EditText(this).apply { hint = "Surface (#RRGGBB)"; setText(activeTheme.surfaceHex) }
        val accIn = EditText(this).apply { hint = "Accent (#RRGGBB)"; setText(activeTheme.accentHex) }
        layout.addView(nameIn); layout.addView(bgIn); layout.addView(surfIn); layout.addView(accIn)

        AlertDialog.Builder(this)
            .setTitle("Create Custom Theme")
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

    /** Interactive Nuvio-style Player HUD powered by :core SkipController & NextEpisodeController. */
    private fun openPlayerOverlay(item: ShowItem) {
        stopPlayerTick()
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
        val durationMs = 150_000L

        val stage = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#06080F"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(14))
            addView(pillButton("← Back", primary = false) { renderShell() })
            addView(TextView(this@CosmiStreamActivity).apply {
                text = "${item.title} ${item.epCode ?: ""}".trim()
                setTextColor(textColor())
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), 0, 0, 0)
            })
        }
        stage.addView(topBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val statusTxt = TextView(this).apply {
            text = "Playing · 0:08 / 2:30"
            setTextColor(mutedColor())
            textSize = 15f
            gravity = Gravity.CENTER
        }
        val jumpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(statusTxt)
            addView(jumpRow.apply { setPadding(0, dp(14), 0, 0) })
        }
        stage.addView(centerCol, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(dp(20), dp(12), dp(20), dp(24))
        }
        val skipPill = pillButton("Skip Intro ⏭", primary = true) {
            posMs = 38_000L
            Toast.makeText(this, "Skipped Intro", Toast.LENGTH_SHORT).show()
        }.apply { visibility = View.GONE }

        val upNextCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(surfaceColor(), 16, accentColor(), 2)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            visibility = View.GONE
        }
        val upNextTitle = TextView(this).apply {
            setTextColor(textColor())
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }
        val upNextSub = TextView(this).apply {
            setTextColor(accentColor())
            textSize = 13f
            setPadding(0, dp(2), 0, dp(10))
        }
        val upNextBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        upNextBtns.addView(pillButton("Cancel", primary = false) { nextCtrl.cancel() })
        upNextBtns.addView(pillButton("▶ Play Next", primary = true) {
            Toast.makeText(this, "Starting ${item.nextEpCode} · ${item.nextEpTitle}", Toast.LENGTH_SHORT).show()
            renderShell()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        })
        upNextCard.addView(upNextTitle)
        upNextCard.addView(upNextSub)
        upNextCard.addView(upNextBtns)

        dock.addView(skipPill)
        dock.addView(upNextCard)
        stage.addView(dock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        jumpRow.addView(pillButton("Test Intro (0:12)", primary = false) { posMs = 12_000L })
        jumpRow.addView(pillButton("Test Up Next (2:12)", primary = false) { posMs = 132_000L }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            }
        })

        val tick = object : Runnable {
            override fun run() {
                posMs = (posMs + 1000L).coerceAtMost(durationMs)
                val sec = (posMs / 1000L).toInt()
                statusTxt.text = "Playing · %d:%02d / 2:30".format(sec / 60, sec % 60)

                when (val s = skipCtrl.evaluate(posMs)) {
                    is SkipOverlayState.AutoSkip -> {
                        posMs = s.targetMs
                        skipPill.visibility = View.GONE
                        Toast.makeText(this@CosmiStreamActivity, "Auto-skipped Intro", Toast.LENGTH_SHORT).show()
                    }
                    is SkipOverlayState.Prompt -> {
                        skipPill.text = "${s.label} ⏭"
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
                        upNextTitle.text = "UP NEXT · ${n.next.displayTitle()}"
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

        rootContainer.removeAllViews()
        rootContainer.addView(stage)
    }

    private fun stopPlayerTick() {
        playerTickRunnable?.let { mainHandler.removeCallbacks(it) }
        playerTickRunnable = null
    }

    private fun horizontalRow(items: List<ShowItem>, wide: Boolean): View {
        val hsv = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (item in items) {
            val w = if (wide) dp(236) else dp(148)
            val h = if (wide) dp(148) else dp(218)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.parseColor(item.artTopHex), Color.parseColor(item.artBottomHex))
                ).apply {
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.parseColor("#2A3554"))
                }
                setPadding(dp(12), dp(12), dp(12), dp(12))
                isFocusable = true
                isClickable = true
                setOnClickListener { if (wide) openPlayerOverlay(item) else openDetailsView(item) }
                val lp = LinearLayout.LayoutParams(w, h)
                lp.marginEnd = dp(12)
                layoutParams = lp
            }
            card.addView(TextView(this).apply {
                text = if (wide && item.epCode != null) "${item.epCode} · ${item.quality}" else "★ ${item.rating} · ${item.quality}"
                setTextColor(accentColor())
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
            })
            card.addView(TextView(this).apply {
                text = item.title
                setTextColor(textColor())
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            card.addView(TextView(this).apply {
                text = "${item.year} · ${item.duration}"
                setTextColor(mutedColor())
                textSize = 12f
            })
            if (wide && item.progress > 0) {
                card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = item.progress
                    progressTintList = ColorStateList.valueOf(accentColor())
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply {
                        topMargin = dp(8)
                    }
                })
            }
            row.addView(card)
        }
        hsv.addView(row)
        return hsv
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(textColor())
        textSize = 19f
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(22), 0, dp(10))
    }

    private fun settingToggleCard(title: String, subtitle: String, value: String, onClick: () -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = focusableBg(surfaceColor(), 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isFocusable = true
            isClickable = true
            setOnClickListener { onClick() }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(8)
            layoutParams = lp
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply {
            text = title
            setTextColor(textColor())
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = subtitle
            setTextColor(mutedColor())
            textSize = 12.5f
        })
        card.addView(col)
        card.addView(TextView(this).apply {
            text = value
            setTextColor(onAccentColor())
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            background = roundedBg(accentColor(), 999)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        })
        return card
    }

    private fun pillButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (primary) onAccentColor() else textColor())
            background = if (primary) roundedBg(accentColor(), 999) else focusableBg(surfaceColor(), 999)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            isFocusable = true
            isClickable = true
            setOnClickListener { onClick() }
        }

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
                        renderShell()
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

    companion object {
        private const val CURRENT_VERSION = "0.1.0-alpha"
        private const val RELEASES_API_URL =
            "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases/latest"
        private const val RELEASES_PAGE_URL =
            "https://codefloe.com/BarisBayraktar/CosmiStream/releases"
    }
}
