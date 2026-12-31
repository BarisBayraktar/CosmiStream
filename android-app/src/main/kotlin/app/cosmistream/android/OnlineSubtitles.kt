package app.cosmistream.android

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Online subtitles from Stremio subtitle add-ons: the built-in OpenSubtitles v3 add-on plus every installed add-on whose
 * manifest lists the `subtitles` resource. All calls block: run them off the main thread.
 */
internal object OnlineSubtitles {
    const val KEY_PREFERRED = "subs_preferred_langs"
    const val KEY_AUTO = "subs_auto_online"
    const val KEY_MAX = "subs_max_per_lang"
    const val KEY_BUILTIN = "subs_builtin_opensubs"
    private const val MAX_SUB_BYTES = 6 * 1024 * 1024
    private const val CACHE_DIR = "online-subs"
    private const val CACHE_MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000

    class Addon(val manifestUrl: String, val name: String)

    class Result(val subtitles: List<OnlineSubtitle>, val errors: List<String>, val addons: Int)

    /** Manifest url -> (has subtitles, name); per process, so installing an add-on is picked up on the next launch / check. */
    private val manifestCache = HashMap<String, Pair<Boolean, String>>()

    fun preferred(prefs: SharedPreferences): List<String> = SubtitlesCore.decodePreferred(prefs.getString(KEY_PREFERRED, null))

    fun autoLoad(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_AUTO, true)

    /**
     * Settings → Subtitles → Preferred Languages as track codes, 3- and 2-letter ("tur", "tr", "eng", "en"): the
     * players pick the file's own subtitle track in the first of them. Empty when none are set.
     */
    fun trackLanguages(ctx: android.content.Context): List<String> =
        runCatching { AudioLanguages.withTwoLetter(preferred(SplitPrefs.open(ctx))) }.getOrDefault(emptyList())

    fun maxPerLanguage(prefs: SharedPreferences): Int = prefs.getInt(KEY_MAX, SubtitlesCore.DEFAULT_MAX_PER_LANGUAGE)

    fun builtInEnabled(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_BUILTIN, true)

    internal fun gunzipCapped(bytes: ByteArray, max: Int): ByteArray =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { gz ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = gz.read(buf)
                if (n < 0) break
                if (out.size() + n > max) throw IOException("Response too large")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }

    private fun get(url: String, userAgent: String, maxBytes: Int): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Accept-Encoding", "gzip")
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val bytes = conn.inputStream.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("Response too large")
                }
                out.toByteArray()
            }
            // Gzip either from Content-Encoding or a gzipped file (some subtitle hosts serve .gz).
            return if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                gunzipCapped(bytes, maxBytes * 8) // text packs well, but not without end
            } else bytes
        } finally {
            conn.disconnect()
        }
    }

    /** The add-ons to ask: built-in OpenSubtitles v3 (when enabled) and installed add-ons with the subtitles resource. */
    fun addons(prefs: SharedPreferences, customAddonUrls: Collection<String>, userAgent: String): List<Addon> {
        val out = ArrayList<Addon>()
        if (builtInEnabled(prefs)) out += Addon(SubtitlesCore.OPENSUBTITLES_V3, SubtitlesCore.OPENSUBTITLES_NAME)
        for (url in customAddonUrls.sorted()) {
            if (url.trim().equals(SubtitlesCore.OPENSUBTITLES_V3, ignoreCase = true)) continue
            val info = synchronized(manifestCache) { manifestCache[url] } ?: runCatching {
                val m = JSONObject(String(get(url, userAgent, 1024 * 1024), Charsets.UTF_8))
                SubtitlesCore.manifestHasSubtitles(m) to SubtitlesCore.manifestName(m, android.net.Uri.parse(url).host ?: "add-on")
            }.getOrNull()?.also { synchronized(manifestCache) { manifestCache[url] = it } }
            if (info != null && info.first) out += Addon(url, info.second)
        }
        return out
    }

    /** Asks every add-on for [type] / [videoId] ("tt…" or "tt…:S:E"); add-ons that fail are listed in [Result.errors]. */
    fun search(addons: List<Addon>, type: String, videoId: String, extra: Map<String, String>, userAgent: String): Result {
        val subs = ArrayList<OnlineSubtitle>()
        val errors = ArrayList<String>()
        for (a in addons) {
            runCatching {
                val body = JSONObject(String(get(SubtitlesCore.requestUrl(a.manifestUrl, type, videoId, extra), userAgent, 4 * 1024 * 1024), Charsets.UTF_8))
                subs += SubtitlesCore.parseResponse(body, a.name)
            }.onFailure { errors += "${a.name} (${it.message ?: it.javaClass.simpleName})" }
        }
        return Result(subs, errors, addons.size)
    }

    /** Downloads [sub] into the app cache (reused when already there) and returns the file for `sub-add`. */
    fun download(ctx: Context, sub: OnlineSubtitle, userAgent: String): File {
        val dir = File(ctx.cacheDir, CACHE_DIR).apply { mkdirs() }
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { if (now - it.lastModified() > CACHE_MAX_AGE_MS) it.delete() }
        val name = MessageDigest.getInstance("SHA-1").digest(sub.url.toByteArray()).joinToString("") { "%02x".format(it) }
        dir.listFiles()?.firstOrNull { it.name.startsWith("$name.") && it.length() > 0 }?.let { return it }
        val bytes = get(sub.url, userAgent, MAX_SUB_BYTES)
        if (bytes.isEmpty()) throw IOException("Empty subtitle file")
        val head = String(bytes.copyOf(minOf(bytes.size, 64)), Charsets.UTF_8)
        val file = File(dir, "$name.${SubtitlesCore.extensionFor(head, sub.url)}")
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) { tmp.delete(); throw IOException("Couldn't save the subtitle") }
        return file
    }

    /**
     * Copies a downloaded subtitle to the shared Download/CosmiStream folder (before Android 10 the app's own movie
     * folder, which needs no permission) as [name] plus its type. Returns where it is. Blocking.
     */
    fun saveToDownloads(ctx: Context, from: File, name: String): String {
        val file = (DownloadMath.sanitizeFileName(name) ?: "Subtitle") + "." + from.extension
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = Downloads.baseDir(ctx).apply { mkdirs() }
            return from.copyTo(File(dir, file), overwrite = true).path
        }
        val folder = Environment.DIRECTORY_DOWNLOADS + "/CosmiStream"
        val cr = ctx.contentResolver
        // No type a subtitle has is known to every Android version, and a wrong one gets an extension added.
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        }
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Couldn't create the file")
        try {
            (cr.openOutputStream(uri) ?: throw IOException("Couldn't create the file")).use { out -> from.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            runCatching { cr.delete(uri, null, null) }
            throw e
        }
        return "$folder/$file"
    }
}
