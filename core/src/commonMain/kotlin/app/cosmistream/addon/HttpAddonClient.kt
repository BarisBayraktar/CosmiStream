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
        val base = baseUrl.trimEnd('/')
        val e = encodeId(id)
        return when (type.lowercase()) {
            "movie" -> "$base/movie/$e/"
            "episode" -> "$base/episode/$e/"
            "show" -> "$base/show/$e/"
            else -> "$base/search?q=$e"
        }
    }

    private fun buildMetaUrl(baseUrl: String, type: String, id: String): String {
        val base = baseUrl.trimEnd('/')
        val e = encodeId(id)
        return when (type.lowercase()) {
            "movie" -> "$base/movie/$e/"
            "episode" -> "$base/episode/$e/"
            "show" -> "$base/show/$e/"
            else -> "$base/search?q=$e"
        }
    }

    private fun buildStreamsUrl(baseUrl: String, type: String, id: String): String {
        val base = baseUrl.trimEnd('/')
        val e = encodeId(id)
        return when (type.lowercase()) {
            "movie" -> "$base/movie/$e/watch"
            "episode" -> "$base/episode/$e/watch"
            "show" -> "$base/show/$e/watch"
            else -> "$base/search?q=$e"
        }
    }

    private fun buildSubtitlesUrl(baseUrl: String, type: String, id: String): String {
        val base = baseUrl.trimEnd('/')
        val e = encodeId(id)
        return when (type.lowercase()) {
            "movie" -> "$base/movie/$e/subtitles"
            "episode" -> "$base/episode/$e/subtitles"
            "show" -> "$base/show/$e/subtitles"
            else -> "$base/search?q=$e"
        }
    }

    /** Percent-encodes [id] for use as a path segment or query value. */
    private fun encodeId(id: String): String =
        java.net.URLEncoder.encode(id, "UTF-8").replace("+", "%20")

    private suspend fun fetchHtml(url: String): String {
        return withContext(Dispatchers.IO) {
            try {
                val response = httpClient.get(url).body()
                response.text() ?: ""
            } catch (e: Exception) {
                // Never log the URL: it can carry ids, tokens or query strings.
                System.err.println("Web source fetch failed (${e.javaClass.simpleName})")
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