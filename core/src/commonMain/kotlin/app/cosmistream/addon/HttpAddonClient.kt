package app.cosmistream.addon

import app.cosmistream.model.*
import app.cosmistream.sources.WebSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.cosmistream.addon.http.HttpClient
import app.cosmistream.addon.http.TextBody
import java.net.URI

/**
 * HTTP-based addon client for scraping web sources.
 * Implements catalog, metadata, streams, and subtitles for profile-scoped HTTPS web sources.
 */
class HttpAddonClient(
    private val source: WebSource,
    private val httpClient: HttpClient = HttpClient()
) : AddonClient {

    override val manifest = AddonManifest(
        id = source.id,
        name = source.name,
        version = "1.0",
        resources = setOf("catalog", "metadata", "streams"),
        types = setOf("movie", "episode", "show"),
        permissions = setOf(AddonPermission.NETWORK)
    )

    override suspend fun catalog(type: String, id: String, extra: Map<String, String>): List<MediaItem> {
        return withContext(Dispatchers.Default) {
            val url = buildSearchUrl(source.url, type, id)
            val html = fetchHtml(url)
            extractCatalogItems(html, source.id, type, id)
        }
    }

    override suspend fun meta(type: String, id: String): MediaItem? {
        return withContext(Dispatchers.Default) {
            val url = buildMetaUrl(source.url, type, id)
            val html = fetchHtml(url)
            extractMetadata(html, source.id, type, id)
        }
    }

    override suspend fun streams(type: String, id: String): List<StreamCandidate> {
        return withContext(Dispatchers.Default) {
            val url = buildStreamsUrl(source.url, type, id)
            val html = fetchHtml(url)
            extractStreams(html, source.id, type, id)
        }
    }

    override suspend fun subtitles(type: String, id: String): List<SubtitleCandidate> {
        return withContext(Dispatchers.Default) {
            val url = buildSubtitlesUrl(source.url, type, id)
            val html = fetchHtml(url)
            extractSubtitles(html, source.id, type, id)
        }
    }

    private fun buildSearchUrl(baseUrl: String, type: String, id: String): String {
        return when (type.lowercase()) {
            "movie" -> "$baseUrl/movie/$id/"
            "episode" -> "$baseUrl/episode/$id/"
            "show" -> "$baseUrl/show/$id/"
            else -> "$baseUrl/search?q=$id"
        }
    }

    private fun buildMetaUrl(baseUrl: String, type: String, id: String): String {
        return when (type.lowercase()) {
            "movie" -> "$baseUrl/movie/$id/"
            "episode" -> "$baseUrl/episode/$id/"
            "show" -> "$baseUrl/show/$id/"
            else -> "$baseUrl/search?q=$id"
        }
    }

    private fun buildStreamsUrl(baseUrl: String, type: String, id: String): String {
        return when (type.lowercase()) {
            "movie" -> "$baseUrl/movie/$id/watch"
            "episode" -> "$baseUrl/episode/$id/watch"
            "show" -> "$baseUrl/show/$id/watch"
            else -> "$baseUrl/search?q=$id"
        }
    }

    private fun buildSubtitlesUrl(baseUrl: String, type: String, id: String): String {
        return when (type.lowercase()) {
            "movie" -> "$baseUrl/movie/$id/subtitles"
            "episode" -> "$baseUrl/episode/$id/subtitles"
            "show" -> "$baseUrl/show/$id/subtitles"
            else -> "$baseUrl/search?q=$id"
        }
    }

    private suspend fun fetchHtml(url: String): String {
        return withContext(Dispatchers.IO) {
            try {
                val response = httpClient.get(url).body()
                response.text() ?: ""
            } catch (e: Exception) {
                println("Fetch error for $url: ${e.message}")
                ""
            }
        }
    }

    private fun extractCatalogItems(html: String, sourceId: String, type: String, id: String): List<MediaItem> {
        return emptyList() // TODO: Implement per-source scraping logic
    }

    private fun extractMetadata(html: String, sourceId: String, type: String, id: String): MediaItem? {
        return null // TODO: Implement per-source metadata extraction
    }

    private fun extractStreams(html: String, sourceId: String, type: String, id: String): List<StreamCandidate> {
        return emptyList() // TODO: Implement per-source stream URL extraction
    }

    private fun extractSubtitles(html: String, sourceId: String, type: String, id: String): List<SubtitleCandidate> {
        return emptyList() // TODO: Implement per-source subtitle extraction
    }

    companion object {
        val BUILT_IN_SOURCES = listOf(
            WebSource(
                id = "open.ihavenotv",
                name = "IHavenoTV",
                url = "https://ihavenotv.com/",
                category = "Documentaries",
                description = "Curated free online documentaries covering science, history, nature, and culture.",
                builtIn = true
            ),
            WebSource(
                id = "open.famelack",
                name = "Famelack",
                url = "https://famelack.com/",
                category = "Live TV & Webcams",
                description = "Free global live television streams, news broadcasts, radio, and public webcams.",
                builtIn = true
            ),
            WebSource(
                id = "open.uflix",
                name = "uflix.cc",
                url = "https://uflix.cc/",
                category = "Movies & Series",
                description = "Free ad-supported movies and TV series with multi-language support.",
                builtIn = true
            ),
            WebSource(
                id = "open.dizilla",
                name = "dizilla.so",
                url = "https://dizilla.so/",
                category = "Movies & Series",
                description = "Free ad-supported movies and TV series with multi-language support.",
                builtIn = true
            ),
            WebSource(
                id = "open.supercartoons",
                name = "supercartoons.net",
                url = "https://supercartoons.net/",
                category = "Cartoons & Kids",
                description = "Free ad-supported cartoons and kids' content with multi-language support.",
                builtIn = true
            )
        )

        fun createForSource(sourceId: String): HttpAddonClient? {
            return BUILT_IN_SOURCES.find { it.id == sourceId }?.let { client ->
                HttpAddonClient(client)
            }
        }
    }
}