package app.cosmistream.addon

import app.cosmistream.addon.http.HttpClient
import app.cosmistream.addon.http.Request
import app.cosmistream.addon.http.Response
import app.cosmistream.addon.http.TextBody

/**
 * uBlock Origin-style domain blocklist for the web-source scrapers.
 *
 * [FilteredHttpClient] refuses requests whose host is (or is a subdomain of) a domain in
 * [AD_DOMAINS]: it returns an empty [BLOCKED_STATUS] response without touching the network.
 * Matching is by exact host or dot-separated host suffix, never by substring of the URL, so
 * `https://example.com/?doubleclick.net` is not blocked and `notdoubleclick.net` is not blocked.
 */
object UBlockOriginFilters {

    /** HTTP status used for synthetic "blocked" responses. */
    const val BLOCKED_STATUS: Int = 403

    /**
     * Common ad/tracker domains found on streaming sites.
     */
    val AD_DOMAINS = setOf(
        // General ad networks
        "doubleclick.net",
        "googlesyndication.com",
        "adservice.google.com",
        "google-analytics.com",

        // Video ad servers
        "vmap.mediavine.com",
        "fastly.pipedream.com",
        "123wp.net",

        // Pop-under/redirect trackers
        "popads.net",
        "adstext.com",
        "trafficjunky.com",
        "trkjmp.com",

        // Cookie banners
        "consent.cookiebot.com",
        "cdn.cookielauncher.com",

        // Analytics
        "pixel.wp.com",
        "stats.wp.com",
        "quantserve.com"
    )

    /**
     * Common video player embed patterns (informational; not applied to requests).
     */
    val VIDEO_PLAYER_PATTERNS = listOf(
        "\\.m3u8[\"']?\\s*[:=]\\s*[\"']?",
        "\\.mp4[\"']?\\s*[:=]\\s*[\"']?",
        "stream\\.hh\\.tv",
        "play\\.vidsrc\\.net",
        "watch\\.streamtape\\.com",
        "embed\\.clouddrive\\.cc"
    )

    /**
     * CSS selectors for common ad elements (informational; for HTML post-processing).
     */
    val AD_SELECTORS = listOf(
        "[class*='ad']",
        "[id*='ad']",
        ".video-overlay",
        ".player-overlay",
        ".popup-video",
        ".cookie-banner",
        ".consent-modal",
        ".privacy-popup"
    )

    /** True if [host] equals a blocked domain or is a subdomain of one. */
    fun isBlockedHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val h = host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
        return AD_DOMAINS.any { domain -> h == domain || h.endsWith(".$domain") }
    }

    /**
     * Creates a filtered HTTP client that applies uBlock-style filtering.
     */
    fun createFilteredClient(httpClient: HttpClient = HttpClient()): FilteredHttpClient {
        return FilteredHttpClient(httpClient)
    }

    class FilteredHttpClient(
        private val delegate: HttpClient
    ) : HttpClient() {

        override suspend fun <T> request(request: Request<T>): Response<T> {
            if (isBlockedHost(request.url().host)) {
                return Response(BLOCKED_STATUS, TextBody(""))
            }
            return delegate.request(request)
        }
    }
}
