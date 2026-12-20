package app.cosmistream.addon

import app.cosmistream.model.MediaId
import app.cosmistream.model.MediaItem
import app.cosmistream.model.MediaType
import app.cosmistream.net.SafeHttp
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

/** Data-only Stremio protocol client. It never executes add-on code locally. */
class StremioHttpAddon(
    baseUrl: String,
    override val manifest: AddonManifest,
    private val http: HttpClient = SafeHttp.newClient()
) : AddonClient {

    private val normalizedBaseUrl: String =
        SafeHttp.validateHttpUrl(baseUrl).toString().trimEnd('/')

    private suspend fun get(path: String): String {
        val uri = URI.create(normalizedBaseUrl + path)
        val req = HttpRequest.newBuilder(uri)
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .GET()
            .build()
        return SafeHttp.sendString(http, req).body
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
            val hints = hintsObj?.entries?.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
            }?.toMap() ?: emptyMap()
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
            val url = obj.str("url") ?: return@mapNotNull null
            SubtitleCandidate(
                id = obj.str("id") ?: url,
                url = url,
                lang = obj.str("lang")
            )
        }
    }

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
