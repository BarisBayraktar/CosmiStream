package app.cosmistream.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Local media for the player: content:// URIs (Storage Access Framework, "Open with"), file:// paths and the shared
 * loopback server used when mpv can't take a file descriptor.
 *
 * mpv can't open content:// URIs itself. Like mpv-android, we hand it the file descriptor of the opened document as
 * `fdclose://<fd>` (mpv's stream_file reads, seeks and finally closes it). When that fails (a provider that only
 * gives a pipe, a non-seekable fd …) the player falls back to [server], which streams the URI with Range support.
 */
object LocalMedia {
    private const val TAG = "CosmiStreamLocal"

    /** Process-wide loopback server (content fallback, torrent downloads played while downloading). */
    val server: LoopbackHttpServer by lazy { LoopbackHttpServer("cosmistream-local") }

    val VIDEO_MIME_TYPES = arrayOf(
        "video/*", "video/x-matroska", "application/x-matroska", "video/webm", "video/mp4",
        "video/x-msvideo", "video/quicktime", "video/mp2t",
        // FLAC plays too; providers name it in any of these ways.
        "audio/flac", "audio/x-flac", "application/x-flac"
    )

    fun isContent(url: String?): Boolean = url?.startsWith("content://", ignoreCase = true) == true
    fun isFile(url: String?): Boolean = url?.startsWith("file://", ignoreCase = true) == true

    /** Display name from the provider (OpenableColumns), else the last path segment. */
    fun displayName(ctx: Context, uri: Uri): String {
        if (uri.scheme.equals("content", true)) {
            runCatching {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        }
        return Uri.decode(uri.lastPathSegment ?: "").substringAfterLast('/').ifBlank { "Video" }
    }

    /** Size in bytes, or -1. */
    fun size(ctx: Context, uri: Uri): Long {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
        }
        return runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L
    }

    /** Keeps read access to a picked document across restarts; false when the provider didn't offer it. */
    fun persistRead(ctx: Context, uri: Uri): Boolean = try {
        ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (e: SecurityException) {
        false
    }

    fun releaseRead(ctx: Context, uri: Uri) {
        runCatching { ctx.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /**
     * What to give mpv for [url]: content:// becomes `fdclose://<fd>` (or, with [viaHttp], a loopback URL),
     * file:// becomes a path, anything else is returned unchanged. Null when the document can't be opened.
     * Call on the main thread right before loadfile: each fdclose:// URL is good for one open.
     */
    fun mpvUrl(ctx: Context, url: String, viaHttp: Boolean): String? {
        if (isFile(url)) return Uri.parse(url).path
        if (!isContent(url)) return url
        val uri = Uri.parse(url)
        // Without a loopback server (network permission revoked) the descriptor is still the way to the file.
        if (viaHttp) return publish(ctx, uri) ?: fdUrl(ctx, uri)
        return fdUrl(ctx, uri) ?: publish(ctx, uri)
    }

    private fun fdUrl(ctx: Context, uri: Uri): String? = try {
        // detachFd: mpv owns (and closes) it now.
        ctx.contentResolver.openFileDescriptor(uri, "r")?.let { "fdclose://${it.detachFd()}" }
    } catch (e: Exception) {
        Log.w(TAG, "openFileDescriptor failed for ${LogRedact.url(uri.toString())}: ${LogRedact.text(e.message)}")
        null
    }

    /** A loopback URL for a content:// document (what a cast relay can read), or null when there is none. */
    fun httpUrl(ctx: Context, url: String): String? = publish(ctx, Uri.parse(url))

    /** Opens a subtitle document for mpv's sub-add (fdclose://), or null. */
    fun subtitleFd(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.let { "fdclose://${it.detachFd()}" }
    } catch (e: Exception) {
        null
    }

    /**
     * Fallback for sub-add: copies a (small) subtitle document into the cache under its own name, so mpv can also
     * detect the format from the extension. Null when it's too large or unreadable.
     */
    fun copySubtitle(ctx: Context, uri: Uri, maxBytes: Long = 20L * 1024 * 1024): File? = try {
        val name = DownloadMath.sanitizeFileName(displayName(ctx, uri)) ?: "subtitle.srt"
        val dir = File(ctx.cacheDir, "subtitles").apply { mkdirs() }
        val out = File(dir, name)
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("too large")
                    o.write(buf, 0, n)
                }
            }
        } ?: throw IOException("no stream")
        out
    } catch (e: Exception) {
        null
    }

    /** Null when the document can't be served: unreadable, or no loopback socket (network permission revoked). */
    private fun publish(ctx: Context, uri: Uri): String? = runCatching {
        val app = ctx.applicationContext
        val len = size(app, uri)
        if (len <= 0) return null
        val name = displayName(app, uri)
        server.publish(name, ContentSource(app, uri, len, TorrentStreamer.mimeFor(name)))
    }.getOrNull()

    /** A content:// document as a seekable source: positional reads on its fd, else a skipped input stream. */
    private class ContentSource(private val ctx: Context, private val uri: Uri, override val length: Long, override val mime: String) :
        LoopbackHttpServer.Source {
        override fun openAt(pos: Long, clientAlive: () -> Boolean): InputStream {
            val pfd: ParcelFileDescriptor? = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            if (pfd != null) {
                val fis = ParcelFileDescriptor.AutoCloseInputStream(pfd)
                val seeked = runCatching { fis.channel.position(pos); true }.getOrDefault(false)
                if (seeked) return fis
                runCatching { fis.close() }
            }
            val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Can't open $uri")
            var left = pos
            while (left > 0) {
                val skipped = input.skip(left)
                if (skipped <= 0) {
                    if (input.read() < 0) break
                    left--
                } else {
                    left -= skipped
                }
            }
            return input
        }
    }
}
