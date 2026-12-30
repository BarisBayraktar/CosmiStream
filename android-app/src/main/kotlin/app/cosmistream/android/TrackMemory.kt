package app.cosmistream.android

import android.content.SharedPreferences
import org.json.JSONObject

/** The viewer's audio / subtitle choice for one title or series: by language (and title), not by track number. */
internal data class TrackPick(
    val lang: String? = null,
    val title: String? = null,
    /** Subtitles switched off. */
    val off: Boolean = false,
    val forced: Boolean = false,
    /** An online subtitle: its language is searched for again. */
    val online: Boolean = false
)

internal object TrackMemory {
    private const val MAX = 200

    fun get(prefs: SharedPreferences, profile: String, id: String, type: String): TrackPick? = runCatching {
        val o = JSONObject(prefs.getString("tracks.$profile", null) ?: return null).optJSONObject(id)?.optJSONObject(type)
            ?: return null
        TrackPick(
            lang = o.optString("l").takeIf { it.isNotEmpty() }, title = o.optString("t").takeIf { it.isNotEmpty() },
            off = o.optBoolean("off"), forced = o.optBoolean("f"), online = o.optBoolean("on")
        )
    }.getOrNull()

    fun put(prefs: SharedPreferences, profile: String, id: String, type: String, pick: TrackPick) {
        val all = runCatching { JSONObject(prefs.getString("tracks.$profile", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val entry = all.optJSONObject(id) ?: JSONObject()
        entry.put(type, JSONObject().put("l", pick.lang.orEmpty()).put("t", pick.title.orEmpty())
            .put("off", pick.off).put("f", pick.forced).put("on", pick.online))
        entry.put("at", System.currentTimeMillis())
        all.put(id, entry)
        LastSources.trim(all, MAX)
        prefs.edit().putString("tracks.$profile", all.toString()).apply()
    }

    fun of(t: MpvPlayer.Track, online: Boolean = false) =
        TrackPick(lang = MpvPlayer.languageKey(t.lang, t.title), title = t.title, forced = t.forced, online = online)

    /** The track of [type] matching [want], or null when this file has none like it (the defaults then stay). */
    fun match(tracks: List<MpvPlayer.Track>, type: String, want: TrackPick): MpvPlayer.Track? {
        val list = tracks.filter { it.type == type }
        val same = if (want.lang != null) list.filter { MpvPlayer.languageKey(it.lang, it.title) == want.lang }
            else list.filter { want.title != null && it.title.equals(want.title, ignoreCase = true) }
        return same.maxByOrNull { t ->
            (if (t.title.orEmpty().equals(want.title.orEmpty(), ignoreCase = true)) 4 else 0) +
                (if (t.forced == want.forced) 2 else 0) + (if (t.selected) 1 else 0)
        }
    }
}
