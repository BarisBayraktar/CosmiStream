package app.cosmistream.android

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Original title / language / country of a title from Wikidata (public, CC0), looked up by IMDb id. Cinemeta only
 * has the English name ("Establishment: Osman"), but official channels upload under the original one
 * ("Kuruluş Osman"). Blocking network IO: call off the main thread.
 */
internal data class OriginalTitle(
    val imdbId: String,
    /** Original title (P1476), else the label in the original language. */
    val title: String?,
    /** ISO 639-1 of the original language (P364), when known. */
    val language: String?,
    /** ISO 3166-1 alpha-2 country of origin (P495), when known. */
    val country: String?,
    /** Wikidata ids of the original broadcasters (P449), e.g. TRT 1. */
    val broadcasters: List<String>
) {
    val isTurkish: Boolean get() = language == "tr" || country == "TR"
}

internal object OfficialTitles {
    private const val API = "https://www.wikidata.org/w/api.php"
    private val cache = ConcurrentHashMap<String, OriginalTitle>()

    /** Wikidata language items -> ISO 639-1 (the common original languages of series and films). */
    private val LANGUAGES = mapOf(
        "Q256" to "tr", "Q1860" to "en", "Q1321" to "es", "Q150" to "fr", "Q188" to "de", "Q13955" to "ar",
        "Q9176" to "ko", "Q5287" to "ja", "Q7737" to "ru", "Q652" to "it", "Q5146" to "pt", "Q1568" to "hi",
        "Q7411" to "nl", "Q9027" to "sv", "Q9035" to "da", "Q9043" to "no", "Q1412" to "fi", "Q809" to "pl",
        "Q9168" to "fa", "Q9288" to "he", "Q9056" to "cs", "Q9067" to "hu", "Q7913" to "ro", "Q9129" to "el",
        "Q7850" to "zh", "Q9217" to "th", "Q9199" to "vi", "Q9240" to "id", "Q1617" to "ur", "Q9610" to "bn",
        "Q8641" to "uk", "Q9292" to "az", "Q8108" to "ka", "Q8785" to "hy"
    )

    /** Wikidata country items -> ISO 3166-1 alpha-2. */
    private val COUNTRIES = mapOf(
        "Q43" to "TR", "Q30" to "US", "Q145" to "GB", "Q29" to "ES", "Q142" to "FR", "Q183" to "DE", "Q884" to "KR",
        "Q17" to "JP", "Q159" to "RU", "Q38" to "IT", "Q155" to "BR", "Q668" to "IN", "Q96" to "MX", "Q414" to "AR",
        "Q55" to "NL", "Q34" to "SE", "Q35" to "DK", "Q20" to "NO", "Q33" to "FI", "Q36" to "PL", "Q794" to "IR",
        "Q801" to "IL", "Q79" to "EG", "Q851" to "SA", "Q16" to "CA", "Q408" to "AU", "Q148" to "CN", "Q865" to "TW",
        "Q869" to "TH", "Q252" to "ID", "Q843" to "PK", "Q212" to "UA", "Q227" to "AZ", "Q230" to "GE", "Q45" to "PT"
    )

    /** Null when the id is unknown to Wikidata or the lookup failed (callers fall back to the Cinemeta title). */
    fun lookup(imdbId: String, userAgent: String): OriginalTitle? {
        cache[imdbId]?.let { return it }
        if (!Regex("^tt\\d{5,10}$").matches(imdbId)) return null
        val search = JSONObject(get("$API?action=query&list=search&srlimit=1&format=json&srsearch=" +
            URLEncoder.encode("haswbstatement:P345=$imdbId", "UTF-8"), userAgent))
        val qid = search.optJSONObject("query")?.optJSONArray("search")?.optJSONObject(0)?.optString("title")
            ?.takeIf { it.startsWith("Q") } ?: return null
        val entity = JSONObject(get("$API?action=wbgetentities&format=json&props=labels%7Cclaims&ids=$qid", userAgent))
            .optJSONObject("entities")?.optJSONObject(qid) ?: return null
        return parseEntity(imdbId, entity).also { cache[imdbId] = it }
    }

    /** Parses a wbgetentities entity (exposed for tests). */
    fun parseEntity(imdbId: String, entity: JSONObject): OriginalTitle {
        val claims = entity.optJSONObject("claims") ?: JSONObject()
        fun itemIds(p: String): List<String> {
            val arr = claims.optJSONArray(p) ?: return emptyList()
            return (0 until arr.length()).mapNotNull {
                arr.optJSONObject(it)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value")?.optString("id")
                    ?.takeIf { id -> id.isNotBlank() }
            }
        }
        val language = itemIds("P364").firstNotNullOfOrNull { LANGUAGES[it] }
        val country = itemIds("P495").firstNotNullOfOrNull { COUNTRIES[it] }
        var title: String? = null
        claims.optJSONArray("P1476")?.let { arr ->
            for (i in 0 until arr.length()) {
                val v = arr.optJSONObject(i)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value") ?: continue
                val text = v.optString("text").takeIf { it.isNotBlank() } ?: continue
                if (title == null || v.optString("language") == language) title = text
            }
        }
        if (title == null && language != null) {
            title = entity.optJSONObject("labels")?.optJSONObject(language)?.optString("value")?.takeIf { it.isNotBlank() }
        }
        return OriginalTitle(imdbId, title, language, country, itemIds("P449"))
    }

    private fun get(url: String, userAgent: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Wikidata HTTP $code")
            return conn.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }
}
