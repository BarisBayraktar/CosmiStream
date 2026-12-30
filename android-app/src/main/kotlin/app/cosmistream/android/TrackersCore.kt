package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.time.Instant

/**
 * Pure (Android-free apart from org.json) parsers and payload builders for alternative watch trackers:
 * FOSS self-hosted (MediaTracker, Ryot, Yamtrack, Watcharr, Custom Webhook) and cloud (Simkl, MDBList, Letterboxd).
 */
internal data class TrackerSyncData(
    val watchedKeys: Set<String>,
    val history: List<TraktHistoryItem>,
    val watchlistIds: Set<String>
) {
    companion object {
        val EMPTY = TrackerSyncData(emptySet(), emptyList(), emptySet())
    }
}

internal data class LetterboxdRssEntry(val title: String, val year: Int, val watchedAt: Long)

internal object TrackersCore {
    /** One title as two trackers (or two syncs) know it. */
    fun mergeHistory(prev: TraktHistoryItem?, h: TraktHistoryItem): TraktHistoryItem = if (prev == null) h else TraktHistoryItem(
        h.imdb, if (prev.type == "series" || h.type == "series") "series" else "movie",
        if (prev.title != prev.imdb) prev.title else h.title,
        if (prev.year > 0) prev.year else h.year,
        maxOf(prev.lastWatchedAt, h.lastWatchedAt),
        maxOf(prev.watchedEpisodes, h.watchedEpisodes)
    )

    fun mergeHistories(fresh: List<TraktHistoryItem>, previous: List<TraktHistoryItem>): List<TraktHistoryItem> {
        val map = LinkedHashMap<String, TraktHistoryItem>()
        for (h in fresh + previous) map[h.imdb] = mergeHistory(map[h.imdb], h)
        return map.values.toList()
    }

    /**
     * Counts a 429 / 5xx against a queued write, at most once per [spacingMs] (every new write flushes the queue, which
     * would use up all tries in seconds). True when the write should be given up.
     */
    fun countRefusal(op: org.json.JSONObject, nowMs: Long, spacingMs: Long, maxTries: Int): Boolean {
        if (nowMs - op.optLong("tn", 0L) < spacingMs) return false
        val n = op.optInt("n", 0) + 1
        op.put("n", n).put("tn", nowMs)
        return n >= maxTries
    }

    private val YEAR_RE = Regex("""(\d{4})""")
    private val XML_ITEM_RE = Regex("""<item>(.*?)</item>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LB_TITLE_RE = Regex("""<letterboxd:filmTitle>(.*?)</letterboxd:filmTitle>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LB_YEAR_RE = Regex("""<letterboxd:filmYear>(\d{4})</letterboxd:filmYear>""", RegexOption.IGNORE_CASE)
    private val LB_DATE_RE = Regex("""<letterboxd:watchedDate>(\d{4}-\d{2}-\d{2})</letterboxd:watchedDate>""", RegexOption.IGNORE_CASE)

    fun normalizeUrl(raw: String?): String? {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty()) return null
        val withScheme = if ("://" in t) t else "https://$t"
        val u = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (!u.scheme.equals("http", true) && !u.scheme.equals("https", true)) return null
        if (u.host.isNullOrBlank()) return null
        return withScheme.trimEnd('/')
    }

    fun cleanLetterboxdUsername(raw: String?): String? {
        val u = raw?.trim().orEmpty()
            .replace(Regex("""^https?://(www\.)?letterboxd\.com/""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""/.*$"""), "")
            .removePrefix("@")
            .trim()
        return u.takeIf { it.matches(Regex("""[A-Za-z0-9_.-]{1,64}""")) }
    }

    fun extractImdb(o: JSONObject?): String? {
        if (o == null) return null
        for (k in listOf("imdb", "imdbId", "imdb_id")) {
            val v = o.optString(k)
            if (MediaRef.isImdb(v)) return v
        }
        for (nested in listOf("ids", "externalIds", "external_ids")) {
            val sub = o.optJSONObject(nested) ?: continue
            for (k in listOf("imdb", "imdbId", "imdb_id")) {
                val v = sub.optString(k)
                if (MediaRef.isImdb(v)) return v
            }
        }
        return null
    }

    fun parseYear(vararg vals: Any?): Int {
        for (v in vals) {
            when (v) {
                is Number -> if (v.toInt() in 1880..2100) return v.toInt()
                is String -> YEAR_RE.find(v)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1880..2100 }?.let { return it }
            }
        }
        return 0
    }

    fun parseTimestamp(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return runCatching { Instant.parse(raw.trim()).toEpochMilli() }.getOrElse {
            raw.trim().toLongOrNull() ?: parseDateYmd(raw.trim())
        }
    }

    fun parseDateYmd(ymd: String?): Long {
        if (ymd == null || !ymd.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) return 0L
        return runCatching { Instant.parse("${ymd}T12:00:00Z").toEpochMilli() }.getOrDefault(0L)
    }

    private fun merge(map: MutableMap<String, TraktHistoryItem>, item: TraktHistoryItem) {
        val prev = map[item.imdb]
        if (prev == null) {
            map[item.imdb] = item
            return
        }
        map[item.imdb] = TraktHistoryItem(
            imdb = item.imdb,
            type = if (prev.type == "series" || item.type == "series") "series" else "movie",
            title = if (prev.title != prev.imdb) prev.title else item.title,
            year = if (prev.year > 0) prev.year else item.year,
            lastWatchedAt = maxOf(prev.lastWatchedAt, item.lastWatchedAt),
            watchedEpisodes = maxOf(prev.watchedEpisodes, item.watchedEpisodes)
        )
    }

    // region Simkl

    fun parseSimklAllItems(root: JSONObject?): TrackerSyncData {
        if (root == null) return TrackerSyncData.EMPTY
        val watched = LinkedHashSet<String>()
        val history = LinkedHashMap<String, TraktHistoryItem>()
        val watchlist = LinkedHashSet<String>()
        root.optJSONArray("movies")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = o.optString("status").lowercase()
                val mv = o.optJSONObject("movie") ?: continue
                val imdb = extractImdb(mv) ?: continue
                if (status == "plantowatch") {
                    watchlist += imdb
                } else if (status == "completed") {
                    watched += imdb
                    merge(history, TraktHistoryItem(
                        imdb, "movie", mv.optString("title").ifBlank { imdb },
                        mv.optInt("year", 0), parseTimestamp(o.optString("last_watched_at")), 1
                    ))
                }
            }
        }
        for (kind in listOf("shows", "anime")) {
            val arr = root.optJSONArray(kind) ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = o.optString("status").lowercase()
                val show = o.optJSONObject("show") ?: continue
                val imdb = extractImdb(show) ?: continue
                if (status == "plantowatch") watchlist += imdb
                var epsCount = 0
                o.optJSONArray("seasons")?.let { seasons ->
                    for (s in 0 until seasons.length()) {
                        val sm = seasons.optJSONObject(s) ?: continue
                        val sn = sm.optInt("number", -1)
                        val eps = sm.optJSONArray("episodes") ?: continue
                        for (e in 0 until eps.length()) {
                            val en = eps.optJSONObject(e)?.optInt("number", -1) ?: -1
                            if (sn >= 0 && en > 0) {
                                watched += "$imdb:$sn:$en"
                                epsCount++
                            }
                        }
                    }
                }
                if (epsCount > 0 || status == "completed" || status == "watching") {
                    if (status == "completed" && epsCount == 0) watched += imdb
                    merge(history, TraktHistoryItem(
                        imdb, "series", show.optString("title").ifBlank { imdb },
                        show.optInt("year", 0), parseTimestamp(o.optString("last_watched_at")), epsCount
                    ))
                }
            }
        }
        return TrackerSyncData(watched, history.values.sortedByDescending { it.lastWatchedAt }, watchlist)
    }

    // endregion

    // region MDBList

    fun parseMdblistWatched(rootObj: JSONObject?, rootArr: JSONArray?): TrackerSyncData {
        val watched = LinkedHashSet<String>()
        val history = LinkedHashMap<String, TraktHistoryItem>()
        fun parseList(arr: JSONArray?, defaultSeries: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val movieObj = m.optJSONObject("movie")
                val showObj = m.optJSONObject("show")
                var series = defaultSeries || showObj != null
                val mt = m.optString("mediatype").lowercase()
                if (mt in listOf("show", "series", "episode")) series = true
                val src = movieObj ?: showObj ?: m
                val imdb = extractImdb(src) ?: extractImdb(m) ?: continue
                val title = src.optString("title").ifBlank { m.optString("title").ifBlank { imdb } }
                val year = parseYear(src.opt("year"), src.opt("release_year"), m.opt("year"))
                val at = parseTimestamp(m.optString("last_watched_at").ifBlank { m.optString("watched_at") })
                var epsCount = 0
                val sn = m.optInt("season", -1)
                val en = m.optInt("episode", -1)
                if (sn >= 0 && en > 0) {
                    watched += "$imdb:$sn:$en"
                    epsCount = 1
                    series = true
                } else {
                    m.optJSONArray("seasons")?.let { seasons ->
                        for (s in 0 until seasons.length()) {
                            val sm = seasons.optJSONObject(s) ?: continue
                            val sNum = sm.optInt("number", -1)
                            val eps = sm.optJSONArray("episodes") ?: continue
                            for (e in 0 until eps.length()) {
                                val eNum = eps.optJSONObject(e)?.optInt("number", -1) ?: -1
                                if (sNum >= 0 && eNum > 0) {
                                    watched += "$imdb:$sNum:$eNum"
                                    epsCount++
                                }
                            }
                        }
                    }
                }
                if (!series || epsCount == 0) watched += imdb
                merge(history, TraktHistoryItem(imdb, if (series) "series" else "movie", title, year, at, if (series) epsCount else 1))
            }
        }
        if (rootObj != null) {
            parseList(rootObj.optJSONArray("movies"), false)
            parseList(rootObj.optJSONArray("shows"), true)
            parseList(rootObj.optJSONArray("episodes"), true)
        } else {
            parseList(rootArr, false)
        }
        return TrackerSyncData(watched, history.values.sortedByDescending { it.lastWatchedAt }, emptySet())
    }

    // endregion

    // region MediaTracker (FOSS)

    fun parseMediaTrackerItems(arr: JSONArray?, series: Boolean): Pair<TrackerSyncData, Map<String, Long>> {
        if (arr == null) return TrackerSyncData.EMPTY to emptyMap()
        val watched = LinkedHashSet<String>()
        val history = LinkedHashMap<String, TraktHistoryItem>()
        val watchlist = LinkedHashSet<String>()
        val internalIds = LinkedHashMap<String, Long>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val imdb = extractImdb(o) ?: continue
            val id = o.optLong("id", 0L)
            if (id > 0L) internalIds[imdb] = id
            if (o.optBoolean("onWatchlist", false)) watchlist += imdb
            val seen = o.optBoolean("seen", false)
            val seenEps = o.optInt("seenEpisodesCount", 0)
            val lastSeen = o.optLong("lastSeenAt", 0L)
            if (seen || seenEps > 0 || lastSeen > 0L) {
                if (!series || seen) watched += imdb
                val title = o.optString("title").ifBlank { imdb }
                val year = parseYear(o.opt("releaseDate"), o.opt("year"))
                merge(history, TraktHistoryItem(imdb, if (series) "series" else "movie", title, year, lastSeen, if (series) seenEps else 1))
            }
        }
        return TrackerSyncData(watched, history.values.sortedByDescending { it.lastWatchedAt }, watchlist) to internalIds
    }

    // endregion

    // region Watcharr (FOSS)

    fun parseWatcharrList(arr: JSONArray?): TrackerSyncData {
        if (arr == null) return TrackerSyncData.EMPTY
        val watched = LinkedHashSet<String>()
        val history = LinkedHashMap<String, TraktHistoryItem>()
        val watchlist = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val status = o.optString("status").uppercase()
            val content = o.optJSONObject("content")
            val imdb = extractImdb(content) ?: extractImdb(o) ?: continue
            val ctype = content?.optString("type").orEmpty().lowercase()
            val series = ctype in listOf("tv", "show", "series")
            if (status == "PLANNED") {
                watchlist += imdb
            } else if (status == "FINISHED" || status == "WATCHING") {
                if (status == "FINISHED") watched += imdb
                var epCount = 0
                o.optJSONArray("watchedEpisodes")?.let { weps ->
                    for (e in 0 until weps.length()) {
                        val em = weps.optJSONObject(e) ?: continue
                        val sn = em.optInt("seasonNumber", -1)
                        val en = em.optInt("episodeNumber", -1)
                        if (sn >= 0 && en > 0) {
                            watched += "$imdb:$sn:$en"
                            epCount++
                        }
                    }
                }
                val title = content?.optString("title").orEmpty().ifBlank { imdb }
                val year = parseYear(content?.opt("release_date"), content?.opt("releaseDate"), content?.opt("year"))
                val at = parseTimestamp(o.optString("updatedAt").ifBlank { o.optString("createdAt") })
                merge(history, TraktHistoryItem(imdb, if (series) "series" else "movie", title, year, at, if (series) epCount else 1))
            }
        }
        return TrackerSyncData(watched, history.values.sortedByDescending { it.lastWatchedAt }, watchlist)
    }

    // endregion

    // region Letterboxd RSS

    fun parseLetterboxdRss(xml: String?): List<LetterboxdRssEntry> {
        if (xml.isNullOrBlank()) return emptyList()
        val out = ArrayList<LetterboxdRssEntry>()
        for (m in XML_ITEM_RE.scan(xml)) {
            val block = m.groupValues[1]
            val rawTitle = LB_TITLE_RE.find(block)?.groupValues?.get(1) ?: continue
            val title = rawTitle.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").trim()
            if (title.isEmpty()) continue
            val year = LB_YEAR_RE.find(block)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val at = LB_DATE_RE.find(block)?.groupValues?.get(1)?.let { parseDateYmd(it) } ?: 0L
            out += LetterboxdRssEntry(title, year, at)
        }
        return out
    }

    // endregion

    // region Webhooks (Ryot Sink, Yamtrack, Custom Webhook)

    fun jellyfinWebhookPayload(action: String, ref: MediaRef, progress: Double): JSONObject {
        val notif = when (action) {
            "start" -> "PlaybackStart"
            "pause" -> "PlaybackProgress"
            else -> "PlaybackStop"
        }
        val completed = action == "stop" && progress >= 80.0
        val totalTicks = 3600L * 10_000_000L
        val posTicks = Math.round(totalTicks * (progress.coerceIn(0.0, 100.0) / 100.0))
        return JSONObject().apply {
            put("NotificationType", notif)
            put("ItemType", if (ref.isEpisode) "Episode" else "Movie")
            put("Name", ref.title.ifBlank { ref.imdb })
            if (ref.isEpisode) {
                put("SeriesName", ref.title.ifBlank { ref.imdb })
                ref.season?.let { put("SeasonNumber", it) }
                ref.episode?.let { put("EpisodeNumber", it) }
            }
            put("Provider_imdb", ref.imdb)
            put("PlayedToCompletion", completed)
            put("PlaybackPositionTicks", posTicks)
            put("RunTimeTicks", totalTicks)
            put("ClientName", "CosmiStream")
            put("DeviceName", "CosmiStream Android")
        }
    }

    fun genericJsonPayload(action: String, ref: MediaRef, progress: Double, version: String): JSONObject =
        JSONObject().apply {
            put("event", action)
            put("mediaType", if (ref.isEpisode) "episode" else "movie")
            put("imdbId", ref.imdb)
            put("title", ref.title.ifBlank { ref.imdb })
            if (ref.isEpisode) {
                ref.season?.let { put("season", it) }
                ref.episode?.let { put("episode", it) }
            }
            put("progress", Math.round(progress.coerceIn(0.0, 100.0) * 100.0) / 100.0)
            put("watched", action == "stop" && progress >= 80.0)
            put("timestamp", Instant.now().toString())
            put("client", "CosmiStream/$version")
        }

    // endregion
}
