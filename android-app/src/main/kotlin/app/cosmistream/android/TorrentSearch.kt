package app.cosmistream.android

import android.util.Log
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * Optional public torrent-index search (Settings → Streaming, off by default): Bitsearch and BT4G (its RSS feed,
 * which isn't behind a browser challenge). Each provider is isolated: a failing or changed site only drops its own
 * results, never other sources. Results become ordinary torrent rows of the details stream picker.
 * Port of Desktop's TorrentSearch.java. Blocking; call off the main thread.
 */
internal object TorrentSearch {
    private const val TAG = "CosmiStreamTorrentSearch"
    const val BITSEARCH = "https://bitsearch.eu/search?q="
    const val BT4G_RSS = "https://bt4gprx.com/search?page=rss&q="
    private const val MAX_PER_PROVIDER = 30
    private const val MAX_TRACKERS = 20
    private const val MAX_BYTES = 2 * 1024 * 1024

    /** One search hit: [source] is the provider name the picker groups it under; [hash] is the lower-case info hash. */
    data class Result(val source: String, val hash: String, val title: String, val size: String?, val trackers: List<String>)

    /** "Title Year" for a movie, "Title S01E02" for an episode. */
    fun queryFor(title: String?, year: Int, season: Int?, episode: Int?): String {
        val t = title.orEmpty().replace(Regex("[:'’]"), "").trim()
        if (season != null && episode != null) return t + String.format(Locale.ROOT, " S%02dE%02d", season, episode)
        return if (year > 0) "$t $year" else t
    }

    /** Both providers' results, de-duplicated by info hash (first provider wins). [fetch] is a capped HTTP GET. */
    fun search(query: String, fetch: (String, Int) -> String): List<Result> {
        val out = LinkedHashMap<String, Result>()
        try {
            for (r in bitsearch(query, fetch)) if (r.hash !in out) out[r.hash] = r
        } catch (e: Exception) {
            Log.w(TAG, "Bitsearch: ${e.message}")
        }
        try {
            for (r in bt4g(query, fetch)) if (r.hash !in out) out[r.hash] = r
        } catch (e: Exception) {
            Log.w(TAG, "BT4G: ${e.message}")
        }
        return out.values.toList()
    }

    private val BS_LINK = Regex("href=\"/download/torrent/([0-9A-Fa-f]{40})\\?title=([^\"]*)\"")
    private val SIZE = Regex("(\\d+(?:[.,]\\d+)?)\\s?(GB|MB|KB|GiB|MiB|KiB)\\b")
    private val TAGS = Regex("<[^>]+>")

    /** Bitsearch results page: each result has a `/download/torrent/<HASH>?title=...` link, its size before it. */
    fun bitsearch(query: String, fetch: (String, Int) -> String): List<Result> {
        val html = fetch(BITSEARCH + URLEncoder.encode(query, "UTF-8"), MAX_BYTES)
        val out = ArrayList<Result>()
        var prevEnd = 0
        for (m in BS_LINK.findAll(html)) {
            if (out.size >= MAX_PER_PROVIDER) break
            val block = html.substring(prevEnd, m.range.first)
            prevEnd = m.range.last + 1
            val title = htmlUnescape(m.groupValues[2]).trim()
            // Seeder counts are filled in by the page's script (static HTML always says 0): leave them unknown.
            val size = SIZE.findAll(block.replace(TAGS, " ")).lastOrNull()?.let { "${it.groupValues[1]} ${it.groupValues[2]}" }
            out += Result("Bitsearch", m.groupValues[1].lowercase(Locale.ROOT), title, size, emptyList())
        }
        return out
    }

    private val RSS_ITEM = Regex("(?s)<item>(.*?)</item>")
    private val RSS_TITLE = Regex("(?s)<title>(.*?)</title>")
    private val RSS_LINK = Regex("(?s)<link>(magnet:[^<]+)</link>")
    private val RSS_DESC = Regex("(?s)<description>(.*?)</description>")
    private val BTIH = Regex("(?i)xt=urn:btih:([0-9a-f]{40})")

    /** BT4G RSS: `<item><title>..</title><link>magnet:?...</link><description>size...</description></item>`. */
    fun bt4g(query: String, fetch: (String, Int) -> String): List<Result> {
        val xml = fetch(BT4G_RSS + URLEncoder.encode(query, "UTF-8"), MAX_BYTES)
        val out = ArrayList<Result>()
        for (item in RSS_ITEM.findAll(xml)) {
            if (out.size >= MAX_PER_PROVIDER) break
            val body = item.groupValues[1]
            val link = RSS_LINK.find(body) ?: continue
            val magnet = htmlUnescape(link.groupValues[1])
            val hash = BTIH.find(magnet)?.groupValues?.get(1) ?: continue
            val title = RSS_TITLE.find(body)?.let { t ->
                htmlUnescape(t.groupValues[1].replace("<![CDATA[", "").replace("]]>", "")).trim()
            }?.takeIf { t -> t.isNotEmpty() } ?: hash
            val size = RSS_DESC.find(body)?.let { d -> SIZE.find(htmlUnescape(d.groupValues[1])) }
                ?.let { z -> "${z.groupValues[1]} ${z.groupValues[2]}" }
            out += Result("BT4G", hash.lowercase(Locale.ROOT), title, size, trackers(magnet))
        }
        return out
    }

    /**
     * Trackers of an untrusted magnet: only http(s) / udp announce URLs are kept, so a page can't make the torrent
     * engine fetch arbitrary URLs (web seeds, peer addresses and other parameters are dropped). No "tracker:" prefix.
     */
    fun trackers(magnet: String): List<String> {
        val out = ArrayList<String>()
        val q = magnet.indexOf('?')
        if (q < 0) return out
        for (p in magnet.substring(q + 1).split('&')) {
            if (!p.regionMatches(0, "tr=", 0, 3, ignoreCase = true)) continue
            val tr = try {
                URLDecoder.decode(p.substring(3), "UTF-8").trim()
            } catch (e: IllegalArgumentException) {
                continue
            }
            if (tr.any { it.code < 0x20 }) continue
            val low = tr.lowercase(Locale.ROOT)
            if (low.startsWith("udp://") || low.startsWith("http://") || low.startsWith("https://")) out += tr
            if (out.size >= MAX_TRACKERS) break
        }
        return out
    }

    private fun htmlUnescape(s: String): String =
        s.replace("&amp;", "&").replace("&#38;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
}
