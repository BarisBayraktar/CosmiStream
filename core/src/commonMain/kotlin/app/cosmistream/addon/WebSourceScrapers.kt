package app.cosmistream.addon

import app.cosmistream.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.cosmistream.addon.http.HttpClient
import app.cosmistream.addon.http.TextBody
import java.net.URI

/**
 * Concrete web source scrapers for built-in HTTPS sources.
 * Each scraper implements the AddonClient interface with domain-specific logic.
 */
object WebSourceScrapers {

    /**
     * IHavenoTV - Curated free online documentaries.
     * Structure: /movie/{id}/, /series/{id}/, /category/
     */
    object IHaveNoTvScraper : AddonClient {
        override val manifest = AddonManifest(
            id = "open.ihavenotv",
            name = "IHavenoTV",
            version = "1.0",
            resources = setOf("catalog", "metadata", "streams"),
            types = setOf("movie", "episode", "show"),
            permissions = setOf(AddonPermission.NETWORK)
        )

        private val httpClient = HttpClient()

        override suspend fun catalog(type: String, id: String, extra: Map<String, String>): List<MediaItem> {
            return withContext(Dispatchers.Default) {
                val url = "https://ihavenotv.com/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractCatalog(html, type, id)
            }
        }

        override suspend fun meta(type: String, id: String): MediaItem? {
            return withContext(Dispatchers.Default) {
                val url = "https://ihavenotv.com/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractMetadata(html, type, id)
            }
        }

        override suspend fun streams(type: String, id: String): List<StreamCandidate> {
            return withContext(Dispatchers.Default) {
                val url = "https://ihavenotv.com/movie/${id.replace("/", "_")}/watch"
                val html = fetchHtml(url)
                extractStreams(html, type, id)
            }
        }

        override suspend fun subtitles(type: String, id: String): List<SubtitleCandidate> {
            return emptyList() // TODO: Check if IHavenoTV provides subtitles
        }

        private suspend fun fetchHtml(url: String): String {
            return withContext(Dispatchers.IO) {
                try {
                    val response = httpClient.get(url).body() as? TextBody
                    response?.text() ?: ""
                } catch (e: Exception) {
                    System.err.println("Web source fetch failed (${e.javaClass.simpleName})")
                    ""
                }
            }
        }

        private fun extractCatalog(html: String, type: String, id: String): List<MediaItem> {
            // TODO: Parse IHavenoTV HTML structure to extract movie/series metadata
            return emptyList()
        }

        private fun extractMetadata(html: String, type: String, id: String): MediaItem? {
            // TODO: Extract title, year, description from IHavenoTV page
            return null
        }

        private fun extractStreams(html: String, type: String, id: String): List<StreamCandidate> {
            // TODO: Extract direct stream URLs (m3u8/mp4) from player embed
            return emptyList()
        }
    }

    /**
     * uflix.cc - Free ad-supported movies and TV series.
     * Structure: /movie/{id}/, /series/{id}/
     */
    object UflixScraper : AddonClient {
        override val manifest = AddonManifest(
            id = "open.uflix",
            name = "uflix.cc",
            version = "1.0",
            resources = setOf("catalog", "metadata", "streams"),
            types = setOf("movie", "episode", "show"),
            permissions = setOf(AddonPermission.NETWORK)
        )

        private val httpClient = HttpClient()

        override suspend fun catalog(type: String, id: String, extra: Map<String, String>): List<MediaItem> {
            return withContext(Dispatchers.Default) {
                val url = "https://uflix.cc/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractCatalog(html, type, id)
            }
        }

        override suspend fun meta(type: String, id: String): MediaItem? {
            return withContext(Dispatchers.Default) {
                val url = "https://uflix.cc/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractMetadata(html, type, id)
            }
        }

        override suspend fun streams(type: String, id: String): List<StreamCandidate> {
            return withContext(Dispatchers.Default) {
                val url = "https://uflix.cc/movie/${id.replace("/", "_")}/watch"
                val html = fetchHtml(url)
                extractStreams(html, type, id)
            }
        }

        override suspend fun subtitles(type: String, id: String): List<SubtitleCandidate> {
            return emptyList() // TODO: Check if uflix.cc provides subtitles
        }

        private suspend fun fetchHtml(url: String): String {
            return withContext(Dispatchers.IO) {
                try {
                    val response = httpClient.get(url).body() as? TextBody
                    response?.text() ?: ""
                } catch (e: Exception) {
                    System.err.println("Web source fetch failed (${e.javaClass.simpleName})")
                    ""
                }
            }
        }

        private fun extractCatalog(html: String, type: String, id: String): List<MediaItem> {
            // TODO: Parse uflix.cc HTML structure to extract movie/series metadata
            return emptyList()
        }

        private fun extractMetadata(html: String, type: String, id: String): MediaItem? {
            // TODO: Extract title, year, description from uflix.cc page
            return null
        }

        private fun extractStreams(html: String, type: String, id: String): List<StreamCandidate> {
            // TODO: Extract direct stream URLs (m3u8/mp4) from player embed
            return emptyList()
        }
    }

    /**
     * dizilla.so - Free ad-supported movies and TV series.
     * Structure: /movie/{id}/, /series/{id}/
     */
    object DizillaScraper : AddonClient {
        override val manifest = AddonManifest(
            id = "open.dizilla",
            name = "dizilla.so",
            version = "1.0",
            resources = setOf("catalog", "metadata", "streams"),
            types = setOf("movie", "episode", "show"),
            permissions = setOf(AddonPermission.NETWORK)
        )

        private val httpClient = HttpClient()

        override suspend fun catalog(type: String, id: String, extra: Map<String, String>): List<MediaItem> {
            return withContext(Dispatchers.Default) {
                val url = "https://dizilla.so/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractCatalog(html, type, id)
            }
        }

        override suspend fun meta(type: String, id: String): MediaItem? {
            return withContext(Dispatchers.Default) {
                val url = "https://dizilla.so/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractMetadata(html, type, id)
            }
        }

        override suspend fun streams(type: String, id: String): List<StreamCandidate> {
            return withContext(Dispatchers.Default) {
                val url = "https://dizilla.so/movie/${id.replace("/", "_")}/watch"
                val html = fetchHtml(url)
                extractStreams(html, type, id)
            }
        }

        override suspend fun subtitles(type: String, id: String): List<SubtitleCandidate> {
            return emptyList() // TODO: Check if dizilla.so provides subtitles
        }

        private suspend fun fetchHtml(url: String): String {
            return withContext(Dispatchers.IO) {
                try {
                    val response = httpClient.get(url).body() as? TextBody
                    response?.text() ?: ""
                } catch (e: Exception) {
                    System.err.println("Web source fetch failed (${e.javaClass.simpleName})")
                    ""
                }
            }
        }

        private fun extractCatalog(html: String, type: String, id: String): List<MediaItem> {
            // TODO: Parse dizilla.so HTML structure to extract movie/series metadata
            return emptyList()
        }

        private fun extractMetadata(html: String, type: String, id: String): MediaItem? {
            // TODO: Extract title, year, description from dizilla.so page
            return null
        }

        private fun extractStreams(html: String, type: String, id: String): List<StreamCandidate> {
            // TODO: Extract direct stream URLs (m3u8/mp4) from player embed
            return emptyList()
        }
    }

    /**
     * supercartoons.net - Free ad-supported cartoons and kids' content.
     * Structure: /movie/{id}/, /series/{id}/
     */
    object SuperCartoonsScraper : AddonClient {
        override val manifest = AddonManifest(
            id = "open.supercartoons",
            name = "supercartoons.net",
            version = "1.0",
            resources = setOf("catalog", "metadata", "streams"),
            types = setOf("movie", "episode", "show"),
            permissions = setOf(AddonPermission.NETWORK)
        )

        private val httpClient = HttpClient()

        override suspend fun catalog(type: String, id: String, extra: Map<String, String>): List<MediaItem> {
            return withContext(Dispatchers.Default) {
                val url = "https://supercartoons.net/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractCatalog(html, type, id)
            }
        }

        override suspend fun meta(type: String, id: String): MediaItem? {
            return withContext(Dispatchers.Default) {
                val url = "https://supercartoons.net/movie/${id.replace("/", "_")}/"
                val html = fetchHtml(url)
                extractMetadata(html, type, id)
            }
        }

        override suspend fun streams(type: String, id: String): List<StreamCandidate> {
            return withContext(Dispatchers.Default) {
                val url = "https://supercartoons.net/movie/${id.replace("/", "_")}/watch"
                val html = fetchHtml(url)
                extractStreams(html, type, id)
            }
        }

        override suspend fun subtitles(type: String, id: String): List<SubtitleCandidate> {
            return emptyList() // TODO: Check if supercartoons.net provides subtitles
        }

        private suspend fun fetchHtml(url: String): String {
            return withContext(Dispatchers.IO) {
                try {
                    val response = httpClient.get(url).body() as? TextBody
                    response?.text() ?: ""
                } catch (e: Exception) {
                    System.err.println("Web source fetch failed (${e.javaClass.simpleName})")
                    ""
                }
            }
        }

        private fun extractCatalog(html: String, type: String, id: String): List<MediaItem> {
            // TODO: Parse supercartoons.net HTML structure to extract movie/series metadata
            return emptyList()
        }

        private fun extractMetadata(html: String, type: String, id: String): MediaItem? {
            // TODO: Extract title, year, description from supercartoons.net page
            return null
        }

        private fun extractStreams(html: String, type: String, id: String): List<StreamCandidate> {
            // TODO: Extract direct stream URLs (m3u8/mp4) from player embed
            return emptyList()
        }
    }

    /**
     * Factory to create scrapers by source ID.
     */
    fun create(sourceId: String): AddonClient? = when (sourceId.lowercase()) {
        "open.ihavenotv" -> IHaveNoTvScraper
        "open.uflix" -> UflixScraper
        "open.dizilla" -> DizillaScraper
        "open.supercartoons" -> SuperCartoonsScraper
        // Sources without a dedicated scraper (e.g. open.famelack) use the generic HTTP addon client
        // (this was the separate WebSourceScrapers.create declared in AddonApi.kt).
        else -> HttpAddonClient.createForSource(sourceId)
    }

    /**
     * Creates a filtered HTTP client with uBlock-style ad filtering.
     */
    fun createFilteredClient(httpClient: HttpClient = HttpClient()): UBlockOriginFilters.FilteredHttpClient {
        return UBlockOriginFilters.createFilteredClient(httpClient)
    }
}