package app.cosmistream.android

import org.json.JSONArray

/**
 * iptv-org (https://github.com/iptv-org/iptv, public-domain index of publicly available channels): country and
 * category lists plus a full M3U parser (logos, groups, per-channel User-Agent / Referer, status labels).
 * Pure functions; fetching happens in the caller (background thread).
 */
internal data class IptvCountry(val code: String, val name: String, val flag: String)

internal data class IptvCategory(val id: String, val name: String)

internal data class IptvChannel(
    val name: String,
    /** First group-title entry ("News"); "" when none. */
    val group: String,
    val url: String,
    val logo: String? = null,
    val tvgId: String? = null,
    /** From #EXTVLCOPT:http-user-agent / #EXTINF user-agent="…". */
    val userAgent: String? = null,
    /** From #EXTVLCOPT:http-referrer / #EXTINF http-referrer="…". */
    val referrer: String? = null,
    /** "[Geo-blocked]" in the name: only plays inside its country. */
    val geoBlocked: Boolean = false,
    /** "[Not 24/7]": not always on air. */
    val notAlwaysOn: Boolean = false,
    /** Extra filter tags (Famelack: "TV" / "Radio" / "Webcams" and language names). */
    val tags: List<String> = emptyList()
) {
    /** Name without the "(1080p)" / "[Geo-blocked]" decorations. */
    val cleanName: String
        get() = cleanCache ?: name.replace(BRACKETS, "").replace(RESOLUTION_TAG, "").trim().ifEmpty { name }.also { cleanCache = it }
    /** "1080p", when the name says. */
    val resolution: String?
        get() = (resolutionCache ?: RESOLUTION.find(name)?.groupValues?.get(1).orEmpty().also { resolutionCache = it }).ifEmpty { null }
    /** Stable key for favourites. */
    val key: String get() = tvgId?.takeIf { it.isNotBlank() } ?: url

    // Lists redraw on every keystroke. Not lazy {}: that is two more objects for each of thousands of channels.
    private var cleanCache: String? = null
    private var resolutionCache: String? = null

    private companion object {
        val BRACKETS = Regex("\\s*\\[[^]]*]")
        val RESOLUTION_TAG = Regex("\\s*\\(\\d{3,4}[pi]\\)")
        val RESOLUTION = Regex("\\((\\d{3,4}[pi])\\)")
    }
}

internal object IptvOrg {
    const val COUNTRIES_URL = "https://iptv-org.github.io/api/countries.json"
    const val CATEGORIES_URL = "https://iptv-org.github.io/api/categories.json"

    fun countryPlaylist(code: String) = "https://iptv-org.github.io/iptv/countries/${code.lowercase()}.m3u"
    fun categoryPlaylist(id: String) = "https://iptv-org.github.io/iptv/categories/${id.lowercase()}.m3u"

    fun parseCountries(json: String): List<IptvCountry> {
        val arr = JSONArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val code = o.optString("code").takeIf { it.length == 2 } ?: return@mapNotNull null
            IptvCountry(code.uppercase(), o.optString("name").ifEmpty { code }, o.optString("flag"))
        }.sortedBy { it.name.lowercase() }
    }

    fun parseCategories(json: String): List<IptvCategory> {
        val arr = JSONArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            IptvCategory(id, o.optString("name").ifEmpty { id })
        }.sortedBy { it.name.lowercase() }
    }

    private val ATTR = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")

    /** Parses an extended M3U playlist (up to [limit] channels). */
    fun parseM3u(text: String, limit: Int = 5000): List<IptvChannel> = parseM3u(text.lineSequence(), limit)

    /** [lines] can come straight from a stream (`reader.useLines`), without the whole playlist as one String. */
    fun parseM3u(lines: Sequence<String>, limit: Int = 5000): List<IptvChannel> {
        val out = ArrayList<IptvChannel>()
        var name: String? = null
        var attrs: Map<String, String> = emptyMap()
        var ua: String? = null
        var ref: String? = null
        fun reset() { name = null; attrs = emptyMap(); ua = null; ref = null }
        // One matcher, reset per line, and one buffer for the line without its attributes.
        val matcher = ATTR.toPattern().matcher("")
        val rest = StringBuffer()
        for (raw in lines) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    // The display name follows the last comma that isn't inside a quoted attribute.
                    val found = LinkedHashMap<String, String>()
                    rest.setLength(0)
                    matcher.reset(line)
                    while (matcher.find()) {
                        found[matcher.group(1).orEmpty().lowercase()] = matcher.group(2).orEmpty()
                        matcher.appendReplacement(rest, "")
                    }
                    matcher.appendTail(rest)
                    name = rest.toString().substringAfter(',', "").trim().ifEmpty { null }
                    attrs = found
                    attrs["user-agent"]?.takeIf { it.isNotBlank() }?.let { ua = it }
                    attrs["http-referrer"]?.takeIf { it.isNotBlank() }?.let { ref = it }
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':')
                    val key = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim()
                    when (key) {
                        "http-user-agent" -> ua = value.ifEmpty { null }
                        "http-referrer", "http-referer" -> ref = value.ifEmpty { null }
                    }
                }
                line.isEmpty() || line.startsWith("#") -> Unit
                line.startsWith("http://") || line.startsWith("https://") -> {
                    val n = name ?: line.substringAfterLast('/')
                    out += IptvChannel(
                        name = n,
                        group = attrs["group-title"].orEmpty().split(';').first().trim(),
                        url = line,
                        logo = attrs["tvg-logo"]?.takeIf { it.startsWith("http") },
                        tvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                        userAgent = ua,
                        referrer = ref,
                        geoBlocked = n.contains("[Geo-blocked]", ignoreCase = true),
                        notAlwaysOn = n.contains("[Not 24/7]", ignoreCase = true)
                    )
                    reset()
                    if (out.size >= limit) return out
                }
                else -> reset()
            }
        }
        return out
    }
}
