package app.cosmistream.android

import java.text.Normalizer
import java.util.Locale

/**
 * The single settings on each Settings page, for the settings search. Written out here because building the pages to
 * look would also start their network calls. The words are the rows' English titles, so a result can be shown in the
 * app's language and its row found on the page.
 */
internal object SettingsIndex {
    private val MARKS = Regex("\\p{Mn}+")
    private val SPACE = Regex("\\s+")

    val TITLES: Map<String, List<String>> = mapOf(
        "Interface" to listOf(
            "Interface layout", "TV rendering", "App language", "Remember last profile", "Clear search history",
            "Home sections"),
        "Manage Profiles" to listOf(
            "Edit profile", "Switch profile", "Add profile", "Cloud sync"),
        "Themes" to listOf(
            "Theme presets", "Create custom theme", "App icon", "Profile screen background", "Preview profile screen"),
        "Sources & Add-ons" to listOf(
            "Add-ons", "Upload Kodi ZIP add-on", "CloudStream plugins", "Sort sources by quality", "Web sources",
            "Add web source", "Live TV"),
        "Metadata" to listOf(
            "Presentation", "Language", "TMDB API Key (Optional)", "Reset metadata overrides"),
        "Player" to listOf(
            "Player engine", "Dolby Vision & HDR10+ player", "Surround sound", "Audio passthrough (bitstream)",
            "Hardware-accelerated decoding", "Pause playback when minimized", "Picture-in-Picture on Home",
            "Skip Intro", "Skip Recap", "Skip Credits", "Auto-play Next Episode", "Up Next Countdown",
            "HDR Negotiation Policy", "Android Backend", "TV picture processing", "Match frame rate",
            "UPSCALING & GLSL SHADERS"),
        "Streaming" to listOf(
            "Streaming server", "Cache size", "Torrent profile", "Custom max connections", "Open router ports",
            "Public torrent-index search", "Video-site sources", "Prepare torrents on hover / focus",
            "Transcode profile"),
        "Audio & Subtitles" to listOf(
            "Preferred Subtitle Languages", "Preferred Audio Languages", "Auto-load online subtitles",
            "Results per language", "OpenSubtitles v3", "Subtitle appearance", "Bold"),
        "Watch Together" to listOf(
            "Syncplay Server", "Room Name", "Display Name", "Server Password (optional)", "Require encryption (TLS)",
            "Hide what I'm watching"),
        "Sync & Ratings" to listOf(
            "Trackers", "MDBList ratings", "Translate biographies & plots"),
        "Trackers" to listOf(
            "Sync all now", "MediaTracker · FOSS (MIT)", "Ryot · FOSS (GPL-3.0)", "Yamtrack · FOSS (AGPL-3.0)",
            "Watcharr · FOSS (MIT)", "Custom Scrobble Webhook · FOSS / Self-Hosted", "Letterboxd", "Simkl",
            "MDBList", "Anime", "Trakt", "Use your own Trakt API app", "Scrobble while watching",
            "Watchlist ↔ Library", "Up next on Home"),
        "YouTube" to listOf(
            "YouTube episodes on Details", "YouTube quality", "YouTube page & SponsorBlock"),
        "About" to listOf(
            "Check on startup", "Source Code", "Open-source licences", "Copy device info", "Auto-backup",
            "Auto-backup schedule", "Backup Password", "Backup now", "Restore from file", "Restore auto-backup",
            "App log", "Clear library"),
        "Jellyfin / Emby / Silo" to listOf(
            "Test connection", "Add another server"),
        "Notifications" to listOf(
            "Release notifications", "Mode", "Send test notification", "Check now", "Push notifier (UnifiedPush)",
            "Distributor"),
        "Downloads" to listOf(
            "Open downloads", "Wi-Fi only", "Downloads at the same time", "Seed after download", "Storage used",
            "Delete finished downloads"),
        "Marketplace" to listOf(
            "Add repository"),
        "CloudStream" to listOf(
            "Repositories", "Split TLS hello for CloudStream sites", "Plugins")
    )

    /** Lower case without accents, so "muzik" finds "Müzik" and "ISIK" finds "ışık". */
    fun fold(s: String): String =
        MARKS.replace(Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD), "").replace('ı', 'i')

    fun words(query: String): List<String> = fold(query).split(SPACE).filter { it.isNotEmpty() }

    /** Settings of [page] that [words] name, in English or through [translate]; the page's name may be among the words. */
    fun matches(page: String, words: List<String>, translate: (String) -> String): List<String> {
        if (words.isEmpty()) return emptyList()
        val pageWords = fold(page + " " + translate(page))
        return TITLES[page].orEmpty().filter { title ->
            val own = fold(title + " " + translate(title))
            words.any { it in own } && words.all { it in own || it in pageWords }
        }
    }
}
