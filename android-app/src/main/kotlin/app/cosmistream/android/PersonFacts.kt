package app.cosmistream.android

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * A person's details from Wikidata, by IMDb id ("nm…"), with labels in the app language: occupations, birth name,
 * citizenship, height, spouses, awards (and how many nominations) and social profiles. Keyless; cached in memory;
 * blocking, never on the main thread. The same lookup as the desktop app's PersonFacts.java.
 */
internal object PersonFacts {
    data class Facts(
        val occupations: List<String>,
        val birthName: String,
        val citizenships: List<String>,
        val height: String,
        val spouses: List<String>,
        val awards: List<String>,
        val awardCount: Int,
        val nominationCount: Int,
        /** Name ("Instagram") -> profile URL, in display order. */
        val socials: Map<String, String>
    ) {
        val isEmpty: Boolean
            get() = occupations.isEmpty() && birthName.isEmpty() && citizenships.isEmpty() && height.isEmpty() &&
                spouses.isEmpty() && awardCount == 0 && nominationCount == 0 && socials.isEmpty()
    }

    private val cache = ConcurrentHashMap<String, Facts>()
    private val UA = "CosmiStream/" + BuildConfig.VERSION_NAME + " (https://codefloe.com/BarisBayraktar/CosmiStream)"

    /** The big ones first in the awards list; matched on the label in any of the app's languages. */
    private val MAJOR_AWARDS = listOf("academy award", "oscar", "akademi ödülü", "golden globe", "altın küre", "emmy",
        "bafta", "screen actors guild", "cannes", "palme", "venice", "venedik", "berlin", "grammy", "tony")

    fun lookup(imdbId: String?, lang: String?): Facts? {
        if (imdbId == null || !Regex("""nm\d+""").matches(imdbId)) return null
        val l = MultiLangTitles.normalizeLang(lang).ifEmpty { "en" }
        val key = "$imdbId|$l"
        cache[key]?.let { return it }
        val langs = if (l == "en") "en" else "$l,en"
        // Two small queries: awards and nominations can run to hundreds, so they are not crossed with the rest.
        val q1 = "SELECT (GROUP_CONCAT(DISTINCT ?occL; separator=\"|\") AS ?occ) " +
            "(GROUP_CONCAT(DISTINCT ?citL; separator=\"|\") AS ?cit) (GROUP_CONCAT(DISTINCT ?spL; separator=\"|\") AS ?sp) " +
            "(SAMPLE(?bn) AS ?birthName) (SAMPLE(?h) AS ?height) (SAMPLE(?hu) AS ?unit) (SAMPLE(?ig) AS ?instagram) " +
            "(SAMPLE(?x) AS ?twitter) (SAMPLE(?fb) AS ?facebook) (SAMPLE(?tk) AS ?tiktok) (SAMPLE(?yt) AS ?youtube) WHERE { " +
            "?item wdt:P345 \"$imdbId\" . " +
            "OPTIONAL { ?item wdt:P106 ?o . } OPTIONAL { ?item wdt:P27 ?c . } OPTIONAL { ?item wdt:P26 ?s . } " +
            "OPTIONAL { ?item wdt:P1477 ?bn . } " +
            "OPTIONAL { ?item p:P2048/psv:P2048 [ wikibase:quantityAmount ?h ; wikibase:quantityUnit ?hu ] . } " +
            "OPTIONAL { ?item wdt:P2003 ?ig . } OPTIONAL { ?item wdt:P2002 ?x . } OPTIONAL { ?item wdt:P2013 ?fb . } " +
            "OPTIONAL { ?item wdt:P7085 ?tk . } OPTIONAL { ?item wdt:P2397 ?yt . } " +
            "SERVICE wikibase:label { bd:serviceParam wikibase:language \"$langs\". " +
            "?o rdfs:label ?occL . ?c rdfs:label ?citL . ?s rdfs:label ?spL . } }"
        val q2 = "SELECT ?awL ?nomN WHERE { { ?item wdt:P345 \"$imdbId\" ; wdt:P166 ?aw . " +
            "SERVICE wikibase:label { bd:serviceParam wikibase:language \"$langs\". ?aw rdfs:label ?awL . } } " +
            "UNION { SELECT (COUNT(DISTINCT ?n) AS ?nomN) WHERE { ?i wdt:P345 \"$imdbId\" ; wdt:P1411 ?n . } } }"
        val r1 = rows(q1) ?: return null
        val r2 = rows(q2)
        val f = r1.firstOrNull() ?: JSONObject()

        val awards = ArrayList<String>()
        var nominations = 0
        r2?.forEach { row ->
            val a = value(row, "awL")
            if (a.isNotEmpty() && !Regex("""Q\d+""").matches(a) && a !in awards) awards += a
            value(row, "nomN").toIntOrNull()?.let { nominations = maxOf(nominations, it) }
        }
        val awardCount = awards.size
        awards.sortBy { majorRank(it) }

        val socials = LinkedHashMap<String, String>()
        putSocial(socials, "Instagram", value(f, "instagram"), "https://www.instagram.com/%s/")
        putSocial(socials, "X", value(f, "twitter"), "https://x.com/%s")
        putSocial(socials, "Facebook", value(f, "facebook"), "https://www.facebook.com/%s")
        putSocial(socials, "TikTok", value(f, "tiktok"), "https://www.tiktok.com/@%s")
        putSocial(socials, "YouTube", value(f, "youtube"), "https://www.youtube.com/channel/%s")

        val loc = Locale.forLanguageTag(l)
        val facts = Facts(capitalized(split(value(f, "occ")), loc), value(f, "birthName"), capitalized(split(value(f, "cit")), loc),
            height(value(f, "height"), value(f, "unit")), split(value(f, "sp")), awards, awardCount, nominations, socials)
        cache[key] = facts
        return facts
    }

    /** Wikidata writes occupations in lower case: first letters upper case by the language's rules (Turkish "i" -> "İ"). */
    private fun capitalized(items: List<String>, loc: Locale): List<String> =
        items.map { s -> if (s.isNotEmpty() && s[0].isLowerCase()) s.substring(0, 1).uppercase(loc) + s.substring(1) else s }

    private fun majorRank(award: String): Int {
        val a = award.lowercase(Locale.ROOT)
        return MAJOR_AWARDS.indexOfFirst { a.contains(it) }.let { if (it < 0) MAJOR_AWARDS.size else it }
    }

    /** Only plain handles: a value with a slash or space could point the link elsewhere. */
    private fun putSocial(out: MutableMap<String, String>, name: String, handle: String, url: String) {
        if (handle.isEmpty() || !Regex("""[A-Za-z0-9._@-]{1,100}""").matches(handle)) return
        out[name] = String.format(Locale.ROOT, url, handle.removePrefix("@"))
    }

    /** "190", unit centimetre (Q174728) or metre (Q11573) -> "1.90 m" with the app language's separator. */
    private fun height(amount: String, unit: String): String {
        var v = amount.removePrefix("+").toDoubleOrNull() ?: return ""
        when {
            unit.endsWith("/Q174728") -> v /= 100.0
            !unit.endsWith("/Q11573") -> return ""
        }
        return if (v > 0.5 && v < 2.8) AppI18n.num(v, 2) + " m" else ""
    }

    /** "a|b|Q123" -> [a, b]: entities without a label in either language are left out. */
    private fun split(joined: String): List<String> =
        joined.split('|').map { it.trim() }.filter { it.isNotEmpty() && !Regex("""Q\d+""").matches(it) }.distinct()

    private fun value(row: JSONObject, name: String): String = row.optJSONObject(name)?.optString("value")?.trim().orEmpty()

    /** The query's result rows, or null when Wikidata didn't answer. */
    private fun rows(sparql: String): List<JSONObject>? {
        val url = "https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(sparql, "UTF-8")
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            conn.connectTimeout = 6_000
            conn.readTimeout = 12_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/sparql-results+json")
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.use { input ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    total += n
                    if (total > 2 * 1024 * 1024) return null
                    buf.write(chunk, 0, n)
                }
                String(buf.toByteArray(), Charsets.UTF_8)
            }
            val arr = JSONObject(body).optJSONObject("results")?.optJSONArray("bindings") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
