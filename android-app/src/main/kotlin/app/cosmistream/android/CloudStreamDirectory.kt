package app.cosmistream.android

import org.json.JSONObject
import java.util.Locale

/**
 * The community CloudStream repositories listed on the CloudStream wiki, for the Marketplace. Read from the wiki when the
 * user asks for it; none is added by itself (anyone can edit a wiki, and plugins are other people's code). The desktop's
 * CloudStreamDirectory.java reads it the same way.
 */
internal object CloudStreamDirectory {
    const val API =
        "https://cloudstream.miraheze.org/w/api.php?action=parse&page=List_of_extensions&prop=wikitext&format=json&formatversion=2"
    const val MAX_BYTES = 1_000_000
    private const val MAX_ENTRIES = 200

    /** [url]: the repository's https address; [warned]: listed under "Repositories with anti-features". */
    data class Entry(
        val name: String, val group: String, val url: String, val warned: Boolean,
        val description: String = "", val icon: String = ""
    ) {
        fun matches(query: String): Boolean {
            val q = query.trim().lowercase(Locale.ROOT)
            return q.isEmpty() || q in "$name\n$description\n$origin".lowercase(Locale.ROOT)
        }

        /** "Phisher98 · raw.githubusercontent.com": tells repositories of the same name apart. */
        val origin: String get() {
            val p = url.removePrefix("https://").split('/')
            return if (p.size > 2) "${p[1]} · ${p[0]}" else p[0]
        }
    }

    private val PART = Regex("""(?m)^(={2,3})\s*([^=].*?)\s*\1\s*$|\{\{Extensions list/install\|\s*([^}|\s]+)""")
    private val TAG = Regex("<[^>]*>")
    private val LINK = Regex("""\[\[(?:[^\]|]*\|)?([^\]]*)\]\]""")
    private val TEMPLATE = Regex("""\{\{[^}]*\}\}""")

    /** The answer of [API]. */
    fun fromJson(json: String): List<Entry> =
        parse(JSONObject(json).getJSONObject("parse").getString("wikitext")).ifEmpty { error("the wiki's list couldn't be read") }

    /** [entry] with what the repository's own repo.json says of it. */
    fun describe(entry: Entry, repoJson: String): Entry {
        val o = runCatching { JSONObject(repoJson) }.getOrNull() ?: return entry
        return entry.copy(
            description = o.optString("description").split(Regex("\\s+")).joinToString(" ").trim(),
            icon = o.optString("iconUrl").takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
        )
    }

    /** Every entry described by [fetch] (its url -> repo.json); one that can't be read stays as it is. Blocking. */
    fun withDetails(entries: List<Entry>, fetch: (String) -> String): List<Entry> {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4, BgThreads.factory("cloudstream-directory"))
        return try {
            pool.invokeAll(entries.map { e -> java.util.concurrent.Callable { runCatching { describe(e, fetch(e.url)) }.getOrDefault(e) } },
                30, java.util.concurrent.TimeUnit.SECONDS)
                .mapIndexed { i, f -> runCatching { f.get() }.getOrDefault(entries[i]) }
        } finally {
            pool.shutdownNow()
        }
    }

    /** The page's wikitext: "== Group ==", "=== Repository ===" and {{Extensions list/install|cloudstreamrepo://…}}. */
    fun parse(wikitext: String): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        var group = ""
        var name = ""
        for (m in PART.findAll(wikitext)) {
            if (out.size >= MAX_ENTRIES) break
            val link = m.groupValues[3]
            if (link.isEmpty()) {
                if (m.groupValues[1].length == 2) { group = plain(m.groupValues[2]); name = "" } else name = plain(m.groupValues[2])
                continue
            }
            val kind = group.lowercase(Locale.ROOT)
            // CloudStream's own list is in the Marketplace already; a "loader" only adds every other repository.
            if (name.isEmpty() || kind == "official" || "loader" in kind) continue
            val url = httpsOf(link) ?: continue
            out.putIfAbsent(url.lowercase(Locale.ROOT), Entry(name, group, url, "anti-features" in kind))
        }
        return out.values.toList()
    }

    private fun httpsOf(link: String): String? {
        val url = if (link.startsWith("cloudstreamrepo://", ignoreCase = true)) "https://" + link.substring(18).removePrefix("https://") else link
        return url.takeIf { it.startsWith("https://") && it.length > 12 }
    }

    /** A heading without its markup, one line, not too long. */
    private fun plain(s: String): String {
        val t = s.replace(TAG, "").replace(LINK, "$1").replace(TEMPLATE, "").replace("'''", "").replace("''", "")
            .split(Regex("\\s+")).joinToString(" ").trim()
        return if (t.length > 80) t.take(79) + "…" else t
    }
}
