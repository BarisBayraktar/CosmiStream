package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** The stream last played for a title / episode, so it can be resumed from the same source. */
internal data class LastSource(
    /** Source-list row key and provider (also for rows that aren't add-on streams). */
    val key: String,
    val provider: String,
    /** The add-on stream itself; null for CloudStream / Kodi / site rows, which only their list can start. */
    val addon: String? = null,
    val name: String = "",
    val title: String = "",
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    val hints: StreamHints = StreamHints.NONE
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("k", key)
        put("p", provider)
        addon?.let { put("a", it) }
        put("n", name)
        put("t", title)
        url?.let { put("u", it) }
        infoHash?.let { put("h", it) }
        fileIdx?.let { put("f", it) }
        if (trackers.isNotEmpty()) put("tr", JSONArray(trackers))
        if (hints != StreamHints.NONE) put("x", hints.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject): LastSource {
            fun opt(n: String) = if (o.has(n)) o.optString(n).takeIf { it.isNotEmpty() } else null
            val tr = o.optJSONArray("tr")
            return LastSource(
                key = o.optString("k"), provider = o.optString("p"), addon = opt("a"), name = o.optString("n"),
                title = o.optString("t"), url = opt("u"), infoHash = opt("h"),
                fileIdx = if (o.has("f")) o.optInt("f") else null,
                trackers = (0 until (tr?.length() ?: 0)).map { tr!!.getString(it) },
                hints = StreamHints.fromJson(o.optJSONObject("x"))
            )
        }
    }
}

/**
 * Kept in its own preference file (not part of the app's backup export: stream addresses can carry account keys),
 * the newest [MAX] titles / episodes.
 */
internal object LastSources {
    private const val MAX = 200
    private const val FILE = "player_memory"

    fun open(context: Context): SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun key(id: String, season: Int, episode: Int): String = "$id|$season|$episode"

    fun get(prefs: SharedPreferences, profile: String, id: String, season: Int, episode: Int): LastSource? = runCatching {
        JSONObject(prefs.getString("last_source.$profile", null) ?: return null)
            .optJSONObject(key(id, season, episode))?.let(LastSource::fromJson)
    }.getOrNull()

    fun put(prefs: SharedPreferences, profile: String, id: String, season: Int, episode: Int, source: LastSource) {
        val all = runCatching { JSONObject(prefs.getString("last_source.$profile", "{}") ?: "{}") }.getOrDefault(JSONObject())
        all.put(key(id, season, episode), source.toJson().put("at", System.currentTimeMillis()))
        trim(all, MAX)
        prefs.edit().putString("last_source.$profile", all.toString()).apply()
    }

    /** Drops the oldest entries (by "at") beyond [max]. */
    fun trim(all: JSONObject, max: Int) {
        val extra = all.length() - max
        if (extra <= 0) return
        all.keys().asSequence().toList().sortedBy { all.optJSONObject(it)?.optLong("at") ?: 0L }.take(extra).forEach { all.remove(it) }
    }
}
