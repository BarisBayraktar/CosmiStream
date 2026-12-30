package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * What a Stremio stream object says about how to play it, besides its address: `behaviorHints` (proxy headers, binge
 * group, file name / size / hash), `ytId`, `externalUrl` and the subtitles that come with the stream.
 */
internal data class StreamHints(
    /** `behaviorHints.proxyHeaders.request`, as "Name: value" lines. */
    val requestHeaders: List<String> = emptyList(),
    /** `behaviorHints.proxyHeaders.response` Content-Type: what the file really is when the server says otherwise. */
    val contentType: String? = null,
    val ytId: String? = null,
    val externalUrl: String? = null,
    val bingeGroup: String? = null,
    val filename: String? = null,
    val videoSize: Long? = null,
    val videoHash: String? = null,
    val subtitles: List<Sub> = emptyList()
) {
    data class Sub(val url: String, val lang: String?)

    /** Plays without a stream URL of its own. */
    val playableElsewhere: Boolean get() = ytId != null || externalUrl != null

    fun header(name: String): String? = requestHeaders.firstOrNull { it.substringBefore(':').trim().equals(name, ignoreCase = true) }
        ?.substringAfter(':')?.trim()

    /** The request headers other than User-Agent and Referer (those two have options of their own in every engine). */
    fun otherHeaders(): List<String> = requestHeaders.filterNot {
        val n = it.substringBefore(':').trim().lowercase(Locale.ROOT)
        n == "user-agent" || n == "referer"
    }

    /** What subtitle add-ons are told about the file, so they can match this very release. */
    fun subtitleQuery(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        videoHash?.let { out["videoHash"] = it }
        videoSize?.let { out["videoSize"] = it.toString() }
        filename?.let { out["filename"] = it }
        return out
    }

    fun toJson(): JSONObject = JSONObject().apply {
        if (requestHeaders.isNotEmpty()) put("h", JSONArray(requestHeaders))
        contentType?.let { put("ct", it) }
        ytId?.let { put("yt", it) }
        externalUrl?.let { put("x", it) }
        bingeGroup?.let { put("bg", it) }
        filename?.let { put("fn", it) }
        videoSize?.let { put("vs", it) }
        videoHash?.let { put("vh", it) }
        if (subtitles.isNotEmpty()) put("s", JSONArray(subtitles.map { JSONObject().put("u", it.url).put("l", it.lang.orEmpty()) }))
    }

    companion object {
        val NONE = StreamHints()

        private const val MAX_HEADERS = 20
        private const val MAX_VALUE = 4096
        private val TOKEN = Regex("""[A-Za-z0-9!#$%&'*+.^_`|~-]{1,80}""")
        private val YT_ID = Regex("""[A-Za-z0-9_-]{6,20}""")
        /** The player sets these itself; an add-on's value would break requests. */
        private val OWN = setOf("host", "range", "connection", "content-length", "transfer-encoding", "accept-encoding")

        private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).trim().takeIf { it.isNotEmpty() }
        private fun isWeb(url: String) = url.startsWith("http://", true) || url.startsWith("https://", true)
        private fun clean(value: String) = value.length <= MAX_VALUE && value.none { it == '\r' || it == '\n' || it == '\u0000' }

        /** [stream] is one element of an add-on's `streams` array. */
        fun parse(stream: JSONObject): StreamHints {
            val hints = stream.optJSONObject("behaviorHints")
            val proxy = hints?.optJSONObject("proxyHeaders")
            val headers = ArrayList<String>()
            proxy?.optJSONObject("request")?.let { req ->
                for (name in req.keys()) {
                    val value = req.text(name) ?: continue
                    if (headers.size >= MAX_HEADERS || !TOKEN.matches(name) || !clean(value)) continue
                    if (name.lowercase(Locale.ROOT) !in OWN) headers += "$name: $value"
                }
            }
            var type: String? = null
            proxy?.optJSONObject("response")?.let { res ->
                for (name in res.keys()) if (name.equals("content-type", ignoreCase = true)) type = res.text(name)?.takeIf(::clean)
            }
            val subs = ArrayList<Sub>()
            stream.optJSONArray("subtitles")?.let { a ->
                for (i in 0 until minOf(a.length(), 40)) {
                    val o = a.optJSONObject(i) ?: continue
                    val url = o.text("url")?.takeIf(::isWeb) ?: continue
                    subs += Sub(url, o.text("lang"))
                }
            }
            val result = StreamHints(
                requestHeaders = headers,
                contentType = type,
                ytId = stream.text("ytId")?.takeIf { YT_ID.matches(it) },
                externalUrl = stream.text("externalUrl")?.takeIf { isWeb(it) && clean(it) },
                bingeGroup = hints?.text("bingeGroup"),
                filename = hints?.text("filename"),
                videoSize = hints?.optLong("videoSize")?.takeIf { it > 0L },
                videoHash = hints?.text("videoHash"),
                subtitles = subs
            )
            return if (result == NONE) NONE else result
        }

        fun fromJson(o: JSONObject?): StreamHints {
            if (o == null || o.length() == 0) return NONE
            val h = o.optJSONArray("h")
            val s = o.optJSONArray("s")
            return StreamHints(
                requestHeaders = (0 until (h?.length() ?: 0)).map { h!!.getString(it) },
                contentType = o.text("ct"),
                ytId = o.text("yt"),
                externalUrl = o.text("x"),
                bingeGroup = o.text("bg"),
                filename = o.text("fn"),
                videoSize = o.optLong("vs").takeIf { it > 0L },
                videoHash = o.text("vh"),
                subtitles = (0 until (s?.length() ?: 0)).map { i ->
                    val x = s!!.getJSONObject(i)
                    Sub(x.getString("u"), x.text("l"))
                }
            )
        }
    }
}

/** "Auto-play next episode": which of the next episode's streams continues the one that was playing. */
internal object NextStreamPicker {
    /**
     * The same binge group (same add-on first), else the same add-on with the same label (its quality), else null:
     * the viewer picks from the list.
     */
    fun <T> pick(
        candidates: List<T>, addon: String, bingeGroup: String?, label: String,
        addonOf: (T) -> String, groupOf: (T) -> String?, labelOf: (T) -> String
    ): T? {
        if (bingeGroup != null) {
            val group = candidates.filter { groupOf(it) == bingeGroup }
            (group.firstOrNull { addonOf(it) == addon } ?: group.firstOrNull())?.let { return it }
        }
        return candidates.firstOrNull { addonOf(it) == addon && label.isNotBlank() && labelOf(it) == label }
    }
}
