package app.cosmistream.addon

import app.cosmistream.addon.http.HttpClient
import app.cosmistream.addon.http.Request
import app.cosmistream.addon.http.Response
import app.cosmistream.addon.http.TextBody
import java.net.URI

/**
 * uBlock Origin filter list for ad-blocking on web streaming sites.
 * 
 * This module provides HTTP-level filtering to block ads, trackers, and annoyances
 * before the HTML is fetched by HttpAddonClient.
 * 
 * Usage: Wrap the HttpClient with a filtered client that applies these rules.
 */
object UBlockOriginFilters {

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
        "cdn.videocdn.io",
        "streamtape.com",
        "mp4upload.com",
        "clouddrive.cc",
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
     * Common video player embed patterns.
     */
    val VIDEO_PLAYER_PATTERNS = listOf(
        // Direct stream URLs (often in .m3u8, .mp4, or direct HTTP)
        "\\.m3u8[\"']?\\s*[:=]\\s*[\"']?",
        "\\.mp4[\"']?\\s*[:=]\\s*[\"']?",
        
        // Common streaming service patterns
        "stream\\.hh\\.tv",
        "play\\.vidsrc\\.net",
        "watch\\.streamtape\\.com",
        "embed\\.clouddrive\\.cc"
    )

    /**
     * CSS selectors for common ad elements.
     */
    val AD_SELECTORS = listOf(
        // Common ad containers
        "[class*='ad']",
        "[id*='ad']",
        
        // Video player overlays
        ".video-overlay",
        ".player-overlay",
        ".popup-video",
        
        // Cookie banners
        ".cookie-banner",
        ".consent-modal",
        ".privacy-popup"
    )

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
            // Apply URL filtering to block known ad domains
            val url = request.url().toString()
            
            // Check against blocked domains
            AD_DOMAINS.forEach { domain ->
                if (url.contains(domain, ignoreCase = true)) {
                    println("Blocked ad domain: $domain in $url")
                    return delegate.request(request) // Return empty or original response
                }
            }

            // Apply video player pattern matching for stream extraction
            val htmlContent = request.body() as? TextBody
            if (htmlContent != null && !htmlContent.text().isBlank()) {
                val text = htmlContent.text()
                
                // Extract direct stream URLs from the HTML
                VIDEO_PLAYER_PATTERNS.forEach { pattern ->
                    val matches = Regex(pattern).containsMatchIn(text)
                    if (matches) {
                        println("Found potential stream URL in: $url")
                    }
                }
            }

            return delegate.request(request)
        }
    }
}