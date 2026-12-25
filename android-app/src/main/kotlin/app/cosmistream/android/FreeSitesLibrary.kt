package app.cosmistream.android

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-profile Library entries for the Documentaries / Cartoons screens (port of the desktop's FreeSitesLibrary):
 * titles saved with "Add to Library" and the ones played (newest first). Stored as a JSON list in the main prefs
 * under the profile's "freesites_library.<profile key>" ([ProfileData.BASE_KEYS]), same fields as Desktop's file.
 */
internal object FreeSitesLibrary {
    const val BASE_KEY = "freesites_library"
    const val DOCUMENTARIES = "DOCUMENTARIES"
    const val CARTOONS = "CARTOONS"
    /** Theater screen performances (YouTube / Dailymotion / Odysee pages; WebVideos). */
    const val THEATER = "THEATER"

    /** At most this many played-but-not-saved titles are remembered per profile. */
    private const val MAX_HISTORY = 200

    data class Entry(val kind: String, val item: FreeSites.Item, val saved: Boolean, val playedAt: Long)

    fun kindOf(docs: Boolean): String = if (docs) DOCUMENTARIES else CARTOONS

    @Synchronized
    fun load(prefs: SharedPreferences, key: String): List<Entry> {
        val out = ArrayList<Entry>()
        val raw = prefs.getString(key, null) ?: return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val url = str(m, "url") ?: continue
                val title = str(m, "title") ?: continue
                if (!url.startsWith("https://")) continue
                val item = FreeSites.Item(url, title, str(m, "subtitle"), str(m, "thumb"), str(m, "duration"),
                    str(m, "synopsis"), str(m, "seriesUrl"), str(m, "seriesName"), m.optBoolean("folder", false))
                out += Entry(str(m, "kind").orEmpty(), item, m.optBoolean("saved", false), m.optLong("playedAt", 0L))
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** Entries of one [kind]: saved titles first (in save order), then played ones, newest first. */
    fun of(prefs: SharedPreferences, key: String, kind: String): List<Entry> {
        val all = load(prefs, key).filter { it.kind == kind }
        return all.filter { it.saved } + all.filter { !it.saved }.sortedByDescending { it.playedAt }
    }

    fun isSaved(prefs: SharedPreferences, key: String, url: String): Boolean =
        load(prefs, key).any { it.saved && it.item.url == url }

    @Synchronized
    fun setSaved(prefs: SharedPreferences, key: String, kind: String, item: FreeSites.Item, saved: Boolean) {
        val map = byUrl(prefs, key)
        val prev = map[item.url]
        val at = prev?.playedAt ?: 0L
        if (!saved && at == 0L) map.remove(item.url)
        else map[item.url] = Entry(kind, merge(prev, item), saved, at)
        store(prefs, key, map)
    }

    @Synchronized
    fun recordPlay(prefs: SharedPreferences, key: String, kind: String, item: FreeSites.Item) {
        val map = byUrl(prefs, key)
        val prev = map.remove(item.url)
        map[item.url] = Entry(kind, merge(prev, item), prev?.saved == true, System.currentTimeMillis())
        // Trim the oldest unsaved history.
        val unsaved = map.values.filter { !it.saved }.sortedBy { it.playedAt }
        if (unsaved.size > MAX_HISTORY) {
            for (e in unsaved.take(unsaved.size - MAX_HISTORY)) map.remove(e.item.url)
        }
        store(prefs, key, map)
    }

    @Synchronized
    fun forget(prefs: SharedPreferences, key: String, url: String) {
        val map = byUrl(prefs, key)
        if (map.remove(url) != null) store(prefs, key, map)
    }

    /** Keeps artwork / synopsis from an earlier copy when the new one lacks them (e.g. from a search result). */
    private fun merge(prev: Entry?, it: FreeSites.Item): FreeSites.Item {
        if (prev == null) return it
        val p = prev.item
        return FreeSites.Item(it.url, it.title, or(it.subtitle, p.subtitle), or(it.thumb, p.thumb), or(it.duration, p.duration),
            or(it.synopsis, p.synopsis), or(it.seriesUrl, p.seriesUrl), or(it.seriesName, p.seriesName), it.folder)
    }

    private fun byUrl(prefs: SharedPreferences, key: String): LinkedHashMap<String, Entry> {
        val map = LinkedHashMap<String, Entry>()
        for (e in load(prefs, key)) map[e.item.url] = e
        return map
    }

    private fun store(prefs: SharedPreferences, key: String, map: Map<String, Entry>) {
        val arr = JSONArray()
        for (e in map.values) {
            val it = e.item
            val m = JSONObject()
            m.put("kind", e.kind)
            m.put("url", it.url)
            m.put("title", it.title)
            putIf(m, "subtitle", it.subtitle)
            putIf(m, "thumb", it.thumb)
            putIf(m, "duration", it.duration)
            putIf(m, "synopsis", it.synopsis)
            putIf(m, "seriesUrl", it.seriesUrl)
            putIf(m, "seriesName", it.seriesName)
            if (it.folder) m.put("folder", true)
            if (e.saved) m.put("saved", true)
            if (e.playedAt > 0) m.put("playedAt", e.playedAt)
            arr.put(m)
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun putIf(m: JSONObject, k: String, v: String?) {
        if (!v.isNullOrBlank()) m.put(k, v)
    }

    private fun or(a: String?, b: String?): String? = if (!a.isNullOrBlank()) a else b

    private fun str(m: JSONObject, k: String): String? = if (m.has(k) && !m.isNull(k)) (m.opt(k) as? String) else null
}
