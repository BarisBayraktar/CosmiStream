package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/*
 * Pure download logic (no Android APIs): the persisted download records, file-name sanitizing, HTTP Range / resume
 * decisions and speed / ETA maths. Covered by DownloadCoreTest on the JVM.
 */

/** Lifecycle of a download. Speed / peers are live values kept outside the record ([DownloadLive]). */
enum class DlState {
    /** Waiting for a free slot (max concurrent). */
    QUEUED,
    /** Waiting for an allowed network (Wi-Fi only / offline). */
    WAITING_NETWORK,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED;

    val isActive: Boolean get() = this == QUEUED || this == WAITING_NETWORK || this == DOWNLOADING
}

/** One download, persisted as JSON in filesDir/downloads.json. */
data class DownloadRecord(
    val id: String,
    /** [KIND_HTTP], [KIND_TORRENT] or [KIND_YTDLP]. */
    val kind: String,
    val title: String,
    /** Episode / quality line ("S1 E2 · Pilot"); may be empty. */
    val subtitle: String = "",
    /** Where it came from: add-on host, "Jellyfin", … */
    val source: String = "",
    /** HTTP(S) URL (http downloads). */
    val url: String? = null,
    /** Extra request headers ("Name: value"), e.g. Jellyfin auth. Kept on this device only (excluded from backups). */
    val headers: List<String> = emptyList(),
    val infoHash: String? = null,
    /** Torrent file index to download; null = largest video file. */
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    /** Absolute directory the file is saved in (torrents: the torrent's own save directory). */
    val dir: String,
    /** File name (http) or torrent-relative path; null until known (response headers / torrent metadata). */
    val fileName: String? = null,
    /** -1 when unknown. */
    val totalBytes: Long = -1L,
    val doneBytes: Long = 0L,
    val state: DlState = DlState.QUEUED,
    val error: String? = null,
    /** ETag (preferred) or Last-Modified of the partial file, sent as If-Range when resuming. */
    val validator: String? = null,
    val createdAt: Long = 0L,
    val completedAt: Long = 0L,
    /** content:// URI after the finished file was moved to the shared Movies collection. */
    val exportedUri: String? = null,
    /** Playback resume position of the finished file. */
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** yt-dlp downloads: format / post-processing arguments (url = the video page). */
    val options: List<String> = emptyList()
) {
    val isTorrent: Boolean get() = kind == KIND_TORRENT
    val percent: Int get() = if (totalBytes > 0) (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100) else 0

    fun toJson(): JSONObject {
        val o = JSONObject()
            .put("id", id).put("kind", kind).put("title", title).put("subtitle", subtitle).put("source", source)
            .put("dir", dir).put("totalBytes", totalBytes).put("doneBytes", doneBytes).put("state", state.name)
            .put("createdAt", createdAt).put("completedAt", completedAt)
            .put("positionMs", positionMs).put("durationMs", durationMs)
            .put("headers", JSONArray(headers)).put("trackers", JSONArray(trackers))
        if (options.isNotEmpty()) o.put("options", JSONArray(options))
        url?.let { o.put("url", it) }
        infoHash?.let { o.put("infoHash", it) }
        fileIdx?.let { o.put("fileIdx", it) }
        fileName?.let { o.put("fileName", it) }
        error?.let { o.put("error", it) }
        validator?.let { o.put("validator", it) }
        exportedUri?.let { o.put("exportedUri", it) }
        return o
    }

    companion object {
        const val KIND_HTTP = "http"
        const val KIND_TORRENT = "torrent"
        /** Official-channel videos fetched with yt-dlp (see YtDlp). */
        const val KIND_YTDLP = "ytdlp"

        fun fromJson(o: JSONObject): DownloadRecord? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val kind = o.optString("kind").takeIf { it == KIND_HTTP || it == KIND_TORRENT || it == KIND_YTDLP } ?: return null
            val dir = o.optString("dir").takeIf { it.isNotBlank() } ?: return null
            fun optStr(key: String): String? = if (o.has(key) && !o.isNull(key)) o.optString(key).takeIf { it.isNotEmpty() } else null
            fun strings(key: String): List<String> {
                val a = o.optJSONArray(key) ?: return emptyList()
                return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } }
            }
            val state = runCatching { DlState.valueOf(o.optString("state")) }.getOrDefault(DlState.FAILED)
            return DownloadRecord(
                id = id, kind = kind,
                title = o.optString("title").ifBlank { "Download" },
                subtitle = o.optString("subtitle"),
                source = o.optString("source"),
                url = optStr("url"),
                headers = strings("headers"),
                infoHash = optStr("infoHash"),
                fileIdx = if (o.has("fileIdx") && !o.isNull("fileIdx")) o.optInt("fileIdx", -1).takeIf { it >= 0 } else null,
                trackers = strings("trackers"),
                dir = dir,
                fileName = optStr("fileName"),
                totalBytes = o.optLong("totalBytes", -1L),
                doneBytes = o.optLong("doneBytes", 0L).coerceAtLeast(0L),
                state = state,
                error = optStr("error"),
                validator = optStr("validator"),
                createdAt = o.optLong("createdAt", 0L),
                completedAt = o.optLong("completedAt", 0L),
                exportedUri = optStr("exportedUri"),
                positionMs = o.optLong("positionMs", 0L).coerceAtLeast(0L),
                durationMs = o.optLong("durationMs", 0L).coerceAtLeast(0L),
                options = strings("options")
            )
        }

        fun encodeList(list: List<DownloadRecord>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        /** Never throws: a corrupt file yields an empty list, unreadable entries are skipped. */
        fun decodeList(raw: String?): List<DownloadRecord> {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { runCatching { fromJson(it) }.getOrNull() } }
        }

        /**
         * State after an app restart: work that was running (or waiting) is queued again so it resumes; paused,
         * finished and failed downloads stay as they were.
         */
        fun afterRestart(r: DownloadRecord): DownloadRecord = when (r.state) {
            DlState.DOWNLOADING, DlState.WAITING_NETWORK -> r.copy(state = DlState.QUEUED)
            else -> r
        }
    }
}

/** Live (not persisted) values of a running download. */
data class DownloadLive(
    val bytesPerSec: Long = 0L,
    val peers: Int = -1,
    val seeds: Int = -1,
    val uploadBytesPerSec: Long = 0L,
    /** Finished torrent still sharing with other peers. */
    val seeding: Boolean = false,
    /** Short engine stage ("Finding peers…", "Checking files…"). */
    val stage: String? = null
)

object DownloadMath {

    /** Every download left to do waits for a network, and nothing is being shared. */
    fun onlyWaitingForNetwork(states: Collection<DlState>, seeding: Boolean): Boolean =
        !seeding && states.any { it == DlState.WAITING_NETWORK } &&
            states.none { it == DlState.QUEUED || it == DlState.DOWNLOADING }


    private val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "m4v", "webm", "avi", "mov", "ts", "m2ts", "mts", "wmv", "flv", "mpg", "mpeg", "3gp", "ogv")
    private val ILLEGAL = Regex("[\\u0000-\\u001f\\u007f\"*/:<>?\\\\|]")
    private const val MAX_NAME_CHARS = 120

    /**
     * A safe single file name: no path parts, control or reserved characters (FAT/exFAT/NTFS), no leading dots, no
     * trailing dots or spaces, at most [maxChars] characters (the extension is kept). Null when nothing usable is left.
     */
    fun sanitizeFileName(raw: String?, maxChars: Int = MAX_NAME_CHARS): String? {
        if (raw == null) return null
        var name = raw.substringAfterLast('/').substringAfterLast('\\')
        name = name.replace(ILLEGAL, "_").replace(Regex("\\s+"), " ").trim()
        name = name.trimStart('.', ' ').trimEnd('.', ' ')
        if (name.isEmpty() || name.all { it == '_' }) return null
        if (name.length > maxChars) {
            val ext = extensionOf(name)
            name = if (ext != null && ext.length + 1 < maxChars) {
                name.substring(0, maxChars - ext.length - 1).trimEnd('.', ' ') + "." + ext
            } else {
                name.substring(0, maxChars).trimEnd('.', ' ')
            }
        }
        return name.takeIf { it.isNotEmpty() }
    }

    /** "Movie.2024.mkv" -> "mkv" (lowercase); null without a plausible extension. */
    fun extensionOf(name: String): String? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        val ext = name.substring(dot + 1)
        return ext.lowercase(Locale.ROOT).takeIf { ext.length <= 5 && ext.all { it.isLetterOrDigit() } }
    }

    fun isVideoName(name: String): Boolean = extensionOf(name) in VIDEO_EXTENSIONS

    /**
     * File name from a Content-Disposition header: RFC 5987 `filename*=UTF-8''…` wins over `filename="…"`.
     * The result is sanitized; null when absent.
     */
    fun contentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        Regex("filename\\*\\s*=\\s*([A-Za-z0-9_-]+)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(header)?.let { m ->
            val charset = m.groupValues[1]
            val decoded = runCatching { URLDecoder.decode(m.groupValues[2].trim().replace("+", "%2B"), charset) }.getOrNull()
            sanitizeFileName(decoded)?.let { return it }
        }
        Regex("filename\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"", RegexOption.IGNORE_CASE).find(header)?.let { m ->
            return sanitizeFileName(m.groupValues[1].replace(Regex("\\\\(.)"), "$1"))
        }
        Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(header)?.let { m ->
            return sanitizeFileName(m.groupValues[1].trim())
        }
        return null
    }

    /** Last path segment of [url], percent-decoded and sanitized; null when it has no file-like name. */
    fun fileNameFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val path = runCatching { URI(url).rawPath }.getOrNull() ?: return null
        val seg = path.trimEnd('/').substringAfterLast('/').takeIf { it.isNotEmpty() } ?: return null
        val decoded = runCatching { URLDecoder.decode(seg.replace("+", "%2B"), "UTF-8") }.getOrDefault(seg)
        val name = sanitizeFileName(decoded) ?: return null
        return name.takeIf { extensionOf(it) != null }
    }

    fun extensionForMime(mime: String?): String? = when (mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)) {
        "video/mp4" -> "mp4"
        "video/x-matroska", "video/matroska", "application/x-matroska" -> "mkv"
        "video/webm" -> "webm"
        "video/x-msvideo", "video/avi" -> "avi"
        "video/quicktime" -> "mov"
        "video/mp2t" -> "ts"
        "video/x-m4v" -> "m4v"
        "video/x-flv" -> "flv"
        "video/mpeg" -> "mpg"
        else -> null
    }

    /**
     * Name for a finished HTTP download: Content-Disposition, else the URL's file name, else [title]; an extension
     * from [mime] (or ".mp4") is added when the name has none.
     */
    fun chooseFileName(contentDisposition: String?, url: String?, title: String, mime: String?): String {
        val base = contentDispositionFileName(contentDisposition) ?: fileNameFromUrl(url) ?: sanitizeFileName(title) ?: "download"
        if (extensionOf(base) != null) return base
        val ext = extensionForMime(mime) ?: "mp4"
        return sanitizeFileName("$base.$ext") ?: "download.$ext"
    }

    /** [name] or "name (2).ext", "name (3).ext", … — the first that [exists] says is free. */
    fun uniqueName(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val ext = extensionOf(name)
        val stem = if (ext != null) name.substring(0, name.length - ext.length - 1) else name
        for (i in 2..9999) {
            val candidate = if (ext != null) "$stem ($i).$ext" else "$stem ($i)"
            if (!exists(candidate)) return candidate
        }
        return "$stem (${System.nanoTime()})" + (if (ext != null) ".$ext" else "")
    }

    /** HLS / DASH manifests are playlists of segments, not a single file to save. */
    fun isDownloadableUrl(url: String?): Boolean {
        if (url == null || !(url.startsWith("http://", true) || url.startsWith("https://", true))) return false
        val path = runCatching { URI(url).path }.getOrNull()?.lowercase(Locale.ROOT) ?: return false
        return !path.endsWith(".m3u8") && !path.endsWith(".m3u") && !path.endsWith(".mpd")
    }

    // region HTTP Range / resume

    /** `bytes=<from>-` for resuming at [from]; null when starting from scratch. */
    fun rangeHeader(from: Long): String? = if (from > 0) "bytes=$from-" else null

    data class ContentRange(val start: Long, val end: Long, /** -1 = "*" (unknown). */ val total: Long)

    /** "bytes 100-199/1000" -> (100, 199, 1000); an unknown total ("bytes 0-9/STAR") -> -1; null when malformed. */
    fun parseContentRange(header: String?): ContentRange? {
        if (header == null) return null
        val m = Regex("""^\s*bytes\s+(\d+)-(\d+)/(\d+|\*)\s*$""", RegexOption.IGNORE_CASE).find(header) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        val total = if (m.groupValues[3] == "*") -1L else m.groupValues[3].toLongOrNull() ?: return null
        if (end < start || (total >= 0 && end >= total)) return null
        return ContentRange(start, end, total)
    }

    sealed class Resume {
        /** Append to the partial file at [offset]; [total] is the full size (-1 unknown). */
        data class Append(val offset: Long, val total: Long) : Resume()
        /** Truncate the partial file and write the body from byte 0. */
        data class Restart(val total: Long) : Resume()
        /** The partial file already holds everything (416 for a range at the end). */
        object Complete : Resume()
        data class Fail(val message: String, val retryable: Boolean) : Resume()
    }

    /**
     * What to do with the response to a request that asked for `bytes=[partLen]-` (no Range when [partLen] is 0).
     * [contentLength] is the body length (-1 unknown); [contentRange] is the Content-Range header (on a 416 it
     * carries the full size, "bytes STAR/1000"). [storedTotal] is the size the partial file was started with: a
     * different one now means the file changed on the server, and appending would corrupt it.
     */
    fun resumeDecision(partLen: Long, code: Int, contentRange: String?, contentLength: Long, storedTotal: Long = -1L): Resume = when {
        code == 206 -> {
            val cr = parseContentRange(contentRange)
            when {
                cr == null -> Resume.Fail("Server sent a partial response without a valid Content-Range", retryable = true)
                partLen > 0 && storedTotal > 0 && cr.total >= 0 && cr.total != storedTotal ->
                    Resume.Fail("Unexpected response (HTTP 206)", retryable = true) // the size changed
                cr.start == partLen -> Resume.Append(partLen, if (cr.total >= 0) cr.total else if (contentLength >= 0) partLen + contentLength else -1L)
                // A different range than asked for: can't append it; start over.
                else -> Resume.Fail("Server resumed at byte ${cr.start} instead of $partLen", retryable = true)
            }
        }
        code in 200..299 -> Resume.Restart(contentLength)
        code == 416 -> {
            val total = Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE).find(contentRange.orEmpty())?.groupValues?.get(1)?.toLongOrNull()
            if (partLen > 0 && total != null && total == partLen && (storedTotal <= 0 || total == storedTotal)) Resume.Complete
            else Resume.Fail("Server refused to resume (HTTP 416)", retryable = true)
        }
        code == 401 || code == 403 -> Resume.Fail("Access denied (HTTP $code)", retryable = false)
        code == 404 || code == 410 -> Resume.Fail("File not found (HTTP $code)", retryable = false)
        code in 500..599 || code == 408 || code == 429 -> Resume.Fail("Server error (HTTP $code)", retryable = true)
        else -> Resume.Fail("Unexpected response (HTTP $code)", retryable = false)
    }

    /**
     * Parses a request's `Range` header against a resource of [size] bytes. Returns (start, end inclusive, partial),
     * or null when the range can't be satisfied (answer 416). No / unparseable header = the whole resource.
     */
    fun parseRangeRequest(header: String?, size: Long): Triple<Long, Long, Boolean>? {
        if (size <= 0) return if (header == null) Triple(0L, -1L, false) else null
        val m = header?.let { Regex("""bytes\s*=\s*(\d*)\s*-\s*(\d*)""", RegexOption.IGNORE_CASE).find(it) }
            ?: return Triple(0L, size - 1, false)
        val a = m.groupValues[1]
        val b = m.groupValues[2]
        val aNum = if (a.isEmpty()) null else a.toLongOrNull() ?: return null
        val bNum = if (b.isEmpty()) null else b.toLongOrNull() ?: return null
        val (start, end) = when {
            aNum == null && bNum == null -> return null
            aNum == null -> maxOf(0L, size - bNum!!) to size - 1
            else -> aNum to minOf(size - 1, bNum ?: (size - 1))
        }
        if (start > end || start >= size) return null
        return Triple(start, end, true)
    }

    // endregion

    /** A web page (an error, a sign-in wall) sent with HTTP 200 where a video was asked for. */
    fun isWebPage(contentType: String?, head: ByteArray, length: Int): Boolean {
        if (contentType?.trim()?.startsWith("text/html", ignoreCase = true) != true) return false
        // Servers label files wrongly too: the body has to look like markup.
        val start = String(head, 0, minOf(length, 512), Charsets.ISO_8859_1).removePrefix("\u00EF\u00BB\u00BF").trimStart()
        return start.startsWith("<")
    }

    // region space, speed, ETA

    /** Free-space check before writing [remaining] more bytes, keeping a safety [reserve] free. */
    fun hasSpaceFor(remaining: Long, usable: Long, reserve: Long = 64L * 1024 * 1024): Boolean =
        remaining <= 0 || usable - reserve >= remaining

    /** Seconds left, or -1 when unknown / stalled. */
    fun etaSeconds(total: Long, done: Long, bytesPerSec: Long): Long {
        if (total <= 0 || bytesPerSec <= 0) return -1L
        val left = (total - done).coerceAtLeast(0L)
        return (left + bytesPerSec - 1) / bytesPerSec
    }

    /** "45s" / "12m" / "1h 05m" / "" when unknown. */
    fun formatEta(seconds: Long): String = when {
        seconds < 0 -> ""
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${(seconds + 30) / 60}m"
        seconds < 100 * 3600 -> String.format(Locale.US, "%dh %02dm", seconds / 3600, (seconds % 3600) / 60)
        else -> "> 4 days"
    }

    // endregion
}

/** Sliding-window transfer rate. Not thread-safe; the caller passes the clock (ms). */
class SpeedMeter(private val windowMs: Long = 5_000L) {
    private val times = ArrayDeque<Long>()
    private val totals = ArrayDeque<Long>()

    /** Records that [totalBytes] have been transferred so far at [nowMs]. */
    fun add(nowMs: Long, totalBytes: Long) {
        times.addLast(nowMs)
        totals.addLast(totalBytes)
        while (times.size > 2 && nowMs - times.first() > windowMs) {
            times.removeFirst()
            totals.removeFirst()
        }
    }

    fun reset() {
        times.clear()
        totals.clear()
    }

    /** Bytes per second over the window; 0 until two samples exist. */
    fun bytesPerSec(): Long {
        if (times.size < 2) return 0L
        val dt = times.last() - times.first()
        if (dt <= 0) return 0L
        return ((totals.last() - totals.first()).coerceAtLeast(0L) * 1000L / dt)
    }
}
