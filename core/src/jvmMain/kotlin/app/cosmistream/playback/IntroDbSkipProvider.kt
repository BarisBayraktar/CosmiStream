package app.cosmistream.playback

import app.cosmistream.net.SafeHttp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import kotlin.math.roundToLong

/**
 * IntroDB-compatible segment provider for Nuvio-style Skip Intro / Recap / Credits.
 * Supports both keyed-object (`{"intro":{"start_sec":...}}`) and array (`{"segments":[...]}`) responses.
 */
class IntroDbSkipProvider(
    baseUrl: String = "https://api.introdb.app",
    private val http: HttpClient = SafeHttp.newClient()
) : SkipSegmentProvider {

    override val id: String = "introdb"
    private val normalizedBaseUrl: String =
        SafeHttp.validateHttpUrl(baseUrl).toString().trimEnd('/')

    override suspend fun segments(imdbId: String, season: Int, episode: Int): List<SkipSegment> {
        require(IMDB_REGEX.matches(imdbId.trim())) { "Invalid IMDb ID: $imdbId" }
        require(season >= 0 && episode >= 1) { "Invalid season/episode: S${season}E${episode}" }

        val encodedImdb = SafeHttp.encodePathSegment(imdbId.trim())
        val uri = URI.create("$normalizedBaseUrl/segments?imdb_id=$encodedImdb&season=$season&episode=$episode")
        val req = HttpRequest.newBuilder(uri)
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .GET()
            .build()
        val res = SafeHttp.sendString(http, req, requireSuccess = false)
        if (res.statusCode == 404) return emptyList()
        require(res.statusCode in 200..299) { "IntroDB HTTP ${res.statusCode}" }
        return parseSegments(res.body)
    }

    internal companion object {
        private val IMDB_REGEX = Regex("""^tt\d{5,12}$""")

        fun parseSegments(json: String): List<SkipSegment> {
            val root = SafeHttp.json.parseToJsonElement(json).jsonObject
            val out = mutableListOf<SkipSegment>()

            // Format 1: { "segments": [ { "type": "intro", "start_ms": ..., "end_ms": ... } ] }
            val arr = root["segments"] as? JsonArray
            if (arr != null) {
                for (elem in arr) {
                    val obj = elem as? JsonObject ?: continue
                    val type = parseType((obj["type"] as? JsonPrimitive)?.contentOrNull) ?: continue
                    parseSegmentBounds(obj)?.let { (startMs, endMs) ->
                        out += SkipSegment(type, startMs, endMs, "introdb")
                    }
                }
            }

            // Format 2: { "intro": { "start_sec": 12.5, "end_sec": 95.0 }, "recap": ..., "outro": ... }
            val keyedTypes = listOf(
                "recap" to SkipSegmentType.RECAP,
                "intro" to SkipSegmentType.INTRO,
                "outro" to SkipSegmentType.CREDITS,
                "credits" to SkipSegmentType.CREDITS,
                "preview" to SkipSegmentType.PREVIEW
            )
            for ((key, type) in keyedTypes) {
                val obj = root[key] as? JsonObject ?: continue
                parseSegmentBounds(obj)?.let { (startMs, endMs) ->
                    if (out.none { it.type == type && it.startMs == startMs && it.endMs == endMs }) {
                        out += SkipSegment(type, startMs, endMs, "introdb")
                    }
                }
            }

            // Format 3: flat IntroDB response { "start_sec": 10.0, "end_sec": 85.0 }
            if (out.isEmpty()) {
                parseSegmentBounds(root)?.let { (startMs, endMs) ->
                    out += SkipSegment(SkipSegmentType.INTRO, startMs, endMs, "introdb")
                }
            }

            return out.sortedBy { it.startMs }
        }

        private fun parseType(raw: String?): SkipSegmentType? = when (raw?.trim()?.lowercase()) {
            "intro", "opening", "op" -> SkipSegmentType.INTRO
            "recap" -> SkipSegmentType.RECAP
            "outro", "credits", "ending", "ed" -> SkipSegmentType.CREDITS
            "preview", "teaser" -> SkipSegmentType.PREVIEW
            else -> null
        }

        private fun parseSegmentBounds(obj: JsonObject): Pair<Long, Long>? {
            val startMs = num(obj, "start_ms")?.roundToLong()
                ?: num(obj, "startMs")?.roundToLong()
                ?: num(obj, "start_sec")?.times(1000.0)?.roundToLong()
                ?: num(obj, "start")?.times(1000.0)?.roundToLong()
                ?: return null
            val endMs = num(obj, "end_ms")?.roundToLong()
                ?: num(obj, "endMs")?.roundToLong()
                ?: num(obj, "end_sec")?.times(1000.0)?.roundToLong()
                ?: num(obj, "end")?.times(1000.0)?.roundToLong()
                ?: return null
            if (startMs < 0L || endMs <= startMs) return null
            return startMs to endMs
        }

        private fun num(obj: JsonObject, key: String): Double? =
            (obj[key] as? JsonPrimitive)?.doubleOrNull
    }
}
