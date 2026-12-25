package app.cosmistream.android

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Free, keyless localized titles from Wikidata (port of Desktop's MultiLangTitles.titlesFor): the IMDb id
 * (`wdt:P345`) -> labels and aliases in an ISO 639-1 language ("Küçük Ev" for Little House on the Prairie in
 * Turkish). Cached in memory per (id, language). Blocking; never on the main thread.
 */
internal object MultiLangTitles {
    private val cache = ConcurrentHashMap<String, List<String>>()
    private val IMDB = Regex("""tt\d+""")

    /** Localized titles of [imdbId] in [targetLang] first, then [fallbackTitle]. */
    fun titlesFor(imdbId: String?, fallbackTitle: String?, targetLang: String?): List<String> {
        val out = LinkedHashSet<String>()
        val lang = normalizeLang(targetLang)
        if (imdbId != null && IMDB.matches(imdbId) && lang.isNotEmpty() && lang != "en") {
            for (t in localized(imdbId, lang)) if (t.isNotBlank()) out += t.trim()
        }
        if (!fallbackTitle.isNullOrBlank()) out += fallbackTitle.trim()
        return out.toList()
    }

    private fun localized(imdbId: String, lang: String): List<String> {
        val key = "$imdbId|$lang"
        cache[key]?.let { return it }
        val found = LinkedHashSet<String>()
        try {
            val sparql = "SELECT DISTINCT ?l WHERE { ?item wdt:P345 \"" + imdbId + "\" . " +
                "{ ?item rdfs:label ?l . } UNION { ?item skos:altLabel ?l . } " +
                "FILTER(LANG(?l) = \"" + lang + "\") } LIMIT 6"
            val conn = (URL("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(sparql, "UTF-8"))
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "CosmiStream/" + BuildConfig.VERSION_NAME + " (https://codefloe.com/BarisBayraktar/CosmiStream)")
                setRequestProperty("Accept", "application/sparql-results+json")
            }
            try {
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.use { input ->
                        val buf = ByteArrayOutputStream()
                        input.copyTo(buf)
                        String(buf.toByteArray(), Charsets.UTF_8)
                    }
                    val bindings = JSONObject(body).optJSONObject("results")?.optJSONArray("bindings")
                    if (bindings != null) for (i in 0 until bindings.length()) {
                        val v = bindings.optJSONObject(i)?.optJSONObject("l")?.optString("value").orEmpty().trim()
                        if (v.isNotEmpty()) found += v
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            return emptyList() // not cached: tried again next time
        }
        val list = found.toList()
        cache[key] = list
        return list
    }

    fun normalizeLang(lang: String?): String {
        if (lang.isNullOrBlank()) return ""
        val l = lang.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return if (Regex("[a-z]{2}").matches(l)) l else ""
    }
}
