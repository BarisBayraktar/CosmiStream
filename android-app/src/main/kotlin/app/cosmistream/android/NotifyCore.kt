package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * Pure (Android-free apart from org.json) logic for release notifications: the follow set, the notifier
 * device payload, push payload parsing, notification texts, details deep links and the local release check.
 * Covered by NotifyCoreTest on the JVM.
 */

/** A followed title. [fromLibrary] marks series followed automatically because they are in the Library. */
internal data class Follow(
    val id: String,
    /** "series" or "movie". */
    val type: String,
    val title: String,
    val poster: String? = null,
    val fromLibrary: Boolean = false
)

internal object FollowSet {
    private val IMDB_ID = Regex("""tt\d{1,12}""")

    /** Cinemeta (and the notifier) only know titles by IMDb id. */
    fun isValidId(id: String?): Boolean = id != null && IMDB_ID.matches(id)

    fun isValidType(type: String?): Boolean = type == "series" || type == "movie"

    /** Explicit follows as stored in prefs (`[{"id","type","title","poster"}]`); invalid entries are dropped. */
    fun parseExplicit(json: String?): List<Follow> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Follow>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val type = o.optString("type")
            if (!isValidId(id) || !isValidType(type) || !seen.add(id)) continue
            out += Follow(id, type, o.optString("title").ifBlank { id }, httpUrl(o.optString("poster")))
        }
        return out
    }

    fun encodeExplicit(follows: List<Follow>): String {
        val arr = JSONArray()
        for (f in follows) {
            arr.put(JSONObject().apply {
                put("id", f.id)
                put("type", f.type)
                put("title", f.title)
                f.poster?.let { put("poster", it) }
            })
        }
        return arr.toString()
    }

    /**
     * Series among [libraryIds], typed and titled from the activity's `item_cache` JSON (`{id: {type, name,
     * poster}}`). Entries whose type isn't cached yet are skipped (they're picked up once Details loads them).
     */
    fun librarySeries(libraryIds: Set<String>, itemCacheJson: String?): List<Follow> {
        if (libraryIds.isEmpty() || itemCacheJson.isNullOrBlank()) return emptyList()
        val cache = runCatching { JSONObject(itemCacheJson) }.getOrNull() ?: return emptyList()
        return libraryIds.filter { isValidId(it) }.sorted().mapNotNull { id ->
            val o = cache.optJSONObject(id) ?: return@mapNotNull null
            if (o.optString("type") != "series") return@mapNotNull null
            Follow(id, "series", o.optString("name").ifBlank { id }, httpUrl(o.optString("poster")), fromLibrary = true)
        }
    }

    /** Library series (minus [muted]) followed by explicit follows not already covered; one entry per id. */
    fun effective(explicit: List<Follow>, library: List<Follow>, muted: Set<String>): List<Follow> {
        val out = LinkedHashMap<String, Follow>()
        for (f in library) if (f.id !in muted) out[f.id] = f
        for (f in explicit) if (f.id !in out) out[f.id] = f
        return out.values.toList()
    }

    /** Body of `PUT /v1/devices/{deviceId}`. */
    fun devicePayload(endpoint: String, p256dh: String, auth: String, follows: List<Follow>, lang: String): JSONObject =
        JSONObject().apply {
            put("endpoint", endpoint)
            put("p256dh", p256dh)
            put("auth", auth)
            put("follows", JSONArray().apply {
                for (f in follows) put(JSONObject().apply {
                    put("id", f.id)
                    put("type", f.type)
                    put("title", f.title)
                })
            })
            put("lang", lang)
        }

    private fun httpUrl(s: String?): String? = s?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
}

internal object NotifierConfig {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

    /** Stable random device id: 32 characters of [A-Za-z0-9]. */
    fun newDeviceId(random: SecureRandom = SecureRandom()): String =
        String(CharArray(32) { ALPHABET[random.nextInt(ALPHABET.length)] })

    fun isValidDeviceId(id: String?): Boolean = id != null && id.length == 32 && id.all { it in ALPHABET }

    private const val KEY_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /** Per-install device key: 32 random bytes as unpadded base64url (43 characters). */
    fun newDeviceKey(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64Compat.encodeUrlNoPad(bytes)
    }

    fun isValidDeviceKey(key: String?): Boolean = key != null && key.length == 43 && key.all { it in KEY_ALPHABET }

    /**
     * True for a plain http:// notifier on a public host (the access token and follows would travel unencrypted).
     * Loopback, private (RFC 1918 / ULA), link-local, `.local` / `.lan` / `.home.arpa` and single-label hosts count as LAN.
     */
    fun isInsecurePublicHttp(server: String): Boolean {
        val uri = runCatching { URI(server) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        val host = uri.host?.lowercase()?.trim('[', ']') ?: return false
        return !isLanHost(host)
    }

    fun isLanHost(hostRaw: String): Boolean {
        val host = hostRaw.lowercase().trim('[', ']')
        if (host.isEmpty()) return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".lan") ||
            host.endsWith(".home.arpa") || host.endsWith(".internal")) return true
        val v4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").find(host)
        if (v4 != null) {
            val o = v4.groupValues.drop(1).map { it.toIntOrNull() ?: 999 }
            if (o.any { it > 255 }) return false
            return o[0] == 10 || o[0] == 127 || (o[0] == 172 && o[1] in 16..31) || (o[0] == 192 && o[1] == 168) ||
                (o[0] == 169 && o[1] == 254) || (o[0] == 100 && o[1] in 64..127)
        }
        if (':' in host) {
            return host == "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")
        }
        // Single-label names ("nas", "raspberrypi") only resolve on the local network.
        // Not numbers: "134744072" is a way to write a public address.
        return '.' !in host && !Regex("\\d+|0x[0-9a-f]+").matches(host)
    }

    /**
     * Normalises a user-entered notifier address: trims, adds https:// when no scheme is given, drops a trailing
     * slash. Returns null for anything that isn't a plain http(s) URL with a host.
     */
    fun normalizeServer(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "https://$s"
        val uri = runCatching { URI(s) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank() || uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return null
        return s.trimEnd('/')
    }
}

/** A decrypted push message from the notifier (`v` 1). */
internal data class PushPayload(
    /** "episode", "movie", "upcoming" or "test". */
    val kind: String,
    val id: String,
    val type: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val count: Int? = null,
    val released: String? = null,
    val poster: String? = null
) {
    companion object {
        const val EPISODE = "episode"
        const val MOVIE = "movie"
        const val UPCOMING = "upcoming"
        const val TEST = "test"
        private val KINDS = setOf(EPISODE, MOVIE, UPCOMING, TEST)

        /** Parses and validates a payload; null for anything malformed or of an unknown kind / newer version. */
        fun parse(content: ByteArray): PushPayload? = parse(String(content, Charsets.UTF_8))

        fun parse(json: String): PushPayload? {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
            if (o.optInt("v", 1) != 1) return null
            fun str(key: String): String? = if (!o.has(key) || o.isNull(key)) null else o.optString(key).trim().take(200).ifEmpty { null }
            fun posInt(key: String): Int? = if (o.has(key) && !o.isNull(key)) o.optInt(key, -1).takeIf { it >= 0 } else null
            val kind = str("kind")
            if (kind !in KINDS) return null
            val title = str("title").orEmpty()
            if (kind == TEST) return PushPayload(TEST, "", "", title, poster = posterUrl(str("poster")))
            val id = str("id")
            val type = str("type") ?: if (kind == EPISODE) "series" else "movie"
            if (id == null || !FollowSet.isValidId(id) || !FollowSet.isValidType(type) || title.isEmpty()) return null
            return PushPayload(
                kind = kind!!,
                id = id,
                type = type,
                title = title,
                season = posInt("season"),
                episode = posInt("episode"),
                episodeTitle = str("episodeTitle"),
                count = posInt("count"),
                released = str("released"),
                poster = posterUrl(str("poster"))
            )
        }

        /** Only https artwork is downloaded for notifications. */
        private fun posterUrl(s: String?): String? = s?.trim()?.takeIf { it.startsWith("https://") }
    }
}

/** What a notification shows; [channel] is one of [ReleaseTexts.CHANNEL_EPISODES] etc. */
internal data class NotificationText(
    val title: String,
    val text: String,
    val channel: String,
    /** Notifications of one show are grouped under this key. */
    val group: String,
    /** Stable key per notification (re-posting the same event replaces it). */
    val key: String
)

internal object ReleaseTexts {
    const val CHANNEL_EPISODES = "episodes"
    const val CHANNEL_MOVIES = "movies"
    const val CHANNEL_TEST = "test"

    fun of(p: PushPayload, now: Instant, zone: ZoneId, locale: Locale = Locale.getDefault()): NotificationText {
        val group = "show:" + p.id
        return when (p.kind) {
            PushPayload.EPISODE -> {
                val code = if (p.season != null && p.episode != null) "S${p.season}E${p.episode}" else null
                val many = (p.count ?: 1) > 1
                val title = if (many) AppI18n.fill("{0} new episodes: {1}", p.count ?: 0, p.title) else AppI18n.fill("New episode: {0}", p.title)
                val detail = listOfNotNull(code, p.episodeTitle).joinToString(" · ")
                val text = when {
                    many && detail.isNotEmpty() -> AppI18n.fill("Latest: {0}", detail)
                    detail.isNotEmpty() -> detail
                    else -> AppI18n.t("A new episode is out")
                }
                NotificationText(title, text, CHANNEL_EPISODES, group, "ep:${p.id}:${p.season ?: 0}:${p.episode ?: 0}")
            }
            PushPayload.MOVIE -> {
                val date = parseInstant(p.released)
                val text = if (date != null) AppI18n.fill("Released {0}", formatDate(date, zone, locale)) else AppI18n.t("Now released")
                NotificationText(AppI18n.fill("Out now: {0}", p.title), text, CHANNEL_MOVIES, group, "movie:${p.id}")
            }
            PushPayload.UPCOMING -> {
                val date = parseInstant(p.released)
                val days = date?.let { ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), it.atZone(zone).toLocalDate()) }
                val title = when {
                    days == null -> AppI18n.fill("Coming soon: {0}", p.title)
                    days <= 0L -> AppI18n.fill("Out today: {0}", p.title)
                    days == 1L -> AppI18n.fill("Tomorrow: {0}", p.title)
                    else -> AppI18n.fill("Coming {0}: {1}", formatDate(date, zone, locale), p.title)
                }
                val text = if (date != null) AppI18n.fill("Releases {0}", formatDate(date, zone, locale)) else AppI18n.t("Release coming up")
                NotificationText(title, text, CHANNEL_MOVIES, group, "upcoming:${p.id}")
            }
            else -> NotificationText(
                p.title.ifBlank { AppI18n.t("CosmiStream test notification") },
                AppI18n.t("Release notifications are working."),
                CHANNEL_TEST, "test", "test"
            )
        }
    }

    private fun formatDate(i: Instant, zone: ZoneId, locale: Locale): String =
        DateTimeFormatter.ofPattern(when (locale.language) {
            "ja", "zh" -> "M月d日 (EEE)"
            "ko" -> "M월 d일 (EEE)"
            else -> "EEE, d MMM"
        }, locale).format(i.atZone(zone))

    /** ISO instant ("2024-03-01T00:00:00.000Z") or plain date ("2024-03-01", taken as UTC midnight). */
    fun parseInstant(s: String?): Instant? {
        val v = s?.trim().orEmpty()
        if (v.isEmpty()) return null
        return runCatching { Instant.parse(v) }.getOrNull()
            ?: runCatching { LocalDate.parse(v.take(10)).atStartOfDay(ZoneOffset.UTC).toInstant() }.getOrNull()
    }
}

/** `cosmistream://details/{type}/{id}?season=&episode=` */
internal data class DetailsLink(val type: String, val id: String, val season: Int? = null, val episode: Int? = null) {
    fun toUri(): String = buildString {
        append("cosmistream://details/").append(type).append('/')
            // An add-on's ids ("kitsu:1", "tmdb:5", a channel's own) may hold characters a path can't.
            .append(URLEncoder.encode(id, "UTF-8").replace("+", "%20").replace("%3A", ":"))
        if (season != null && episode != null) append("?season=").append(season).append("&episode=").append(episode)
    }

    companion object {
        private val LINK_TYPES = setOf("movie", "series", "tv", "channel", "anime")
        /** "kitsu:12", "tmdb:5:1:2": a prefix and plain parts. */
        private val ADDON_ID = Regex("^[A-Za-z0-9_.-]+(:[A-Za-z0-9_.-]+)+$")

        /** A title in a `stremio://` link; [type] is null when the link only names an id. */
        data class Title(val id: String, val type: String?, val season: Int?, val episode: Int?)

        private val STREMIO_ID = Regex("\\b(tt\\d{5,10})\\b")
        private val STREMIO_TYPE = Regex("/(movie|series)/tt\\d")
        private val STREMIO_EPISODE = Regex("\\btt\\d{5,10}(?::|%3A)(\\d{1,4})(?::|%3A)(\\d{1,5})(?!\\d)", RegexOption.IGNORE_CASE)

        /** `stremio:///detail/series/tt0903747/tt0903747:1:2`; the type and the episode are optional. */
        fun parseStremio(raw: String): Title? {
            val id = STREMIO_ID.find(raw)?.groupValues?.get(1) ?: return null
            val ep = STREMIO_EPISODE.find(raw)?.groupValues
            val type = if (ep != null) "series" else STREMIO_TYPE.find(raw)?.groupValues?.get(1)
            return Title(id, type, ep?.get(1)?.toIntOrNull(), ep?.get(2)?.toIntOrNull())
        }

        fun parse(uri: String?): DetailsLink? {
            if (uri == null || uri.length > 512) return null
            val u = runCatching { URI(uri) }.getOrNull() ?: return null
            if (!u.scheme.equals("cosmistream", ignoreCase = true) || !u.host.equals("details", ignoreCase = true)) return null
            val parts = u.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
            if (parts.size != 2) return null
            val type = parts[0]
            val id = runCatching { URLDecoder.decode(parts[1].replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
            // IMDb ids as before; other ids come from add-ons, so they only have to be printable and short.
            if (type !in LINK_TYPES || id.length > 200 || id.any { it.isISOControl() }) return null
            // Channels have ids of their own, never IMDb's.
            val fits = if (type == "tv" || type == "channel") !FollowSet.isValidId(id) else FollowSet.isValidId(id) || ADDON_ID.matches(id)
            if (!fits) return null
            val query = u.rawQuery.orEmpty().split('&').mapNotNull { kv ->
                val i = kv.indexOf('=')
                if (i <= 0) null else kv.substring(0, i) to URLDecoder.decode(kv.substring(i + 1), "UTF-8")
            }.toMap()
            val season = query["season"]?.toIntOrNull()?.takeIf { it in 0..9999 }
            val episode = query["episode"]?.toIntOrNull()?.takeIf { it in 0..99999 }
            return if (type == "series" && season != null && episode != null) DetailsLink(type, id, season, episode)
            else DetailsLink(type, id)
        }
    }
}

/** Released date and episode list of a followed title, as the local check needs them (from Cinemeta meta). */
internal data class ReleaseInfo(
    /** Movie release instant (ISO), if known. */
    val released: String?,
    val episodes: List<CinemetaVideo>
)

/**
 * The local fallback's release rules (same idea as the notifier):
 * - Series: the first check only records a baseline (latest already-released episode). Later checks notify about
 *   episodes released after it, if they came out within [RECENT_DAYS] (older backfills are skipped silently).
 *   Several new episodes of one show become one notification with a count.
 * - Movies: "upcoming" once when the release is less than [UPCOMING_HOURS] away, "movie" once when it is out
 *   (within [RECENT_DAYS]). A movie already out when first checked never notifies.
 */
internal object LocalReleaseCheck {
    const val RECENT_DAYS = 14L
    const val UPCOMING_HOURS = 36L
    private const val MAX_SENT = 2000

    /** [marks]: per series id, epoch ms of the latest released episode seen. [sent]: one-shot keys ("tt1:upcoming"). */
    data class State(val baselined: Set<String> = emptySet(), val marks: Map<String, Long> = emptyMap(), val sent: Set<String> = emptySet()) {
        fun toJson(): String = JSONObject().apply {
            put("baselined", JSONArray(baselined.sorted()))
            put("marks", JSONObject().apply { for ((k, v) in marks) put(k, v) })
            put("sent", JSONArray(sent.toList().takeLast(MAX_SENT)))
        }.toString()

        /** Drops state of titles no longer followed. */
        fun retain(ids: Set<String>): State = State(
            baselined.filterTo(HashSet()) { it in ids },
            marks.filterKeys { it in ids },
            sent.filterTo(LinkedHashSet()) { it.substringBefore(':') in ids }
        )

        companion object {
            fun parse(json: String?): State {
                val o = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return State()
                val b = o.optJSONArray("baselined")
                val s = o.optJSONArray("sent")
                val m = o.optJSONObject("marks")
                return State(
                    (0 until (b?.length() ?: 0)).mapTo(HashSet()) { b!!.optString(it) },
                    buildMap { m?.keys()?.forEach { k -> put(k, m.optLong(k)) } },
                    (0 until (s?.length() ?: 0)).mapTo(LinkedHashSet()) { s!!.optString(it) }
                )
            }
        }
    }

    fun check(follow: Follow, info: ReleaseInfo, state: State, now: Instant): Pair<List<PushPayload>, State> =
        if (follow.type == "series") checkSeries(follow, info, state, now) else checkMovie(follow, info, state, now)

    private fun checkSeries(f: Follow, info: ReleaseInfo, state: State, now: Instant): Pair<List<PushPayload>, State> {
        val released = info.episodes.mapNotNull { ep ->
            val at = ReleaseTexts.parseInstant(ep.released) ?: return@mapNotNull null
            if (ep.season <= 0 || at.isAfter(now)) null else ep to at
        }
        val latest = released.maxOfOrNull { it.second.toEpochMilli() } ?: 0L
        if (f.id !in state.baselined) {
            return emptyList<PushPayload>() to state.copy(baselined = state.baselined + f.id, marks = state.marks + (f.id to latest))
        }
        val mark = state.marks[f.id] ?: 0L
        val cutoff = now.minus(Duration.ofDays(RECENT_DAYS))
        val fresh = released.filter { (_, at) -> at.toEpochMilli() > mark && !at.isBefore(cutoff) }
            .sortedWith(compareBy({ it.first.season }, { it.first.episode }))
        val newState = state.copy(marks = state.marks + (f.id to maxOf(mark, latest)))
        if (fresh.isEmpty()) return emptyList<PushPayload>() to newState
        val (last, lastAt) = fresh.last()
        val payload = PushPayload(
            kind = PushPayload.EPISODE, id = f.id, type = "series", title = f.title,
            season = last.season, episode = last.episode,
            episodeTitle = last.title.takeUnless { it.isBlank() || it == "Episode ${last.episode}" },
            count = fresh.size.takeIf { it > 1 }, released = lastAt.toString(), poster = f.poster?.takeIf { it.startsWith("https://") }
        )
        return listOf(payload) to newState
    }

    private fun checkMovie(f: Follow, info: ReleaseInfo, state: State, now: Instant): Pair<List<PushPayload>, State> {
        val at = ReleaseTexts.parseInstant(info.released)
        val upKey = "${f.id}:upcoming"
        val outKey = "${f.id}:out"
        var sent = state.sent
        var baselined = state.baselined
        if (f.id !in baselined) {
            baselined = baselined + f.id
            // Already out when first seen: nothing to announce, ever.
            if (at != null && !at.isAfter(now)) sent = sent + upKey + outKey
        }
        val events = ArrayList<PushPayload>()
        val poster = f.poster?.takeIf { it.startsWith("https://") }
        if (at != null) {
            if (at.isAfter(now)) {
                if (upKey !in sent && Duration.between(now, at) <= Duration.ofHours(UPCOMING_HOURS)) {
                    events += PushPayload(PushPayload.UPCOMING, f.id, "movie", f.title, released = at.toString(), poster = poster)
                    sent = sent + upKey
                }
            } else if (outKey !in sent) {
                if (!at.isBefore(now.minus(Duration.ofDays(RECENT_DAYS)))) {
                    events += PushPayload(PushPayload.MOVIE, f.id, "movie", f.title, released = at.toString(), poster = poster)
                }
                sent = sent + upKey + outKey
            }
        }
        return events to state.copy(baselined = baselined, sent = sent)
    }
}
