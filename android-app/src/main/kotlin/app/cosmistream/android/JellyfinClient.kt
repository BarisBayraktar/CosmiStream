package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** A signed-in Jellyfin user. [server] is normalised ("http://host:8096", no trailing slash). */
internal data class JellyfinSession(
    val server: String,
    val userId: String,
    val token: String,
    val userName: String,
    val serverName: String
)

/** GET /System/Info/Public. */
internal data class JellyfinServerInfo(val id: String, val name: String, val version: String)

/** `UserData` of an item for the signed-in user. */
internal data class JfUserData(
    val played: Boolean,
    val positionTicks: Long,
    val playedPercentage: Double,
    /** Series / seasons: episodes left to watch; -1 when unknown. */
    val unplayedCount: Int
) {
    val positionMs: Long get() = positionTicks / JellyfinClient.TICKS_PER_MS

    companion object {
        val EMPTY = JfUserData(played = false, positionTicks = 0L, playedPercentage = 0.0, unplayedCount = -1)
    }
}

/** A subtitle, audio or video stream of a media source. */
internal data class JfStream(
    val index: Int,
    /** "Video" / "Audio" / "Subtitle". */
    val type: String,
    val codec: String,
    val language: String?,
    val title: String?,
    val isExternal: Boolean,
    val isForced: Boolean,
    val isDefault: Boolean,
    /** Server-relative delivery URL (only set when the server provides one). */
    val deliveryUrl: String?
)

internal data class JfMediaSource(
    val id: String,
    val container: String,
    val name: String,
    val streams: List<JfStream>
)

/** A Jellyfin BaseItemDto, reduced to what the app shows. */
internal data class JfItem(
    val id: String,
    val name: String,
    /** "Movie", "Series", "Season", "Episode", "CollectionFolder", "BoxSet", … */
    val type: String,
    val overview: String = "",
    val year: Int = 0,
    val communityRating: Double = 0.0,
    val officialRating: String = "",
    val runTimeTicks: Long = 0L,
    val genres: List<String> = emptyList(),
    val premiereDate: String? = null,
    /** Views: "movies", "tvshows", "music", …; empty otherwise. */
    val collectionType: String = "",
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonName: String? = null,
    /** Episode number (or season number for seasons). */
    val indexNumber: Int = -1,
    /** Season number of an episode. */
    val parentIndexNumber: Int = -1,
    val primaryTag: String? = null,
    val thumbTag: String? = null,
    val backdropTags: List<String> = emptyList(),
    val seriesPrimaryTag: String? = null,
    val parentBackdropItemId: String? = null,
    val parentBackdropTags: List<String> = emptyList(),
    val parentThumbItemId: String? = null,
    val parentThumbTag: String? = null,
    val userData: JfUserData = JfUserData.EMPTY,
    val mediaSources: List<JfMediaSource> = emptyList(),
    val childCount: Int = -1
) {
    val isSeries: Boolean get() = type == "Series"
    val isEpisode: Boolean get() = type == "Episode"
    val isMovie: Boolean get() = type == "Movie"
    val isFolder: Boolean get() = type == "Folder" || type == "CollectionFolder" || type == "BoxSet" || type == "UserView"
    /** Movies, episodes, videos: things that play directly. */
    val isPlayable: Boolean get() = type == "Movie" || type == "Episode" || type == "Video" || type == "MusicVideo" || type == "Trailer"
    val runtimeMs: Long get() = runTimeTicks / JellyfinClient.TICKS_PER_MS
}

/** A page of a library listing. */
internal data class JfPage(val items: List<JfItem>, val total: Int, val start: Int)

/** Data for direct play: chosen media source and the server's play session id (may be null). */
internal data class JfPlaybackInfo(val source: JfMediaSource?, val playSessionId: String?)

/** A user-facing failure (message is safe to show; never contains the token or password). */
internal class JellyfinException(message: String, val unauthorized: Boolean = false, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * Minimal Jellyfin REST client over HttpURLConnection + org.json, usable on Android (and plain JVM for tests).
 * Every call does blocking network IO: call it off the main thread only. Thread-safe (immutable).
 *
 * Authentication follows Jellyfin's scheme: `Authorization: MediaBrowser Client="…", Device="…", DeviceId="…",
 * Version="…"[, Token="…"]`, plus the legacy `X-Emby-Token` header for older servers.
 */
internal class JellyfinClient(
    clientName: String,
    deviceName: String,
    deviceId: String,
    version: String,
    private val userAgent: String,
    /** Null until signed in. */
    val session: JellyfinSession? = null
) {
    private val client = quoteParam(clientName)
    private val device = quoteParam(deviceName)
    private val deviceIdParam = quoteParam(deviceId)
    private val versionParam = quoteParam(version)

    fun withSession(s: JellyfinSession?): JellyfinClient =
        JellyfinClient(client, device, deviceIdParam, versionParam, userAgent, s)

    private fun authHeader(token: String?): String {
        val base = "MediaBrowser Client=\"$client\", Device=\"$device\", DeviceId=\"$deviceIdParam\", Version=\"$versionParam\""
        return if (token.isNullOrEmpty()) base else "$base, Token=\"${quoteParam(token)}\""
    }

    private fun requireSession(): JellyfinSession = session ?: throw JellyfinException("Not signed in to Jellyfin", unauthorized = true)

    // region connect

    /** GET /System/Info/Public (no auth). Throws [JellyfinException] when [server] isn't a reachable Jellyfin server. */
    fun publicInfo(server: String): JellyfinServerInfo {
        val base = normalizeServer(server)
        val body = request("GET", "$base/System/Info/Public", null, token = null, authCall = false)
        val o = try { JSONObject(body) } catch (e: JSONException) { throw notJellyfin(e) }
        val id = str(o, "Id")
        val product = str(o, "ProductName")
        if (id.isEmpty() || (product.isNotEmpty() && !product.contains("Jellyfin", ignoreCase = true) && !product.contains("Emby", ignoreCase = true))) {
            throw notJellyfin(null)
        }
        return JellyfinServerInfo(id, str(o, "ServerName").ifEmpty { base.substringAfter("://") }, str(o, "Version"))
    }

    /** POST /Users/AuthenticateByName. Returns a session; the password is never stored or logged. */
    fun authenticate(server: String, userName: String, password: String, serverName: String): JellyfinSession {
        val base = normalizeServer(server)
        val payload = JSONObject().put("Username", userName).put("Pw", password).toString()
        val body = request("POST", "$base/Users/AuthenticateByName", payload, token = null, authCall = true)
        val o = try { JSONObject(body) } catch (e: JSONException) { throw notJellyfin(e) }
        val token = str(o, "AccessToken")
        val user = o.optJSONObject("User")
        val userId = user?.let { str(it, "Id") }.orEmpty()
        if (token.isEmpty() || userId.isEmpty()) throw notJellyfin(null)
        return JellyfinSession(base, userId, token, user?.let { str(it, "Name") }.orEmpty().ifEmpty { userName }, serverName)
    }

    // endregion

    // region browse

    fun views(): List<JfItem> {
        val s = requireSession()
        return parseItems(getJson("/Users/${enc(s.userId)}/Views"))
    }

    fun resume(limit: Int = 20): List<JfItem> {
        val s = requireSession()
        return parseItems(getJson("/Users/${enc(s.userId)}/Items/Resume?Limit=$limit&MediaTypes=Video&Fields=$LIST_FIELDS&EnableImageTypes=Primary,Backdrop,Thumb"))
    }

    /** GET /Shows/NextUp, optionally for one series. */
    fun nextUp(limit: Int = 20, seriesId: String? = null): List<JfItem> {
        val s = requireSession()
        val series = if (seriesId != null) "&SeriesId=${enc(seriesId)}" else ""
        return parseItems(getJson("/Shows/NextUp?UserId=${enc(s.userId)}&Limit=$limit$series&Fields=$LIST_FIELDS&EnableImageTypes=Primary,Backdrop,Thumb"))
    }

    /** POST /Sessions/Logout: revokes this device's access token on the server (best effort). */
    fun logout() = post("/Sessions/Logout", JSONObject())

    /** GET /Users/{uid}/Items/Latest (answers a bare JSON array). */
    fun latest(parentId: String, limit: Int = 20): List<JfItem> {
        val s = requireSession()
        val body = get("/Users/${enc(s.userId)}/Items/Latest?ParentId=${enc(parentId)}&Limit=$limit&Fields=$LIST_FIELDS&EnableImageTypes=Primary,Backdrop,Thumb")
        val arr = try { JSONArray(body) } catch (e: JSONException) { throw unexpected(e) }
        return parseArray(arr)
    }

    /** One page of a library's movies and series, sorted by name. */
    fun libraryItems(parentId: String, start: Int, limit: Int): JfPage {
        val s = requireSession()
        val o = getJson("/Users/${enc(s.userId)}/Items?ParentId=${enc(parentId)}&Recursive=true&IncludeItemTypes=Movie,Series" +
            "&SortBy=SortName&SortOrder=Ascending&StartIndex=$start&Limit=$limit&Fields=$LIST_FIELDS&EnableTotalRecordCount=true")
        val items = parseItems(o)
        return JfPage(items, o.optInt("TotalRecordCount", start + items.size), start)
    }

    fun item(id: String): JfItem {
        val s = requireSession()
        val o = getJson("/Users/${enc(s.userId)}/Items/${enc(id)}?Fields=$DETAIL_FIELDS")
        return parseItem(o) ?: throw unexpected(null)
    }

    fun seasons(seriesId: String): List<JfItem> {
        val s = requireSession()
        return parseItems(getJson("/Shows/${enc(seriesId)}/Seasons?UserId=${enc(s.userId)}&Fields=$LIST_FIELDS"))
    }

    fun episodes(seriesId: String, seasonId: String): List<JfItem> {
        val s = requireSession()
        return parseItems(getJson("/Shows/${enc(seriesId)}/Episodes?SeasonId=${enc(seasonId)}&UserId=${enc(s.userId)}&Fields=$LIST_FIELDS"))
    }

    /**
     * Media sources (with streams) and a play session id. Uses GET /Items/{id}/PlaybackInfo; falls back to the
     * item's own MediaSources when the server refuses that call.
     */
    fun playbackInfo(itemId: String, mediaSourceId: String? = null): JfPlaybackInfo {
        val s = requireSession()
        val (sources, session) = try {
            val o = getJson("/Items/${enc(itemId)}/PlaybackInfo?UserId=${enc(s.userId)}")
            parseSources(o.optJSONArray("MediaSources")) to str(o, "PlaySessionId").ifEmpty { null }
        } catch (e: JellyfinException) {
            if (e.unauthorized) throw e
            item(itemId).mediaSources to null
        }
        val source = sources.firstOrNull { it.id == mediaSourceId } ?: sources.firstOrNull()
        return JfPlaybackInfo(source, session)
    }

    // endregion

    // region playback

    /** Direct-play URL (no credentials in it: pass [mpvHeaders] with the request). */
    fun streamUrl(itemId: String, mediaSourceId: String, playSessionId: String?): String {
        val s = requireSession()
        val sb = StringBuilder(s.server).append("/Videos/").append(enc(itemId)).append("/stream?static=true&mediaSourceId=").append(enc(mediaSourceId))
        if (!playSessionId.isNullOrEmpty()) sb.append("&PlaySessionId=").append(enc(playSessionId))
        return sb.toString()
    }

    /** External subtitle URL for [stream] of [source]. */
    fun subtitleUrl(itemId: String, source: JfMediaSource, stream: JfStream): String {
        val s = requireSession()
        val delivery = stream.deliveryUrl
        if (!delivery.isNullOrEmpty() && delivery.startsWith("/") && !delivery.contains("api_key", ignoreCase = true)) return s.server + delivery
        return "${s.server}/Videos/${enc(itemId)}/${enc(source.id)}/Subtitles/${stream.index}/Stream.${subtitleFormat(stream.codec)}"
    }

    /**
     * HTTP header lines for mpv's `http-header-fields` (comma-separated list, so values must not contain commas):
     * the legacy token header plus a token-only MediaBrowser Authorization header.
     */
    fun mpvHeaders(): List<String> {
        val t = quoteParam(requireSession().token)
        return listOf("X-Emby-Token: $t", "Authorization: MediaBrowser Token=\"$t\"")
    }

    fun reportStart(itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long, paused: Boolean) =
        post("/Sessions/Playing", playState(itemId, mediaSourceId, playSessionId, positionMs, paused, null))

    fun reportProgress(itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long, paused: Boolean, event: String) =
        post("/Sessions/Playing/Progress", playState(itemId, mediaSourceId, playSessionId, positionMs, paused, event))

    fun reportStopped(itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long) {
        val o = JSONObject()
            .put("ItemId", itemId)
            .put("MediaSourceId", mediaSourceId)
            .put("PositionTicks", positionMs.coerceAtLeast(0L) * TICKS_PER_MS)
        if (!playSessionId.isNullOrEmpty()) o.put("PlaySessionId", playSessionId)
        post("/Sessions/Playing/Stopped", o)
    }

    private fun playState(itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long, paused: Boolean, event: String?): JSONObject {
        val o = JSONObject()
            .put("ItemId", itemId)
            .put("MediaSourceId", mediaSourceId)
            .put("PositionTicks", positionMs.coerceAtLeast(0L) * TICKS_PER_MS)
            .put("IsPaused", paused)
            .put("IsMuted", false)
            .put("CanSeek", true)
            .put("PlayMethod", "DirectPlay")
        if (!playSessionId.isNullOrEmpty()) o.put("PlaySessionId", playSessionId)
        if (event != null) o.put("EventName", event)
        return o
    }

    // endregion

    // region images

    /**
     * `{server}/Items/{id}/Images/{type}?fillWidth=..&quality=90[&tag=..]`. Jellyfin serves images without
     * authentication, so no token is added (keeps it out of image caches and logs).
     */
    fun imageUrl(itemId: String, type: String, tag: String?, fillWidth: Int, index: Int? = null): String {
        val s = requireSession()
        val sb = StringBuilder(s.server).append("/Items/").append(enc(itemId)).append("/Images/").append(type)
        if (index != null) sb.append('/').append(index)
        sb.append("?fillWidth=").append(fillWidth).append("&quality=90")
        if (!tag.isNullOrEmpty()) sb.append("&tag=").append(enc(tag))
        return sb.toString()
    }

    /** Portrait poster: the item's Primary image, or the series poster for episodes / seasons. */
    fun posterUrl(item: JfItem, fillWidth: Int = 400): String? = when {
        (item.isEpisode || item.type == "Season") && item.seriesId != null && item.seriesPrimaryTag != null ->
            imageUrl(item.seriesId, "Primary", item.seriesPrimaryTag, fillWidth)
        item.primaryTag != null -> imageUrl(item.id, "Primary", item.primaryTag, fillWidth)
        item.seriesId != null && item.seriesPrimaryTag != null -> imageUrl(item.seriesId, "Primary", item.seriesPrimaryTag, fillWidth)
        else -> null
    }

    /** Wide (16:9) art: episode still, then thumbs and backdrops of the item or its series. */
    fun wideUrl(item: JfItem, fillWidth: Int = 800): String? = when {
        item.isEpisode && item.primaryTag != null -> imageUrl(item.id, "Primary", item.primaryTag, fillWidth)
        item.thumbTag != null -> imageUrl(item.id, "Thumb", item.thumbTag, fillWidth)
        item.backdropTags.isNotEmpty() -> imageUrl(item.id, "Backdrop", item.backdropTags.first(), fillWidth, 0)
        item.parentThumbItemId != null && item.parentThumbTag != null -> imageUrl(item.parentThumbItemId, "Thumb", item.parentThumbTag, fillWidth)
        item.parentBackdropItemId != null && item.parentBackdropTags.isNotEmpty() ->
            imageUrl(item.parentBackdropItemId, "Backdrop", item.parentBackdropTags.first(), fillWidth, 0)
        else -> null
    }

    /** Hero backdrop: own backdrop, then the parent's (series) backdrop, then the primary image. */
    fun backdropUrl(item: JfItem, fillWidth: Int = 1600): String? = when {
        item.backdropTags.isNotEmpty() -> imageUrl(item.id, "Backdrop", item.backdropTags.first(), fillWidth, 0)
        item.parentBackdropItemId != null && item.parentBackdropTags.isNotEmpty() ->
            imageUrl(item.parentBackdropItemId, "Backdrop", item.parentBackdropTags.first(), fillWidth, 0)
        else -> wideUrl(item, fillWidth) ?: posterUrl(item, fillWidth)
    }

    // endregion

    // region http

    private fun getJson(path: String): JSONObject {
        val body = get(path)
        return try { JSONObject(body) } catch (e: JSONException) { throw unexpected(e) }
    }

    private fun get(path: String): String {
        val s = requireSession()
        return request("GET", s.server + path, null, s.token, authCall = false)
    }

    private fun post(path: String, body: JSONObject) {
        val s = requireSession()
        request("POST", s.server + path, body.toString(), s.token, authCall = false)
    }

    private fun request(method: String, url: String, body: String?, token: String?, authCall: Boolean): String {
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw JellyfinException("Invalid server address", cause = e)
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Authorization", authHeader(token))
            if (!token.isNullOrEmpty()) conn.setRequestProperty("X-Emby-Token", quoteParam(token))
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            when {
                code == 401 -> throw JellyfinException(
                    if (authCall) "Wrong username or password" else "Jellyfin rejected the sign-in (session expired?). Sign in again in Settings → Jellyfin.",
                    unauthorized = true
                )
                code == 403 -> throw JellyfinException(if (authCall) "This user isn't allowed to sign in" else "Access denied by the Jellyfin server")
                code == 404 -> throw JellyfinException(if (url.contains("/System/Info/Public") || authCall) "That address doesn't look like a Jellyfin server" else "Not found on the Jellyfin server (HTTP 404)")
                code in 300..399 -> throw JellyfinException("The server redirected to ${conn.getHeaderField("Location")?.let { safeHost(it) } ?: "another address"}; use that address instead")
                code !in 200..299 -> throw JellyfinException("Jellyfin server error (HTTP $code)")
            }
            if (code == 204) return ""
            return conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw JellyfinException("Response from the server was too large")
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } catch (e: JellyfinException) {
            throw e
        } catch (e: UnknownHostException) {
            throw JellyfinException("Server not found. Check the address.", cause = e)
        } catch (e: ConnectException) {
            throw JellyfinException("Couldn't connect. Is the server running and reachable from this device?", cause = e)
        } catch (e: NoRouteToHostException) {
            throw JellyfinException("Couldn't reach the server. Is this device on the same network?", cause = e)
        } catch (e: SocketTimeoutException) {
            throw JellyfinException("The server didn't respond in time", cause = e)
        } catch (e: SSLException) {
            throw JellyfinException("Secure connection failed (certificate problem?). Try http:// for a LAN server.", cause = e)
        } catch (e: IOException) {
            throw JellyfinException("Network error: ${e.javaClass.simpleName}", cause = e)
        } finally {
            conn.disconnect()
        }
    }

    // endregion

    companion object {
        const val TICKS_PER_MS = 10_000L
        private const val MAX_BYTES = 16 * 1024 * 1024
        private const val LIST_FIELDS = "Overview,ProductionYear,Genres,PremiereDate,CommunityRating,OfficialRating,ChildCount"
        private const val DETAIL_FIELDS = "Overview,ProductionYear,Genres,PremiereDate,CommunityRating,OfficialRating,MediaSources,MediaStreams,ChildCount"

        /**
         * "192.168.1.10:8096" -> "http://192.168.1.10:8096"; strips trailing "/" and a pasted "/web/…" path.
         * Throws [JellyfinException] for anything that isn't an http(s) URL with a host.
         */
        fun normalizeServer(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) throw JellyfinException("Enter the server address, e.g. http://192.168.1.10:8096")
            if (!s.contains("://")) s = "http://$s"
            val uri = try { URI(s) } catch (e: Exception) { throw JellyfinException("That server address isn't valid", cause = e) }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") throw JellyfinException("The address must start with http:// or https://")
            val host = uri.host
            if (host.isNullOrEmpty()) throw JellyfinException("That server address isn't valid")
            if (uri.rawUserInfo != null) throw JellyfinException("Don't put a username in the server address")
            var path = uri.rawPath.orEmpty()
            val web = path.indexOf("/web")
            if (web >= 0 && (path.length == web + 4 || path[web + 4] == '/')) path = path.substring(0, web)
            path = path.trimEnd('/')
            val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            val port = if (uri.port > 0) ":${uri.port}" else ""
            return "$scheme://$hostPart$port$path"
        }

        /** Removes characters that would break a quoted header parameter or a comma-separated mpv list. */
        fun quoteParam(v: String): String = buildString {
            for (c in v) if (c != '"' && c != '\\' && c != ',' && c != '\r' && c != '\n' && !c.isISOControl()) append(c)
        }.trim()

        fun subtitleFormat(codec: String): String = when (codec.lowercase()) {
            "subrip", "srt" -> "srt"
            "webvtt", "vtt" -> "vtt"
            "ass" -> "ass"
            "ssa" -> "ssa"
            "mov_text", "" -> "srt"
            else -> codec.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "srt" }
        }

        private fun safeHost(url: String): String = runCatching { URI(url).let { "${it.scheme}://${it.host}${if (it.port > 0) ":" + it.port else ""}" } }.getOrDefault("another address")

        private fun notJellyfin(cause: Throwable?) = JellyfinException("That address doesn't look like a Jellyfin server", cause = cause)
        private fun unexpected(cause: Throwable?) = JellyfinException("Unexpected response from the Jellyfin server", cause = cause)

        private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

        fun parseItems(o: JSONObject): List<JfItem> = parseArray(o.optJSONArray("Items"))

        fun parseArray(arr: JSONArray?): List<JfItem> {
            if (arr == null) return emptyList()
            val out = ArrayList<JfItem>(arr.length())
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)?.let { parseItem(it) } ?: continue
                if (seen.add(item.id)) out += item
            }
            return out
        }

        fun parseItem(o: JSONObject): JfItem? {
            val id = str(o, "Id")
            if (id.isEmpty()) return null
            val tags = o.optJSONObject("ImageTags")
            val ud = o.optJSONObject("UserData")
            val year = o.optInt("ProductionYear", 0).takeIf { it > 0 }
                ?: str(o, "PremiereDate").take(4).toIntOrNull() ?: 0
            return JfItem(
                id = id,
                name = str(o, "Name").ifEmpty { "Untitled" },
                type = str(o, "Type"),
                overview = str(o, "Overview"),
                year = year,
                communityRating = o.optDouble("CommunityRating", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                officialRating = str(o, "OfficialRating"),
                runTimeTicks = o.optLong("RunTimeTicks", 0L),
                genres = strings(o.optJSONArray("Genres")),
                premiereDate = str(o, "PremiereDate").ifEmpty { null },
                collectionType = str(o, "CollectionType"),
                seriesId = str(o, "SeriesId").ifEmpty { null },
                seriesName = str(o, "SeriesName").ifEmpty { null },
                seasonId = str(o, "SeasonId").ifEmpty { null },
                seasonName = str(o, "SeasonName").ifEmpty { null },
                indexNumber = if (o.has("IndexNumber") && !o.isNull("IndexNumber")) o.optInt("IndexNumber", -1) else -1,
                parentIndexNumber = if (o.has("ParentIndexNumber") && !o.isNull("ParentIndexNumber")) o.optInt("ParentIndexNumber", -1) else -1,
                primaryTag = tags?.let { str(it, "Primary") }?.ifEmpty { null },
                thumbTag = tags?.let { str(it, "Thumb") }?.ifEmpty { null },
                backdropTags = strings(o.optJSONArray("BackdropImageTags")),
                seriesPrimaryTag = str(o, "SeriesPrimaryImageTag").ifEmpty { null },
                parentBackdropItemId = str(o, "ParentBackdropItemId").ifEmpty { null },
                parentBackdropTags = strings(o.optJSONArray("ParentBackdropImageTags")),
                parentThumbItemId = str(o, "ParentThumbItemId").ifEmpty { null },
                parentThumbTag = str(o, "ParentThumbImageTag").ifEmpty { null },
                userData = if (ud == null) JfUserData.EMPTY else JfUserData(
                    played = ud.optBoolean("Played", false),
                    positionTicks = ud.optLong("PlaybackPositionTicks", 0L).coerceAtLeast(0L),
                    playedPercentage = ud.optDouble("PlayedPercentage", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    unplayedCount = if (ud.has("UnplayedItemCount") && !ud.isNull("UnplayedItemCount")) ud.optInt("UnplayedItemCount", -1) else -1
                ),
                mediaSources = parseSources(o.optJSONArray("MediaSources")),
                childCount = if (o.has("ChildCount") && !o.isNull("ChildCount")) o.optInt("ChildCount", -1) else -1
            )
        }

        fun parseSources(arr: JSONArray?): List<JfMediaSource> {
            if (arr == null) return emptyList()
            val out = ArrayList<JfMediaSource>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = str(o, "Id")
                if (id.isEmpty()) continue
                val streams = ArrayList<JfStream>()
                val sa = o.optJSONArray("MediaStreams")
                if (sa != null) for (j in 0 until sa.length()) {
                    val so = sa.optJSONObject(j) ?: continue
                    if (!so.has("Index")) continue
                    streams += JfStream(
                        index = so.optInt("Index", -1),
                        type = str(so, "Type"),
                        codec = str(so, "Codec"),
                        language = str(so, "Language").ifEmpty { null },
                        title = str(so, "Title").ifEmpty { str(so, "DisplayTitle") }.ifEmpty { null },
                        isExternal = so.optBoolean("IsExternal", false),
                        isForced = so.optBoolean("IsForced", false),
                        isDefault = so.optBoolean("IsDefault", false),
                        deliveryUrl = str(so, "DeliveryUrl").ifEmpty { null }
                    )
                }
                out += JfMediaSource(id, str(o, "Container"), str(o, "Name"), streams)
            }
            return out
        }

        private fun str(o: JSONObject, key: String): String {
            if (!o.has(key) || o.isNull(key)) return ""
            return when (val v = o.opt(key)) {
                is String -> v.trim()
                is Number, is Boolean -> v.toString()
                else -> ""
            }
        }

        private fun strings(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty() && s != "null") out += s
            }
            return out
        }
    }
}
