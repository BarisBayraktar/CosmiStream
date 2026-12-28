package app.cosmistream.android

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * The opening of a title's or person's Wikipedia article in a language, found by IMDb id through Wikidata
 * (`wdt:P345` "tt…" / "nm…"): a plot or biography in the app language where Cinemeta / Trakt only have English
 * and TMDB has nothing in that language. Keyless; cached in memory; blocking, never on the main thread.
 */
internal object WikiSummaries {
    private val cache = ConcurrentHashMap<String, String>()
    private val IMDB = Regex("""(tt|nm)\d+""")
    private val UA = "CosmiStream/" + BuildConfig.VERSION_NAME + " (https://codefloe.com/BarisBayraktar/CosmiStream)"

    /** The article's summary in [lang] (ISO 639-1), or null (no article in that language, or offline). */
    fun summary(imdbId: String?, lang: String?): String? {
        val l = MultiLangTitles.normalizeLang(lang)
        if (imdbId == null || !IMDB.matches(imdbId) || l.isEmpty() || l == "en") return null
        return lookup("$imdbId|$l", l, "?item wdt:P345 \"$imdbId\" . ")
    }

    /** The summary of Wikidata item [qid]'s article in [lang] (English too), or null. */
    fun summaryOfItem(qid: String?, lang: String?): String? {
        if (qid == null || !Regex("""Q\d+""").matches(qid)) return null
        val l = MultiLangTitles.normalizeLang(lang).ifEmpty { "en" }
        return lookup("$qid|$l", l, "BIND(wd:$qid AS ?item) ")
    }

    private fun lookup(key: String, l: String, itemPattern: String): String? {
        cache[key]?.let { return it.ifEmpty { null } }
        val sparql = "SELECT ?article WHERE { " + itemPattern + "?article schema:about ?item ; " +
            "schema:isPartOf <https://" + l + ".wikipedia.org/> . } LIMIT 1"
        val sparqlBody = get("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(sparql, "UTF-8"),
            "application/sparql-results+json") ?: return null
        val article = runCatching {
            JSONObject(sparqlBody).optJSONObject("results")?.optJSONArray("bindings")?.optJSONObject(0)
                ?.optJSONObject("article")?.optString("value")
        }.getOrNull()
        val prefix = "https://$l.wikipedia.org/wiki/"
        if (article.isNullOrBlank() || !article.startsWith(prefix)) {
            cache[key] = ""
            return null
        }
        val title = article.removePrefix(prefix) // already percent-encoded
        val body = get("https://$l.wikipedia.org/api/rest_v1/page/summary/$title", "application/json") ?: return null
        // A disambiguation page isn't about the title; a short real article ("…, Amerikalı oyuncudur.") still is.
        val extract = runCatching {
            JSONObject(body).let { if (it.optString("type") == "disambiguation") "" else it.optString("extract").trim() }
        }.getOrDefault("")
        val text = if (extract.length >= 30) extract else ""
        cache[key] = text
        return text.ifEmpty { null }
    }

    private val ENGLISH_WORDS = setOf("the", "and", "of", "in", "is", "was", "his", "her", "he", "she", "for", "with",
        "as", "on", "by", "has", "an", "to", "who", "from", "at", "which")

    /**
     * True when [text] reads as English: TMDB's "translation" of a biography or plot in another language is often
     * the English text pasted in, which must not count as translated.
     */
    fun looksEnglish(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val words = text.lowercase(java.util.Locale.ROOT).split(Regex("""[^\p{L}']+""")).filter { it.isNotEmpty() }
        if (words.size < 12) return false
        return words.count { it in ENGLISH_WORDS } * 100 >= words.size * 12
    }

    private fun get(url: String, accept: String): String? {
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            conn.connectTimeout = 6_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", accept)
            if (conn.responseCode != 200) null else conn.inputStream.use { input ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    total += n
                    if (total > 1024 * 1024) return null
                    buf.write(chunk, 0, n)
                }
                String(buf.toByteArray(), Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
