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

    /**
     * The one title to show for each of [imdbIds] in [lang] (ISO 639-1): Wikidata's label, never an alias. Ids without
     * one are left out; null when Wikidata couldn't be reached. Cinemeta names some foreign films by their original
     * title ("En nombre de otro"): [english] gets the English title of those, by [englishKey].
     */
    fun labels(imdbIds: List<String>, lang: String, english: MutableMap<String, String>? = null): Map<String, String>? {
        val ids = imdbIds.filter { IMDB.matches(it) }
        if (ids.isEmpty() || normalizeLang(lang) != lang) return emptyMap()
        val rows = query("SELECT ?i ?l ?o ?e WHERE { VALUES ?i { " + ids.joinToString(" ") { "\"$it\"" } + " } " +
            "?item wdt:P345 ?i . OPTIONAL { ?item rdfs:label ?l . FILTER(LANG(?l) = \"$lang\") } " +
            "OPTIONAL { ?item wdt:P1476 ?o ; rdfs:label ?e . FILTER(LANG(?e) = \"en\" && " +
            "LANG(?o) NOT IN (\"en\", \"mul\", \"zxx\") && LCASE(STR(?o)) != LCASE(STR(?e))) } }") ?: return null
        val out = HashMap<String, String>()
        for (r in rows) {
            val label = withoutNote(r["l"].orEmpty())
            val id = r["i"] ?: continue
            if (label.isNotEmpty()) out.putIfAbsent(id, label)
            val original = r["o"] ?: continue
            r["e"]?.let { english?.put(englishKey(id, original), withoutNote(it)) }
        }
        return out
    }

    fun englishKey(imdbId: String, originalTitle: String): String = imdbId + "|" + originalTitle.trim().lowercase(Locale.ROOT)

    /** "Attack on Titan (TV serisi)" -> "Attack on Titan": the note tells articles apart, it isn't in the title. */
    internal fun withoutNote(label: String): String =
        label.trim().let { l -> l.replace(Regex("""\s*\([^()]*\)$"""), "").ifEmpty { l } }

    private fun localized(imdbId: String, lang: String): List<String> {
        val key = "$imdbId|$lang"
        cache[key]?.let { return it }
        val list = query("SELECT DISTINCT ?l WHERE { ?item wdt:P345 \"" + imdbId + "\" . " +
            "{ ?item rdfs:label ?l . } UNION { ?item skos:altLabel ?l . } " +
            "FILTER(LANG(?l) = \"" + lang + "\") } LIMIT 6")
            ?.mapNotNull { it["l"] }?.distinct() ?: return emptyList() // not cached: tried again next time
        cache[key] = list
        return list
    }

    /** The result rows (variable -> value), or null when Wikidata couldn't be reached or refused. */
    internal fun query(sparql: String): List<Map<String, String>>? {
        val conn = runCatching {
            URL("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(sparql, "UTF-8"))
                .openConnection() as HttpURLConnection
        }.getOrNull() ?: return null
        return try {
            conn.connectTimeout = 6_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "CosmiStream/" + BuildConfig.VERSION_NAME + " (https://codefloe.com/BarisBayraktar/CosmiStream)")
            conn.setRequestProperty("Accept", "application/sparql-results+json")
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.use { input ->
                val buf = ByteArrayOutputStream()
                input.copyTo(buf)
                String(buf.toByteArray(), Charsets.UTF_8)
            }
            val bindings = JSONObject(body).optJSONObject("results")?.optJSONArray("bindings") ?: return emptyList()
            (0 until bindings.length()).mapNotNull { bindings.optJSONObject(it) }.map { row ->
                row.keys().asSequence().associateWith { row.optJSONObject(it)?.optString("value").orEmpty().trim() }
                    .filterValues { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun normalizeLang(lang: String?): String {
        if (lang.isNullOrBlank()) return ""
        val l = lang.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return if (Regex("[a-z]{2}").matches(l)) l else ""
    }
}
