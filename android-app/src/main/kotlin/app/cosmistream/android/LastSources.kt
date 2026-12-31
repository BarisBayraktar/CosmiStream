package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * The source last played for a title / episode, so it can be resumed from the same one: what it is, never where it is.
 * No stream or page address, header, tracker or token is kept (a debrid link is a signed, expiring sign-in); the
 * provider is asked again and the same choice is looked for in its answer. Text is normalised ([SourceMatch]).
 */
internal data class LastSource(
    val provider: String,
    /** The Stremio add-on; null for the rows of [kind]. */
    val addon: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    /** [SourceMatch.groupKey] of an add-on stream's `bingeGroup`. */
    val group: String = "",
    val ytId: String? = null,
    /** The file's size, when an add-on gave it. */
    val size: Long = 0L,
    /** Rows that aren't add-on streams: [CS], [KODI], [TORRENT], [WEB], [SITE], [THEATER] or [OFFICIAL]; "" otherwise. */
    val kind: String = "",
    /** The plugin's / add-on's id, or the site. */
    val providerId: String = "",
    val traits: SourceTraits = SourceTraits(),
    /** What was chosen in a Kodi add-on's own quality / server dialogs. */
    val picks: List<String> = emptyList(),
    /** The site's own id of the item ([SourceMatch.pageKey]) for [SITE], [THEATER] and [WEB]: a path, never an address. */
    val ref: String = ""
) {
    fun toJson(): JSONObject {
        fun text(s: String) = SourceMatch.noAddress(s)
        return JSONObject().apply {
            put("p", text(provider))
            addon?.let { put("a", text(it)) }
            infoHash?.let { put("h", text(it)) }
            fileIdx?.let { put("f", it) }
            if (group.isNotEmpty()) put("g", text(group))
            ytId?.let { put("yt", text(it)) }
            if (size > 0L) put("z", size)
            if (kind.isNotEmpty()) put("kd", text(kind))
            if (providerId.isNotEmpty()) put("id", text(providerId))
            if (ref.isNotEmpty()) put("r", text(ref))
            put("m", JSONObject()
                // The one address allowed: a Kodi add-on's own path, cleaned of everything volatile.
                .put("i", traits.identity.takeIf { it.startsWith("plugin://") }.orEmpty())
                .put("l", text(traits.label)).put("q", text(traits.quality)).put("s", text(traits.source))
                .put("y", text(traits.type)).put("g", JSONArray(traits.languages.map(::text)))
                .put("mt", text(traits.matchedTitle)).put("h", text(traits.infoHash)).put("o", traits.only))
            if (picks.isNotEmpty()) put("pk", JSONArray(picks.map(::text)))
        }
    }

    companion object {
        const val CS = "cs"
        const val KODI = "kodi"
        const val TORRENT = "torrent"
        const val WEB = "web"
        const val SITE = "site"
        const val THEATER = "theater"
        /** An official upload on YouTube, found by title. */
        const val OFFICIAL = "yt"
        /** The live channel last watched: kept under this id, not under a title. */
        const val CHANNEL = "channel"

        /** Fields of records written before addresses were left out. */
        val OLD_FIELDS = listOf("k", "n", "t", "u", "tr", "x")

        /** A live channel by its name (no playlist address, which carries the sign-in). */
        fun ofChannel(name: String): LastSource =
            LastSource(provider = CHANNEL, kind = CHANNEL, traits = SourceTraits(label = SourceMatch.noAddress(name)))

        /** A video browsed to inside a Kodi add-on: the folder it is listed in (cleaned) and its name there. */
        fun ofKodiBrowsed(addonId: String, addonName: String, folder: String, label: String): LastSource = LastSource(
            provider = addonName, kind = KODI, providerId = addonId, ref = BROWSED,
            traits = SourceTraits(identity = SourceMatch.stableIdentity(folder), label = SourceMatch.noAddress(label)))

        /** [ref] of an [ofKodiBrowsed] record. */
        const val BROWSED = "browse"

        /** An add-on stream's identity; [name], [title] and [hints] are what the add-on said. */
        fun ofAddon(addon: String, name: String, title: String, infoHash: String?, fileIdx: Int?, hints: StreamHints): LastSource {
            // The release is the file name, or the title's first line (the rest is seeders and the like).
            val release = hints.filename ?: title.substringBefore('\n')
            return LastSource(
                provider = addon, addon = addon, providerId = addon, infoHash = infoHash?.lowercase(), fileIdx = fileIdx,
                group = SourceMatch.groupKey(hints.bingeGroup), ytId = hints.ytId, size = hints.videoSize ?: 0L,
                traits = SourceTraits(
                    label = SourceMatch.normalised(name), quality = SourceMatch.qualityOf(name, release, title),
                    languages = StreamLanguages.ofRow(addon, name, title).toList(),
                    matchedTitle = SourceMatch.normalised(release), size = hints.videoSize ?: 0L))
        }

        fun fromJson(o: JSONObject): LastSource {
            fun opt(n: String) = if (o.has(n)) o.optString(n).takeIf { it.isNotEmpty() } else null
            fun list(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
            val m = o.optJSONObject("m")
            val addon = opt("a")
            val fileIdx = if (o.has("f")) o.optInt("f") else null
            // An add-on record of the old form: its identity is taken from it, its addresses are dropped.
            if (addon != null && m == null) {
                return ofAddon(addon, o.optString("n"), o.optString("t"), opt("h"), fileIdx, StreamHints.fromJson(o.optJSONObject("x")))
            }
            val size = o.optLong("z")
            // A web record of the old form kept the page's address: its path is taken from it.
            val oldPage = if (o.optString("kd") == WEB) m?.optString("i").orEmpty() else ""
            return LastSource(
                provider = o.optString("p"), addon = addon, infoHash = opt("h"), fileIdx = fileIdx, group = o.optString("g"),
                ytId = opt("yt"), size = size, kind = o.optString("kd"), providerId = o.optString("id"),
                traits = if (m == null) SourceTraits() else SourceTraits(
                    identity = m.optString("i").takeIf { it.startsWith("plugin://") }.orEmpty(),
                    label = m.optString("l"), quality = m.optString("q"), source = m.optString("s"), type = m.optString("y"),
                    languages = list(m.optJSONArray("g")), matchedTitle = m.optString("mt"), infoHash = m.optString("h"),
                    only = m.optBoolean("o"), size = size),
                picks = list(o.optJSONArray("pk")), ref = o.optString("r").ifEmpty { SourceMatch.pageRef(o.optString("id"), oldPage) })
        }
    }
}

/** Kept in its own preference file (not part of the app's backup export), the newest [MAX] titles / episodes. */
internal object LastSources {
    private const val MAX = 200
    private const val FILE = "player_memory"

    fun open(context: Context): SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun key(id: String, season: Int, episode: Int): String = "$id|$season|$episode"

    /** The profile's records; ones of the old form lose their addresses the first time they are read. */
    private fun read(prefs: SharedPreferences, profile: String): JSONObject {
        val all = runCatching { JSONObject(prefs.getString("last_source.$profile", "{}") ?: "{}") }.getOrDefault(JSONObject())
        if (strip(all)) prefs.edit().putString("last_source.$profile", all.toString()).apply()
        return all
    }

    /** Rewrites entries that still carry old fields; true when one did. */
    fun strip(all: JSONObject): Boolean {
        var changed = false
        for (k in all.keys().asSequence().toList()) {
            val o = all.optJSONObject(k)
            if (o != null && LastSource.OLD_FIELDS.none { o.has(it) }) continue
            changed = true
            val clean = o?.let { runCatching { LastSource.fromJson(it).toJson().put("at", it.optLong("at")) }.getOrNull() }
            if (clean == null) all.remove(k) else all.put(k, clean)
        }
        return changed
    }

    fun get(prefs: SharedPreferences, profile: String, id: String, season: Int, episode: Int): LastSource? = runCatching {
        read(prefs, profile).optJSONObject(key(id, season, episode))?.let(LastSource::fromJson)
    }.getOrNull()

    /** The source used most recently for any episode of the title [id]. */
    fun latest(prefs: SharedPreferences, profile: String, id: String): LastSource? = runCatching {
        latest(read(prefs, profile), id)?.let(LastSource::fromJson)
    }.getOrNull()

    fun latest(all: JSONObject, id: String): JSONObject? =
        all.keys().asSequence().filter { it.startsWith("$id|") }.mapNotNull { all.optJSONObject(it) }.maxByOrNull { it.optLong("at") }

    fun put(prefs: SharedPreferences, profile: String, id: String, season: Int, episode: Int, source: LastSource) {
        val all = read(prefs, profile)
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
