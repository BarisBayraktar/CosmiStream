package app.cosmistream.android

import org.json.JSONArray
import java.util.Locale

/**
 * Famelack (famelack.com): free live TV, radio and webcams by country, from its keyless JSON
 * (`data.famelack.com/<kind>/countries/<cc>.json`). Port of Desktop's LiveTv Famelack source. Parsing is pure.
 */
internal object Famelack {
    const val DATA = "https://data.famelack.com/"
    val KINDS = listOf("tv", "radio", "webcams")

    fun url(kind: String, countryCode: String): String = DATA + kind + "/countries/" + countryCode.lowercase(Locale.ROOT) + ".json"

    fun kindLabel(kind: String): String = when (kind) {
        "radio" -> "Radio"
        "webcams" -> "Webcams"
        else -> "TV"
    }

    private val BRACKETED = Regex("""\s*[(\[][^)\]]*[)\]]""")
    private val EMBED = Regex("""/embed/([A-Za-z0-9_-]{11})""")
    private val YT_WATCH = Regex("""^https://www\.youtube\.com/watch\?v=[A-Za-z0-9_-]{11}$""")

    /** True for a channel that plays a YouTube live video (YouTubeActivity) instead of a direct stream. */
    fun isYouTube(url: String): Boolean = YT_WATCH.matches(url)

    /**
     * `[{nanoid, name, sources: {streams: [...], youtube: [embed urls]}, languages: ["tur"], isGeoBlocked}]`: the
     * first https stream, else the first http one, else the first YouTube embed as a watch URL; channels without
     * any are skipped. Sorted by name; the favourites key is "famelack:<nanoid>".
     */
    fun parse(json: String, kind: String): List<IptvChannel> {
        val arr = JSONArray(json)
        val group = kindLabel(kind)
        val out = ArrayList<IptvChannel>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            if (name.isEmpty()) continue
            var url: String? = null
            val src = o.optJSONObject("sources")
            if (src != null) {
                val streams = src.optJSONArray("streams")
                if (streams != null) {
                    val list = (0 until streams.length()).mapNotNull { streams.opt(it) as? String }
                    url = list.firstOrNull { it.startsWith("https://") } ?: list.firstOrNull { it.startsWith("http://") }
                }
                if (url == null) {
                    val yt = src.optJSONArray("youtube")
                    if (yt != null) {
                        for (j in 0 until yt.length()) {
                            val id = EMBED.find(yt.optString(j))?.groupValues?.get(1) ?: continue
                            url = "https://www.youtube.com/watch?v=$id"
                            break
                        }
                    }
                }
            }
            val u = url ?: continue
            val tags = ArrayList<String>()
            tags += group
            val langs = o.optJSONArray("languages")
            if (langs != null) for (j in 0 until langs.length()) {
                val l = langs.optString(j)
                if (l.length == 3) tags += languageName(l)
            }
            val id = o.optString("nanoid").ifBlank { u }
            out += IptvChannel(name = name, group = group, url = u, tvgId = "famelack:$id",
                geoBlocked = o.optBoolean("isGeoBlocked", false), tags = tags.distinct())
        }
        return out.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    /** "24 TV (1080p) [Geo-blocked]" / "24 TV" -> "24tv", to match channels across lists. */
    fun nameKey(name: String): String =
        name.replace(BRACKETED, "").lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /**
     * Famelack has no logos: borrow them from iptv-org's playlist of the same country, matching channels by name
     * (about 70 % of a country's channels). Channels without a match keep no logo.
     */
    fun withLogos(channels: List<IptvChannel>, iptvOrg: List<IptvChannel>): List<IptvChannel> {
        val logos = HashMap<String, String>()
        for (c in iptvOrg) {
            val logo = c.logo ?: continue
            logos.putIfAbsent(nameKey(c.name), logo)
        }
        if (logos.isEmpty()) return channels
        return channels.map { c -> if (c.logo != null) c else logos[nameKey(c.name)]?.let { c.copy(logo = it) } ?: c }
    }

    private val languageNames = HashMap<String, String>()

    /** ISO 639-2 "tur" -> "Turkish". */
    fun languageName(iso3: String): String = synchronized(languageNames) {
        languageNames.getOrPut(iso3.lowercase(Locale.ROOT)) {
            Locale.getAvailableLocales().firstOrNull { l ->
                runCatching { l.isO3Language.equals(iso3, ignoreCase = true) }.getOrDefault(false)
            }?.getDisplayLanguage(Locale.ENGLISH)?.takeIf { it.isNotBlank() } ?: iso3
        }
    }
}
