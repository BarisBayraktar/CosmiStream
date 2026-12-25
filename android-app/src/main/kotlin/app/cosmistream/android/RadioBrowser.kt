package app.cosmistream.android

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Radio stations from the community Radio Browser API (keyless; port of Desktop's RadioUi station sources), plus
 * the per-profile favourites / recent lists. Network calls block: never on the main thread.
 */
internal object RadioBrowser {
    /** One station. [id] is the Radio Browser uuid, or "famelack:…" for Famelack radio. */
    data class Station(
        val id: String?,
        val name: String,
        val url: String,
        val logo: String?,
        val tags: String?,
        val country: String?,
        val codec: String?,
        val bitrate: Int
    ) {
        /** "pop, rock · 128 kbps". */
        val subtitle: String get() = listOfNotNull(
            tags?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(3)?.joinToString(", ")?.ifBlank { null },
            if (bitrate > 0) "$bitrate kbps" else codec?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
    }

    private val UA = "CosmiStream/" + BuildConfig.VERSION_NAME + " (radio)"
    private val HOSTS = listOf("https://de1.api.radio-browser.info", "https://fi1.api.radio-browser.info")

    /** Genre chips: label -> Radio Browser tag. */
    val GENRES = listOf(
        "Pop" to "pop", "Rock" to "rock", "News" to "news", "Talk" to "talk", "Jazz" to "jazz", "Classical" to "classical",
        "Dance" to "dance", "Hits" to "hits", "80s" to "80s", "90s" to "90s", "Chillout" to "chillout", "Lounge" to "lounge",
        "Metal" to "metal", "Hip hop" to "hip hop", "Electronic" to "electronic", "Folk" to "folk", "Oldies" to "oldies",
        "Sports" to "sports", "Kids" to "kids", "Religious" to "religious"
    )

    private fun api(path: String): String {
        var last: IOException? = null
        for (host in HOSTS) {
            try {
                val conn = (URL(host + path).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", UA)
                }
                try {
                    val code = conn.responseCode
                    if (code == 200) return conn.inputStream.use { readAll(it) }
                    last = IOException("Radio Browser answered HTTP $code")
                } finally {
                    conn.disconnect()
                }
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("Radio Browser is unreachable")
    }

    private fun readAll(input: java.io.InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > 16 * 1024 * 1024) break
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun str(o: JSONObject, k: String): String? = if (o.has(k) && !o.isNull(k)) o.optString(k).takeIf { it.isNotBlank() } else null

    fun parseStations(json: String): List<Station> {
        val arr = JSONArray(json)
        val out = ArrayList<Station>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val url = str(m, "url_resolved") ?: str(m, "url") ?: continue
            val name = str(m, "name")?.trim() ?: continue
            if (!(url.startsWith("http://") || url.startsWith("https://"))) continue
            if (!seen.add(name.lowercase(Locale.ROOT) + "|" + url)) continue
            val logo = str(m, "favicon")?.takeIf { it.startsWith("https://") }
            out += Station(str(m, "stationuuid"), name, url, logo, str(m, "tags"), str(m, "countrycode"), str(m, "codec"), m.optInt("bitrate", 0))
        }
        return out
    }

    private const val LIST_QUERY = "&order=clickcount&reverse=true&limit=120&hidebroken=true"

    fun top(countryCode: String): List<Station> = parseStations(api("/json/stations/search?countrycode=" + enc(countryCode) + LIST_QUERY))

    fun byTag(tag: String): List<Station> = parseStations(api("/json/stations/search?tag=" + enc(tag) + "&tagExact=true" + LIST_QUERY))

    fun search(q: String): List<Station> = parseStations(api("/json/stations/search?name=" + enc(q) + LIST_QUERY))

    /** Countries with at least 5 stations, most stations first: (iso, name, count). */
    fun countries(): List<Triple<String, String, Int>> {
        val arr = JSONArray(api("/json/countries?order=stationcount&reverse=true&hidebroken=true"))
        val out = ArrayList<Triple<String, String, Int>>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val iso = str(m, "iso_3166_1") ?: continue
            val name = str(m, "name") ?: continue
            val n = m.optInt("stationcount", 0)
            if (iso.length == 2 && n >= 5) out += Triple(iso, name, n)
        }
        return out
    }

    private val UUID = Regex("[0-9a-f-]{36}")
    private val clickPool = Executors.newSingleThreadExecutor { r -> Thread(r, "radio-click").apply { isDaemon = true } }

    /** Radio Browser counts plays to rank stations (its documented courtesy call). */
    fun countClick(s: Station) {
        val id = s.id ?: return
        if (!UUID.matches(id)) return
        runCatching { clickPool.execute { runCatching { api("/json/url/$id") } } }
    }

    // ---- per-profile favourites / recent ----

    /** Profile data base key (see ProfileData.BASE_KEYS). */
    const val BASE_KEY = "radio_lists"
    private const val MAX_RECENT = 40

    fun load(prefs: SharedPreferences, key: String, list: String): List<Station> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray(list) ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val s = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = str(s, "url") ?: return@mapNotNull null
                val name = str(s, "name") ?: return@mapNotNull null
                Station(str(s, "id"), name, url, str(s, "logo"), str(s, "tags"), str(s, "country"), str(s, "codec"), s.optInt("bitrate", 0))
            }
        }.getOrDefault(emptyList())
    }

    private fun save(prefs: SharedPreferences, key: String, favs: List<Station>, recent: List<Station>) {
        fun arr(l: List<Station>) = JSONArray().apply {
            for (s in l) put(JSONObject().put("id", s.id ?: "").put("name", s.name).put("url", s.url).put("logo", s.logo ?: "")
                .put("tags", s.tags ?: "").put("country", s.country ?: "").put("codec", s.codec ?: "").put("bitrate", s.bitrate))
        }
        prefs.edit().putString(key, JSONObject().put("favourites", arr(favs)).put("recent", arr(recent)).toString()).apply()
    }

    private fun same(a: Station, b: Station) = a.url == b.url || (a.id != null && a.id == b.id)

    fun isFavourite(prefs: SharedPreferences, key: String, s: Station): Boolean = load(prefs, key, "favourites").any { same(it, s) }

    /** Adds / removes [s]; returns true when it is a favourite now. */
    fun toggleFavourite(prefs: SharedPreferences, key: String, s: Station): Boolean {
        val favs = load(prefs, key, "favourites").toMutableList()
        val was = favs.any { same(it, s) }
        if (was) favs.removeAll { same(it, s) } else favs += s
        save(prefs, key, favs, load(prefs, key, "recent"))
        return !was
    }

    fun recordRecent(prefs: SharedPreferences, key: String, s: Station) {
        val recent = load(prefs, key, "recent").filterNot { same(it, s) }.toMutableList()
        recent.add(0, s)
        save(prefs, key, load(prefs, key, "favourites"), recent.take(MAX_RECENT))
    }
}
