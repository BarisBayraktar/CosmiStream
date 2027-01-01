package app.cosmistream.android

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * A series' own title and plot in the language it was made in, for those Wikidata and TMDB don't help with ("Çırak" for
 * Cinemeta's "Çirak"). TVmaze, asked by IMDb id, knows the title and the official page; where that is tabii's, the
 * page has the plot. Keyless; cached in memory; blocking, never on the main thread.
 */
internal object HomeTitles {
    class Show(val title: String, val language: String, val officialSite: String, val webChannel: String = "", val id: Long = 0)

    private val NONE = Show("", "", "")
    private val shows = ConcurrentHashMap<String, Show>()
    private val plots = ConcurrentHashMap<String, String>()
    private val IMDB = Regex("""tt\d+""")
    private val TABII_ID = Regex("""^https?://(?:www\.)?tabii\.com/(?:.*[?&]dt=|(?:[a-z]{2}/)?(?:detail|watch)/)(\d+)""")
    private val NEXT_DATA = Regex("""<script id="__NEXT_DATA__"[^>]*>""")
    private val TABII_LANGUAGES = setOf("tr", "es", "ar", "ur")
    private const val MAX_BYTES = 2 * 1024 * 1024

    /** The title when the series was made in [lang] (ISO 639-1), or null. */
    fun title(imdbId: String, lang: String): String? = show(imdbId)
        ?.takeIf { it.language.equals(Locale.forLanguageTag(lang).getDisplayLanguage(Locale.ENGLISH), true) }
        ?.title?.ifBlank { null }

    /** The plot in [lang] from the official page, or null. */
    fun plot(imdbId: String, lang: String): String? {
        val l = MultiLangTitles.normalizeLang(lang)
        if (l !in TABII_LANGUAGES) return null
        val id = tabiiId(show(imdbId)?.officialSite.orEmpty()) ?: return null
        val key = "$id|$l"
        plots[key]?.let { return it.ifEmpty { null } }
        val page = tabiiPage(id, l) ?: return null // not cached: tried again next time
        val text = parsePlot(page).orEmpty().takeUnless { WikiSummaries.looksEnglish(it) }.orEmpty()
        plots[key] = text
        return text.ifEmpty { null }
    }

    /** Episode number -> plot in [l] from the series' tabii page; empty when it has none. */
    fun episodePlots(imdbId: String, season: Int, l: String): Map<Int, String> {
        if (l !in TABII_LANGUAGES) return emptyMap()
        val id = tabiiId(show(imdbId)?.officialSite.orEmpty()) ?: return emptyMap()
        return parseEpisodePlots(tabiiPage(id, l) ?: return emptyMap(), season).filterValues { !WikiSummaries.looksEnglish(it) }
    }

    /** TVmaze's, in English. */
    fun englishEpisodePlots(imdbId: String, season: Int): Map<Int, String> {
        val id = show(imdbId)?.id?.takeIf { it > 0 } ?: return emptyMap()
        val body = get("https://api.tvmaze.com/shows/$id/episodes") ?: return emptyMap()
        return runCatching {
            val all = org.json.JSONArray(body)
            (0 until all.length()).map { all.getJSONObject(it) }.filter { it.optInt("season") == season && !it.isNull("number") && !it.isNull("summary") }
                .associate { it.optInt("number") to it.optString("summary").replace(Regex("<[^>]*>"), "").replace("&amp;", "&").trim() }
                .filterValues { it.isNotEmpty() }
        }.getOrDefault(emptyMap())
    }

    /** The last tabii page read: the plot and the episodes' come from the same one. */
    @Volatile private var lastPage: Pair<String, String>? = null

    private fun tabiiPage(id: String, l: String): String? {
        val url = "https://www.tabii.com/$l/detail/$id"
        lastPage?.let { if (it.first == url) return it.second }
        return get(url)?.also { lastPage = url to it }
    }

    /** tabii numbers episodes through all seasons (season 2 starts with 11): here by their place in the season. */
    internal fun parseEpisodePlots(html: String, season: Int): Map<Int, String> = runCatching {
        val all = tabiiData(html).getJSONArray("seasons")
        val episodes = (0 until all.length()).map { all.getJSONObject(it) }.first { it.optInt("seasonNumber") == season }.getJSONArray("episodes")
        (0 until episodes.length()).associate { it + 1 to episodes.getJSONObject(it).optString("description").trim() }.filterValues { it.isNotEmpty() }
    }.getOrDefault(emptyMap())

    private fun tabiiData(html: String): JSONObject {
        val start = NEXT_DATA.find(html)!!.range.last + 1
        return JSONObject(html.substring(start, html.indexOf("</script>", start)))
            .getJSONObject("props").getJSONObject("pageProps").getJSONObject("data")
    }

    /** The streaming service the series is made for, with its page; null for one made for television. */
    fun platform(imdbId: String, lang: String): WatchPlatforms.Platform? {
        val s = show(imdbId) ?: return null
        if (s.webChannel.isBlank()) return null
        val l = MultiLangTitles.normalizeLang(lang).takeIf { it in TABII_LANGUAGES } ?: "en"
        return WatchPlatforms.Platform(s.webChannel, tabiiId(s.officialSite)?.let { "https://www.tabii.com/$l/detail/$it" }
            ?: s.officialSite.takeIf { it.startsWith("https://") }.orEmpty())
    }

    private fun show(imdbId: String): Show? {
        if (!IMDB.matches(imdbId)) return null
        shows[imdbId]?.let { return it.takeIf { s -> s !== NONE } }
        val body = get("https://api.tvmaze.com/lookup/shows?imdb=$imdbId") { shows[imdbId] = NONE } ?: return null
        return parseShow(body)?.also { shows[imdbId] = it }
    }

    internal fun parseShow(json: String): Show? = runCatching {
        val o = JSONObject(json)
        fun str(k: String) = if (o.isNull(k)) "" else o.optString(k).trim()
        Show(str("name"), str("language"), str("officialSite"), o.optJSONObject("webChannel")?.optString("name").orEmpty().trim(), o.optLong("id"))
    }.getOrNull()

    internal fun tabiiId(site: String): String? = TABII_ID.find(site)?.groupValues?.get(1)

    /** The description in the data tabii's page is built from. */
    internal fun parsePlot(html: String): String? = runCatching {
        tabiiData(html).optString("description").trim().ifEmpty { null }
    }.getOrNull()

    /** [onMissing] runs when the server answers that there is no such thing. */
    internal fun get(url: String, onMissing: () -> Unit = {}): String? {
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            conn.connectTimeout = 6_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "CosmiStream/" + BuildConfig.VERSION_NAME + " (https://codefloe.com/BarisBayraktar/CosmiStream)")
            when (conn.responseCode) {
                200 -> conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_BYTES) return null
                        out.write(buf, 0, n)
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                }
                404 -> { onMissing(); null }
                else -> null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
