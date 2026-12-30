package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.InetAddress
import java.net.URI
import app.cosmistream.net.NetworkAddressPolicy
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

/** GET /System/Info/Public (supports Jellyfin, Emby, and Silo servers, including /emby base paths). */
internal data class JellyfinServerInfo(
    val id: String,
    val name: String,
    val version: String,
    val productName: String = "",
    val resolvedServer: String = ""
) {
    val brand: String get() {
        val lp = productName.lowercase()
        return when {
            "emby" in lp -> "Emby"
            "silo" in lp -> "Silo"
            "jellyfin" in lp -> "Jellyfin"
            productName.isNotBlank() -> productName
            else -> "Media Server"
        }
    }
}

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
    val deliveryUrl: String?,
    /** "External" / "Embed" / "Encode" / "Hls" as decided by the server for the requested profile; null when absent. */
    val deliveryMethod: String? = null
) {
    /** Image-based subtitle formats (no text delivery; the server burns them in when transcoding). */
    val isImageSubtitle: Boolean
        get() = codec.lowercase() in setOf("pgssub", "pgs", "dvdsub", "dvbsub", "vobsub", "hdmv_pgs_subtitle", "dvd_subtitle")
}

internal data class JfMediaSource(
    val id: String,
    val container: String,
    val name: String,
    val streams: List<JfStream>,
    /** Server-relative HLS URL (…/master.m3u8?…) when the server decided to transcode / remux; null otherwise. */
    val transcodingUrl: String? = null,
    val supportsDirectPlay: Boolean = true,
    /** Total bitrate in bit/s; 0 when unknown. */
    val bitrate: Long = 0L,
    val defaultAudioStreamIndex: Int? = null,
    val defaultSubtitleStreamIndex: Int? = null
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
    val childCount: Int = -1,
    /** "Video" / "Audio" / "Photo" / "Book"; empty for folders. */
    val mediaType: String = "",
    val album: String? = null,
    val albumId: String? = null,
    val albumPrimaryTag: String? = null,
    val albumArtist: String? = null,
    val artists: List<String> = emptyList(),
    /** File container / extension ("epub", "pdf", "mkv", …); empty when unknown. */
    val container: String = ""
) {
    val isMusicAlbum: Boolean get() = type == "MusicAlbum"
    val isMusicArtist: Boolean get() = type == "MusicArtist"
    val isAudio: Boolean get() = type == "Audio"
    val isPhoto: Boolean get() = type == "Photo"
    val isPhotoFolder: Boolean get() = type == "PhotoAlbum" || type == "Folder"
    val isBook: Boolean get() = type == "Book"
    /** Things a "Mark watched" toggle makes sense for. */
    val canMarkPlayed: Boolean get() = isMovie || isEpisode || isSeries || type == "Season" || type == "Video" || type == "MusicVideo"
    /** "Artist" line for music: album artist, else the track's artists. */
    val artistLine: String get() = artists.joinToString(", ").ifBlank { albumArtist.orEmpty() }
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

/** Chosen media source and the server's play session id (may be null). */
internal data class JfPlaybackInfo(val source: JfMediaSource?, val playSessionId: String?)

/**
 * What to ask POST /Items/{id}/PlaybackInfo for. The defaults mean "direct play whatever the file is" (mpv plays
 * every container / codec); [forceTranscode] makes the server hand out an HLS transcoding URL capped at [maxBitrate].
 */
internal data class JfPlayRequest(
    val mediaSourceId: String? = null,
    /** bit/s; null = no limit (original quality). */
    val maxBitrate: Long? = null,
    val forceTranscode: Boolean = false,
    val startMs: Long = 0L,
    /** Jellyfin stream index (MediaStream.Index); null = server default. */
    val audioStreamIndex: Int? = null,
    /** Jellyfin stream index; -1 = subtitles off, null = server default. */
    val subtitleStreamIndex: Int? = null
)

/** A finished download from /Items/{id}/Download. */
internal data class JfDownload(val file: File, val contentType: String?, val fileName: String?)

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

    /** This device's id as sent in the Authorization header (identifies its transcodes on the server). */
    val deviceId: String get() = deviceIdParam

    // region connect

    /**
     * GET /System/Info/Public (no auth). Works with Jellyfin, Emby, and Silo (Silo-Server/silo-server),
     * automatically probing `/emby/System/Info/Public` if the root path fails.
     */
    fun publicInfo(server: String): JellyfinServerInfo {
        val base = normalizeServer(server)
        return try {
            parseServerInfo(base, request("GET", "$base/System/Info/Public", null, token = null, authCall = false))
        } catch (firstErr: JellyfinException) {
            if (!base.endsWith("/emby", ignoreCase = true)) {
                val embyBase = "$base/emby"
                try {
                    return parseServerInfo(embyBase, request("GET", "$embyBase/System/Info/Public", null, token = null, authCall = false))
                } catch (_: JellyfinException) {
                    // fall through to original error
                }
            }
            throw firstErr
        }
    }

    private fun parseServerInfo(base: String, body: String): JellyfinServerInfo {
        val o = try { JSONObject(body) } catch (e: JSONException) { throw notJellyfin(e) }
        val id = str(o, "Id")
        val product = str(o, "ProductName")
        val name = str(o, "ServerName")
        if (id.isEmpty() && name.isEmpty()) throw notJellyfin(null)
        return JellyfinServerInfo(
            id = id.ifEmpty { name },
            name = name.ifEmpty { base.substringAfter("://") },
            version = str(o, "Version"),
            productName = product,
            resolvedServer = base
        )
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

    /**
     * The episode after [episode] in its series (across seasons), or null at the end. Uses
     * /Shows/{id}/Episodes?StartItemId=…, falling back to the full episode list for servers that ignore StartItemId.
     */
    fun nextEpisode(episode: JfItem): JfItem? {
        val s = requireSession()
        val seriesId = episode.seriesId ?: return null
        val base = "/Shows/${enc(seriesId)}/Episodes?UserId=${enc(s.userId)}&Fields=$LIST_FIELDS&IsMissing=false&EnableImageTypes=Primary,Backdrop,Thumb"
        val near = parseItems(getJson("$base&StartItemId=${enc(episode.id)}&Limit=2"))
        if (near.firstOrNull()?.id == episode.id) return near.getOrNull(1)
        val all = parseItems(getJson(base))
        val i = all.indexOfFirst { it.id == episode.id }
        if (i >= 0) return all.getOrNull(i + 1)
        return all.filter { it.parentIndexNumber > 0 }
            .sortedWith(compareBy<JfItem> { it.parentIndexNumber }.thenBy { it.indexNumber })
            .firstOrNull {
                it.parentIndexNumber > episode.parentIndexNumber ||
                    (it.parentIndexNumber == episode.parentIndexNumber && it.indexNumber > episode.indexNumber)
            }
    }

    /** Library-wide search (debounce on the caller's side). */
    fun search(term: String, limit: Int = 40): List<JfItem> {
        val s = requireSession()
        val q = term.trim()
        if (q.isEmpty()) return emptyList()
        return parseItems(getJson("/Users/${enc(s.userId)}/Items?searchTerm=${enc(q)}&Recursive=true" +
            "&IncludeItemTypes=$SEARCH_TYPES&Limit=$limit&Fields=$LIST_FIELDS&EnableImageTypes=Primary,Backdrop,Thumb&EnableTotalRecordCount=false"))
    }

    /** POST (played) / DELETE (unplayed) /Users/{uid}/PlayedItems/{id}; returns the new UserData when the server sends it. */
    fun setPlayed(itemId: String, played: Boolean): JfUserData? {
        val s = requireSession()
        val body = request(if (played) "POST" else "DELETE", "${s.server}/Users/${enc(s.userId)}/PlayedItems/${enc(itemId)}",
            null, s.token, authCall = false)
        return runCatching { parseUserData(JSONObject(body)) }.getOrNull()
    }

    /** Generic /Users/{uid}/Items listing. [extra] is appended verbatim (already encoded, starting with '&'). */
    fun query(
        parentId: String?, includeTypes: String?, recursive: Boolean, sortBy: String, start: Int, limit: Int,
        sortOrder: String = "Ascending", extra: String = ""
    ): JfPage {
        val s = requireSession()
        val sb = StringBuilder("/Users/").append(enc(s.userId)).append("/Items?SortBy=").append(enc(sortBy))
            .append("&SortOrder=").append(enc(sortOrder)).append("&Recursive=").append(recursive)
            .append("&StartIndex=").append(start).append("&Limit=").append(limit)
            .append("&Fields=").append(LIST_FIELDS).append("&EnableTotalRecordCount=true")
        if (parentId != null) sb.append("&ParentId=").append(enc(parentId))
        if (includeTypes != null) sb.append("&IncludeItemTypes=").append(includeTypes)
        sb.append(extra)
        val o = getJson(sb.toString())
        val items = parseItems(o)
        return JfPage(items, o.optInt("TotalRecordCount", start + items.size), start)
    }

    fun musicAlbums(parentId: String, start: Int, limit: Int): JfPage =
        query(parentId, "MusicAlbum", recursive = true, sortBy = "SortName", start = start, limit = limit)

    /** GET /Artists/AlbumArtists of a music library. */
    fun musicArtists(parentId: String, start: Int, limit: Int): JfPage {
        val s = requireSession()
        val o = getJson("/Artists/AlbumArtists?ParentId=${enc(parentId)}&UserId=${enc(s.userId)}&SortBy=SortName&SortOrder=Ascending" +
            "&StartIndex=$start&Limit=$limit&Fields=$LIST_FIELDS&EnableTotalRecordCount=true")
        val items = parseItems(o)
        return JfPage(items, o.optInt("TotalRecordCount", start + items.size), start)
    }

    /** Albums of an artist, newest first. */
    fun artistAlbums(artistId: String): List<JfItem> =
        query(null, "MusicAlbum", recursive = true, sortBy = "ProductionYear,SortName", start = 0, limit = 300,
            sortOrder = "Descending", extra = "&AlbumArtistIds=${enc(artistId)}").items

    /** An album's tracks in disc / track order. */
    fun albumTracks(albumId: String): List<JfItem> =
        query(albumId, "Audio", recursive = true, sortBy = "ParentIndexNumber,IndexNumber,SortName", start = 0, limit = 1000).items

    /** One level of a photo / home-video library: folders, albums, photos and videos. */
    fun folderItems(parentId: String, start: Int, limit: Int): JfPage =
        query(parentId, "Photo,PhotoAlbum,Folder,Video", recursive = false, sortBy = "SortName", start = start, limit = limit)

    fun books(parentId: String, start: Int, limit: Int): JfPage =
        query(parentId, "Book", recursive = true, sortBy = "SortName", start = start, limit = limit)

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

    /** The item's IMDb id from its ProviderIds ("tt…"), or null (online subtitles / Trakt scrobbling). */
    fun imdbId(id: String): String? {
        val s = requireSession()
        val ids = getJson("/Users/${enc(s.userId)}/Items/${enc(id)}?Fields=ProviderIds").optJSONObject("ProviderIds") ?: return null
        val key = ids.keys().asSequence().firstOrNull { it.equals("Imdb", ignoreCase = true) } ?: return null
        return ids.optString(key).trim().takeIf { Regex("""tt\d{1,12}""").matches(it) }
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
     * Media sources (with streams) and a play session id from POST /Items/{id}/PlaybackInfo with a DeviceProfile
     * (see [JfPlayRequest]). For plain direct play it falls back to GET …/PlaybackInfo and then to the item's own
     * MediaSources when the server refuses the POST; a transcoding request has no fallback.
     */
    fun playbackInfo(itemId: String, mediaSourceId: String? = null, req: JfPlayRequest = JfPlayRequest()): JfPlaybackInfo {
        val s = requireSession()
        val r = if (req.mediaSourceId == null && mediaSourceId != null) req.copy(mediaSourceId = mediaSourceId) else req
        val (sources, session) = try {
            val o = postJson("/Items/${enc(itemId)}/PlaybackInfo?${playbackQuery(s, r)}", playbackBody(s, r))
            parseSources(o.optJSONArray("MediaSources")) to str(o, "PlaySessionId").ifEmpty { null }
        } catch (e: JellyfinException) {
            if (e.unauthorized || r.forceTranscode) throw e
            try {
                val o = getJson("/Items/${enc(itemId)}/PlaybackInfo?UserId=${enc(s.userId)}")
                parseSources(o.optJSONArray("MediaSources")) to str(o, "PlaySessionId").ifEmpty { null }
            } catch (e2: JellyfinException) {
                if (e2.unauthorized) throw e2
                item(itemId).mediaSources to null
            }
        }
        val source = sources.firstOrNull { it.id == r.mediaSourceId } ?: sources.firstOrNull()
        if (r.forceTranscode && source != null && source.transcodingUrl.isNullOrEmpty()) {
            throw JellyfinException("The server didn't offer a transcoded stream (is transcoding allowed for this user?)")
        }
        return JfPlaybackInfo(source, session)
    }

    private fun playbackQuery(s: JellyfinSession, r: JfPlayRequest): String {
        val sb = StringBuilder("UserId=").append(enc(s.userId))
            .append("&StartTimeTicks=").append(r.startMs.coerceAtLeast(0L) * TICKS_PER_MS)
            .append("&IsPlayback=true&AutoOpenLiveStream=true")
            .append("&MaxStreamingBitrate=").append(r.maxBitrate ?: MAX_BITRATE)
            .append("&EnableDirectPlay=").append(!r.forceTranscode)
            .append("&EnableDirectStream=").append(!r.forceTranscode)
            .append("&EnableTranscoding=true&AllowVideoStreamCopy=true&AllowAudioStreamCopy=true")
        r.mediaSourceId?.let { sb.append("&MediaSourceId=").append(enc(it)) }
        r.audioStreamIndex?.let { sb.append("&AudioStreamIndex=").append(it) }
        r.subtitleStreamIndex?.let { sb.append("&SubtitleStreamIndex=").append(it) }
        return sb.toString()
    }

    private fun playbackBody(s: JellyfinSession, r: JfPlayRequest): JSONObject {
        val bitrate = r.maxBitrate ?: MAX_BITRATE
        val o = JSONObject()
            .put("UserId", s.userId)
            .put("StartTimeTicks", r.startMs.coerceAtLeast(0L) * TICKS_PER_MS)
            .put("IsPlayback", true)
            .put("AutoOpenLiveStream", true)
            .put("MaxStreamingBitrate", bitrate)
            .put("EnableDirectPlay", !r.forceTranscode)
            .put("EnableDirectStream", !r.forceTranscode)
            .put("EnableTranscoding", true)
            .put("AllowVideoStreamCopy", true)
            .put("AllowAudioStreamCopy", true)
            .put("DeviceProfile", deviceProfile(bitrate))
        r.mediaSourceId?.let { o.put("MediaSourceId", it) }
        r.audioStreamIndex?.let { o.put("AudioStreamIndex", it) }
        r.subtitleStreamIndex?.let { o.put("SubtitleStreamIndex", it) }
        return o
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

    /** Resolves a server-relative path without doubling `/emby` when [base] already ends with `/emby`. */
    private fun resolveRelative(base: String, path: String): String {
        val cleanPath = if (base.endsWith("/emby", ignoreCase = true) && path.startsWith("/emby/", ignoreCase = true)) {
            path.substring(5)
        } else {
            path
        }
        return if (cleanPath.startsWith("/")) base + cleanPath else "$base/$cleanPath"
    }

    /** External subtitle URL for [stream] of [source]. */
    fun subtitleUrl(itemId: String, source: JfMediaSource, stream: JfStream): String {
        val s = requireSession()
        val delivery = stream.deliveryUrl
        if (!delivery.isNullOrEmpty() && delivery.startsWith("/") && !delivery.contains("api_key", ignoreCase = true)) {
            return resolveRelative(s.server, delivery)
        }
        return "${s.server}/Videos/${enc(itemId)}/${enc(source.id)}/Subtitles/${stream.index}/Stream.${subtitleFormat(stream.codec)}"
    }

    /**
     * The server's HLS transcoding URL for [source] as an absolute URL (it already carries the server's own
     * PlaySessionId / api_key parameters), or null when the server didn't transcode.
     */
    fun transcodeUrl(source: JfMediaSource): String? {
        val s = requireSession()
        val u = source.transcodingUrl?.takeIf { it.isNotBlank() } ?: return null
        return when {
            u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true) -> u
            else -> resolveRelative(s.server, u)
        }
    }

    /** Audio file as-is (mpv decodes every format). Credentials go in [mpvHeaders]. */
    fun audioUrl(itemId: String): String {
        val s = requireSession()
        return "${s.server}/Audio/${enc(itemId)}/stream?static=true"
    }

    /**
     * [url] with `api_key=<token>` appended (unless it already has one). Only for the fallback when a server or proxy
     * ignores the auth headers: the token then ends up in the URL (and possibly in proxy logs), so it isn't the default.
     */
    fun withApiKey(url: String): String {
        val s = requireSession()
        if (Regex("[?&](api_key|ApiKey)=", RegexOption.IGNORE_CASE).containsMatchIn(url)) return url
        return url + (if ('?' in url) "&" else "?") + "api_key=" + enc(s.token)
    }

    /**
     * HTTP header lines for mpv's `http-header-fields` (comma-separated list, so values must not contain commas):
     * the MediaBrowser Authorization header first (the scheme Jellyfin 10.11 requires), then legacy X-Emby-Token
     * for older servers. FFmpeg's HTTP client (and its HLS demuxer, for segments) sends these with every request.
     */
    fun mpvHeaders(): List<String> {
        val t = quoteParam(requireSession().token)
        return listOf("Authorization: MediaBrowser Token=\"$t\"", "X-Emby-Authorization: MediaBrowser Token=\"$t\"", "X-Emby-Token: $t")
    }

    fun reportStart(itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long, paused: Boolean,
                    playMethod: String = PLAY_DIRECT, audioStreamIndex: Int? = null, subtitleStreamIndex: Int? = null) =
        post("/Sessions/Playing", playState(itemId, mediaSourceId, playSessionId, positionMs, paused, null, playMethod, audioStreamIndex, subtitleStreamIndex))

    fun reportProgress(itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long, paused: Boolean, event: String,
                       playMethod: String = PLAY_DIRECT, audioStreamIndex: Int? = null, subtitleStreamIndex: Int? = null) =
        post("/Sessions/Playing/Progress", playState(itemId, mediaSourceId, playSessionId, positionMs, paused, event, playMethod, audioStreamIndex, subtitleStreamIndex))

    fun reportStopped(itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long) {
        val o = JSONObject()
            .put("ItemId", itemId)
            .put("MediaSourceId", mediaSourceId)
            .put("PositionTicks", positionMs.coerceAtLeast(0L) * TICKS_PER_MS)
        if (!playSessionId.isNullOrEmpty()) o.put("PlaySessionId", playSessionId)
        post("/Sessions/Playing/Stopped", o)
    }

    /** DELETE /Videos/ActiveEncodings: stops this device's transcode for [playSessionId] (frees the server's CPU / disk). */
    fun stopTranscoding(playSessionId: String) {
        val s = requireSession()
        request("DELETE", "${s.server}/Videos/ActiveEncodings?DeviceId=${enc(deviceIdParam)}&PlaySessionId=${enc(playSessionId)}",
            null, s.token, authCall = false)
    }

    private fun playState(
        itemId: String, mediaSourceId: String, playSessionId: String?, positionMs: Long, paused: Boolean, event: String?,
        playMethod: String, audioStreamIndex: Int?, subtitleStreamIndex: Int?
    ): JSONObject {
        val o = JSONObject()
            .put("ItemId", itemId)
            .put("MediaSourceId", mediaSourceId)
            .put("PositionTicks", positionMs.coerceAtLeast(0L) * TICKS_PER_MS)
            .put("IsPaused", paused)
            .put("IsMuted", false)
            .put("CanSeek", true)
            .put("PlayMethod", playMethod)
        if (!playSessionId.isNullOrEmpty()) o.put("PlaySessionId", playSessionId)
        if (event != null) o.put("EventName", event)
        audioStreamIndex?.let { o.put("AudioStreamIndex", it) }
        subtitleStreamIndex?.let { o.put("SubtitleStreamIndex", it) }
        return o
    }

    /** Original-file download URL (GET /Items/{id}/Download); credentials go in [downloadHeaders]. */
    fun downloadUrl(itemId: String): String = "${requireSession().server}/Items/${enc(itemId)}/Download"

    /** Header lines for [downloadUrl]: the same auth as [download] (MediaBrowser Authorization + legacy X-Emby-Token). */
    fun downloadHeaders(): List<String> {
        val s = requireSession()
        return listOf("Authorization: ${authHeader(s.token)}", "X-Emby-Token: ${quoteParam(s.token)}")
    }

    /**
     * Downloads the original file of [itemId] (GET /Items/{id}/Download) into [dest] (written to a temp file first).
     * [onProgress] gets (bytes, total or -1) and returns false to cancel (throws [JellyfinException] "Cancelled").
     */
    fun download(itemId: String, dest: File, onProgress: (Long, Long) -> Boolean): JfDownload {
        val s = requireSession()
        val conn = try {
            URL("${s.server}/Items/${enc(itemId)}/Download").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw JellyfinException("Invalid server address", cause = e)
        }
        val tmp = File(dest.path + ".part")
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Authorization", authHeader(s.token))
            conn.setRequestProperty("X-Emby-Token", quoteParam(s.token))
            val code = conn.responseCode
            when {
                code == 401 -> throw JellyfinException("Jellyfin rejected the sign-in (session expired?). Sign in again in Settings → Jellyfin.", unauthorized = true)
                code == 403 -> throw JellyfinException("This user isn't allowed to download from the server")
                code == 404 -> throw JellyfinException("The file isn't available on the server (HTTP 404)")
                code !in 200..299 -> throw JellyfinException("Jellyfin server error (HTTP $code)")
            }
            val total = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            dest.parentFile?.mkdirs()
            var done = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done > MAX_DOWNLOAD_BYTES) throw JellyfinException("The file is too large to open on this device")
                        if (!onProgress(done, total)) throw JellyfinException("Cancelled")
                    }
                }
            }
            if (total > 0 && done < total) throw JellyfinException("The download was cut short; try again")
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) throw JellyfinException("Couldn't save the file on this device")
            return JfDownload(dest, conn.contentType, contentDispositionName(conn.getHeaderField("Content-Disposition")))
        } catch (e: JellyfinException) {
            tmp.delete()
            throw e
        } catch (e: IOException) {
            tmp.delete()
            throw JellyfinException("Download failed: ${e.javaClass.simpleName}", cause = e)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Device profile for mpv: direct play of any container / codec; when the server has to transcode, HLS with
     * H.264 (or HEVC) + AAC/AC3 in MPEG-TS; text subtitles as external files, image subtitles burned in.
     */
    private fun deviceProfile(maxBitrate: Long): JSONObject {
        val subs = JSONArray()
        for (f in listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt")) subs.put(JSONObject().put("Format", f).put("Method", "External"))
        for (f in listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt", "mov_text", "pgssub", "dvdsub", "dvbsub", "sub")) {
            subs.put(JSONObject().put("Format", f).put("Method", "Embed"))
        }
        return JSONObject()
            .put("Name", "CosmiStream mpv")
            .put("MaxStreamingBitrate", maxBitrate)
            .put("MaxStaticBitrate", maxBitrate)
            .put("MusicStreamingTranscodingBitrate", 320_000)
            .put("DirectPlayProfiles", JSONArray()
                .put(JSONObject().put("Type", "Video"))
                .put(JSONObject().put("Type", "Audio")))
            .put("TranscodingProfiles", JSONArray()
                .put(JSONObject().put("Container", "ts").put("Type", "Video").put("Protocol", "hls").put("Context", "Streaming")
                    .put("VideoCodec", "h264,hevc").put("AudioCodec", "aac,mp3,ac3,eac3").put("MaxAudioChannels", "6")
                    .put("MinSegments", 1).put("BreakOnNonKeyFrames", true))
                .put(JSONObject().put("Container", "mp3").put("Type", "Audio").put("Protocol", "http").put("Context", "Streaming")
                    .put("AudioCodec", "mp3").put("MaxAudioChannels", "2")))
            .put("ContainerProfiles", JSONArray())
            .put("CodecProfiles", JSONArray())
            .put("SubtitleProfiles", subs)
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

    /** `{server}/Items/{id}/Images/Primary?maxWidth=..&maxHeight=..` (aspect kept: photos, album art). */
    fun primaryImageUrl(itemId: String, tag: String?, maxWidth: Int, maxHeight: Int = maxWidth): String {
        val s = requireSession()
        val sb = StringBuilder(s.server).append("/Items/").append(enc(itemId)).append("/Images/Primary?maxWidth=").append(maxWidth)
            .append("&maxHeight=").append(maxHeight).append("&quality=90")
        if (!tag.isNullOrEmpty()) sb.append("&tag=").append(enc(tag))
        return sb.toString()
    }

    /** Square music art: the item's own Primary image, else its album's. */
    fun musicArtUrl(item: JfItem, size: Int = 400): String? = when {
        item.primaryTag != null -> imageUrl(item.id, "Primary", item.primaryTag, size)
        item.albumId != null && item.albumPrimaryTag != null -> imageUrl(item.albumId, "Primary", item.albumPrimaryTag, size)
        else -> null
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

    private fun postJson(path: String, body: JSONObject): JSONObject {
        val s = requireSession()
        val text = request("POST", s.server + path, body.toString(), s.token, authCall = false)
        return try { JSONObject(text) } catch (e: JSONException) { throw unexpected(e) }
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
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", userAgent)
            val auth = authHeader(token)
            conn.setRequestProperty("Authorization", auth)
            conn.setRequestProperty("X-Emby-Authorization", auth)
            if (!token.isNullOrEmpty()) conn.setRequestProperty("X-Emby-Token", quoteParam(token))
            if (body != null || method == "POST") {
                // A body-less POST still sends "Content-Length: 0" (some proxies reject POSTs without a length).
                val bytes = body.orEmpty().toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                if (bytes.isNotEmpty()) conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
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
        const val PLAY_DIRECT = "DirectPlay"
        const val PLAY_TRANSCODE = "Transcode"
        /** "No limit" for MaxStreamingBitrate (what Jellyfin's own clients send for "Auto"). */
        const val MAX_BITRATE = 120_000_000L
        private const val MAX_BYTES = 16 * 1024 * 1024
        private const val MAX_DOWNLOAD_BYTES = 2L * 1024 * 1024 * 1024
        private const val SEARCH_TYPES = "Movie,Series,Episode,MusicAlbum,Audio,Photo,Book"
        private const val LIST_FIELDS = "Overview,ProductionYear,Genres,PremiereDate,CommunityRating,OfficialRating,ChildCount"
        private const val DETAIL_FIELDS = "Overview,ProductionYear,Genres,PremiereDate,CommunityRating,OfficialRating,MediaSources,MediaStreams,ChildCount"

        /**
         * "192.168.1.10:8096" -> "http://192.168.1.10:8096"; strips trailing "/" and a pasted "/web/…" path.
         * Throws [JellyfinException] for anything that isn't an http(s) URL with a host.
         */
        fun normalizeServer(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) throw JellyfinException("Enter the server address, e.g. https://jellyfin.example.com or http://192.168.1.10:8096")
            if (!s.contains("://")) {
                val authority = s.substringBefore('/')
                val bareHost = when {
                    authority.startsWith("[") -> authority.substringBefore(']') + "]"
                    authority.count { it == ':' } > 1 -> authority
                    else -> authority.substringBefore(':')
                }
                s = (if (isLikelyLanHost(bareHost)) "http://" else "https://") + s
            }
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

        /**
         * Whether plain http to [host] stays in the home network (it picks http for an address typed without a scheme),
         * so when in doubt the answer is no. Names aren't resolved; addresses are judged as the cast relay does.
         */
        fun isLikelyLanHost(host: String): Boolean {
            val h = host.trim().lowercase().removeSurrounding("[", "]").removeSuffix(".")
            if (h.isEmpty()) return false
            // Only real address literals are parsed, so nothing is looked up. "10.example.com" is a name.
            if (':' in h || IPV4.matches(h)) {
                return runCatching { NetworkAddressPolicy.isNonPublic(InetAddress.getByName(h.substringBefore('%'))) }.getOrDefault(false)
            }
            if (h == "localhost" || listOf(".local", ".lan", ".home", ".home.arpa", ".internal").any { h.endsWith(it) }) return true
            // A bare machine name. Numbers aren't one: "134744072" and "0x8080808" are ways to write 8.8.8.8.
            return '.' !in h && !NUMBER.matches(h)
        }

        private val IPV4 = Regex("((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)")
        private val NUMBER = Regex("\\d+|0x[0-9a-f]+")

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
                userData = if (ud == null) JfUserData.EMPTY else parseUserData(ud),
                mediaSources = parseSources(o.optJSONArray("MediaSources")),
                childCount = if (o.has("ChildCount") && !o.isNull("ChildCount")) o.optInt("ChildCount", -1) else -1,
                mediaType = str(o, "MediaType"),
                album = str(o, "Album").ifEmpty { null },
                albumId = str(o, "AlbumId").ifEmpty { null },
                albumPrimaryTag = str(o, "AlbumPrimaryImageTag").ifEmpty { null },
                albumArtist = str(o, "AlbumArtist").ifEmpty { null },
                artists = strings(o.optJSONArray("Artists")),
                container = str(o, "Container")
            )
        }

        fun parseUserData(ud: JSONObject): JfUserData = JfUserData(
            played = ud.optBoolean("Played", false),
            positionTicks = ud.optLong("PlaybackPositionTicks", 0L).coerceAtLeast(0L),
            playedPercentage = ud.optDouble("PlayedPercentage", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            unplayedCount = if (ud.has("UnplayedItemCount") && !ud.isNull("UnplayedItemCount")) ud.optInt("UnplayedItemCount", -1) else -1
        )

        /** `attachment; filename="Book.epub"; filename*=UTF-8''Book.epub` -> "Book.epub". */
        fun contentDispositionName(header: String?): String? {
            if (header.isNullOrBlank()) return null
            Regex("filename\\*=(?:UTF-8|utf-8)''([^;]+)").find(header)?.let { m ->
                return runCatching { java.net.URLDecoder.decode(m.groupValues[1].trim(), "UTF-8") }.getOrNull()?.let { safeFileName(it) }
            }
            Regex("filename=\"?([^\";]+)\"?").find(header)?.let { return safeFileName(it.groupValues[1].trim()) }
            return null
        }

        /** Strips path parts and characters that aren't safe in a file name. */
        fun safeFileName(name: String): String? =
            name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._ ()\\[\\]-]"), "_").trim().takeIf { it.isNotEmpty() && it != "." && it != ".." }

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
                        deliveryUrl = str(so, "DeliveryUrl").ifEmpty { null },
                        deliveryMethod = str(so, "DeliveryMethod").ifEmpty { null }
                    )
                }
                fun optIndex(key: String): Int? = if (o.has(key) && !o.isNull(key)) o.optInt(key, -1).takeIf { it >= -1 } else null
                out += JfMediaSource(
                    id = id,
                    container = str(o, "Container"),
                    name = str(o, "Name"),
                    streams = streams,
                    transcodingUrl = str(o, "TranscodingUrl").ifEmpty { null },
                    supportsDirectPlay = o.optBoolean("SupportsDirectPlay", true),
                    bitrate = o.optLong("Bitrate", 0L).coerceAtLeast(0L),
                    defaultAudioStreamIndex = optIndex("DefaultAudioStreamIndex"),
                    defaultSubtitleStreamIndex = optIndex("DefaultSubtitleStreamIndex")
                )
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
