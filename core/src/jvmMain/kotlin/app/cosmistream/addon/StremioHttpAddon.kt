package app.cosmistream.addon

import app.cosmistream.model.MediaId
import app.cosmistream.model.MediaItem
import app.cosmistream.model.MediaType
import app.cosmistream.net.SafeHttp
import app.cosmistream.net.UrlPolicy
import app.cosmistream.player.StreamResolver
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest

/**
 * Data-only Stremio protocol client. It never executes add-on code locally.
 *
 * Add-ons are third-party servers, so by default requests (and redirects) may only reach public
 * addresses. Pass [allowPrivateNetwork] = true only for an add-on the user self-hosts on the LAN.
 */
class StremioHttpAddon(
    baseUrl: String,
    override val manifest: AddonManifest,
    private val http: HttpClient = SafeHttp.newClient(),
    private val allowPrivateNetwork: Boolean = false
) : AddonClient {

    private val normalizedBaseUrl: String =
        SafeHttp.validateHttpUrl(baseUrl).toString().trimEnd('/')

    private suspend fun get(path: String): String {
        val uri = URI.create(normalizedBaseUrl + path)
        val req = HttpRequest.newBuilder(uri)
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .GET()
            .build()
        return SafeHttp.sendString(
            http, req, policy = UrlPolicy(allowPrivateNetwork = allowPrivateNetwork)
        ).body
    }

    override suspend fun catalog(
        type: String,
        id: String,
        extra: Map<String, String>
    ): List<MediaItem> {
        val t = SafeHttp.encodePathSegment(type)
        val i = SafeHttp.encodePathSegment(id)
        val extraSuffix = if (extra.isEmpty()) {
            ""
        } else {
            "/" + extra.entries.joinToString("&") { (k, v) ->
                "${SafeHttp.encodePathSegment(k)}=${SafeHttp.encodePathSegment(v)}"
            }
        }
        return StremioJson.catalog(get("/catalog/$t/$i$extraSuffix.json"))
    }

    override suspend fun meta(type: String, id: String): MediaItem? {
        val t = SafeHttp.encodePathSegment(type)
        val i = SafeHttp.encodePathSegment(id)
        return StremioJson.meta(get("/meta/$t/$i.json"))
    }

    override suspend fun streams(type: String, id: String): List<StreamCandidate> {
        val t = SafeHttp.encodePathSegment(type)
        val i = SafeHttp.encodePathSegment(id)
        return StremioJson.streams(get("/stream/$t/$i.json"))
    }

    override suspend fun subtitles(type: String, id: String): List<SubtitleCandidate> {
        val t = SafeHttp.encodePathSegment(type)
        val i = SafeHttp.encodePathSegment(id)
        return StremioJson.subtitles(get("/subtitles/$t/$i.json"))
    }
}

object StremioJson {
    fun streams(json: String): List<StreamCandidate> {
        val root = SafeHttp.json.parseToJsonElement(json).jsonObject
        val arr = root["streams"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj.str("name") ?: obj.str("title") ?: "Stream"
            val hintsObj = obj["behaviorHints"] as? JsonObject
            val hints = parseBehaviorHints(hintsObj)
            StreamCandidate(
                name = name,
                url = obj.str("url"),
                infoHash = obj.str("infoHash"),
                fileIdx = obj.int("fileIdx"),
                behaviorHints = hints
            )
        }
    }

    fun subtitles(json: String): List<SubtitleCandidate> {
        val root = SafeHttp.json.parseToJsonElement(json).jsonObject
        val arr = root["subtitles"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawUrl = obj.str("url") ?: return@mapNotNull null
            // Subtitle URLs are handed to the player/downloader: http(s) only, no CR/LF/NUL.
            val url = runCatching { StreamResolver.validateStreamUrl(rawUrl) }.getOrNull()
                ?: return@mapNotNull null
            SubtitleCandidate(
                id = obj.str("id") ?: url,
                url = url,
                lang = obj.str("lang")
            )
        }
    }

    /**
     * Flattens behaviorHints to string values. Values containing CR/LF/NUL are dropped (they could
     * inject headers or IPC lines downstream). `proxyHeaders` (`{"request": {...}, "response": {...}}`)
     * is flattened to `proxyHeaders.request.<Header-Name>` entries, keeping only RFC 7230 token header
     * names with clean values.
     */
    internal fun parseBehaviorHints(hintsObj: JsonObject?): Map<String, String> {
        if (hintsObj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in hintsObj) {
            if (k == "proxyHeaders") {
                val ph = v as? JsonObject ?: continue
                for ((direction, headers) in ph) {
                    if (direction != "request" && direction != "response") continue
                    val hObj = headers as? JsonObject ?: continue
                    for ((name, value) in hObj) {
                        val str = (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: continue
                        if (!HEADER_NAME.matches(name) || !isCleanValue(str)) continue
                        out["proxyHeaders.$direction.$name"] = str
                    }
                }
                continue
            }
            val str = (v as? JsonPrimitive)?.contentOrNull ?: continue
            if (!isCleanValue(str)) continue
            out[k] = str
        }
        return out
    }

    private val HEADER_NAME = Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}$")

    private fun isCleanValue(value: String): Boolean =
        value.none { it == '\r' || it == '\n' || it == '\u0000' }

    fun catalog(json: String): List<MediaItem> {
        val root = SafeHttp.json.parseToJsonElement(json).jsonObject
        val arr = root["metas"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonObject)?.toMediaItem() }
    }

    fun meta(json: String): MediaItem? {
        val root = SafeHttp.json.parseToJsonElement(json).jsonObject
        val metaObj = root["meta"] as? JsonObject ?: return null
        return metaObj.toMediaItem()
    }

    private fun JsonObject.toMediaItem(): MediaItem? {
        val title = str("name") ?: return null
        val idStr = str("id")
        val imdb = idStr?.takeIf { it.startsWith("tt") }
        val type = when (str("type")?.lowercase()) {
            "series", "show" -> MediaType.SHOW
            "episode" -> MediaType.EPISODE
            else -> MediaType.MOVIE
        }
        val year = int("year")
            ?: str("releaseInfo")?.take(4)?.toIntOrNull()
        return MediaItem(
            id = MediaId(imdb = imdb),
            type = type,
            title = title,
            year = year
        )
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull
}
