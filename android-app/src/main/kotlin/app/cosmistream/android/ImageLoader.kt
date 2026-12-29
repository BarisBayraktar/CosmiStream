package app.cosmistream.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/**
 * Tiny poster/backdrop loader: downloads on [executor], decodes downsampled (inSampleSize) to roughly the
 * requested size, and keeps decoded bitmaps in an in-memory LRU cache sized to 1/8 of the heap.
 *
 * [get] and [load] must be called on the main thread; callbacks are delivered on the main thread via [main].
 */
private const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

internal class ImageLoader(
    private val executor: ExecutorService,
    private val main: Handler,
    private val userAgent: String,
    /**
     * Lite mode (slow TV boxes): 16-bit colour (half the memory of ARGB_8888), at most 800 px wide, a smaller
     * cache. Posters and backdrops look the same from the sofa; decoding and memory drop to about a quarter.
     */
    private val lite: Boolean = false,
    private val disk: ImageDiskCache? = null
) {
    private val waiting = NewestBatchFirst(android.os.SystemClock::elapsedRealtime)

    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / (if (lite) 12L else 8L)).toInt()
            .coerceIn(8 * 1024, if (lite) 40 * 1024 else 96 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    /** Main-thread only: requests in flight, so the same image is fetched once. */
    private val inFlight = HashMap<String, MutableList<(Bitmap?) -> Unit>>()

    /** Main-thread only: URLs that failed recently; retried after a short cooldown or [clearFailures]. */
    private val failed = HashMap<String, Long>()

    /** Dead artwork hosts are left alone for a while; after a Wi-Fi hiccup the posters still come back by themselves. */
    private val failureTtlMs = if (lite) 90_000L else 45_000L

    private fun key(url: String, reqW: Int) = url + "|" + bucket(reqW)

    /** Width buckets so a poster requested at slightly different sizes shares one cache entry. */
    private fun bucket(reqW: Int): Int = when {
        reqW <= 200 -> 200
        reqW <= 400 -> 400
        reqW <= 800 || lite -> 800
        else -> 1600
    }

    fun get(url: String, reqW: Int): Bitmap? = cache.get(key(url, reqW))

    fun clearFailures() = failed.clear()

    /** Releases cached bitmaps under memory pressure (important on low-RAM Android TV boxes). */
    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> cache.evictAll()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> cache.trimToSize(cache.maxSize() / 2)
        }
    }

    /** Loads [url]; [onResult] gets the bitmap, or null on failure. May call back synchronously on a cache hit. */
    fun load(url: String, reqW: Int, reqH: Int, onResult: (Bitmap?) -> Unit) {
        val k = key(url, reqW)
        cache.get(k)?.let { onResult(it); return }
        failed[k]?.let { at ->
            if (android.os.SystemClock.elapsedRealtime() - at < failureTtlMs) { onResult(null); return }
            failed.remove(k)
        }
        inFlight[k]?.let { it += onResult; return }
        inFlight[k] = mutableListOf(onResult)
        val targetW = bucket(reqW)
        val targetH = if (reqW > 0) (reqH.toLong() * targetW / reqW).toInt() else reqH
        try {
            waiting.add {
                val bmp = runCatching { fetch(url, targetW, targetH) }.getOrNull()
                main.post {
                    if (bmp != null) { cache.put(k, bmp); failed.remove(k) } else failed[k] = android.os.SystemClock.elapsedRealtime()
                    val callbacks = inFlight.remove(k).orEmpty()
                    for (cb in callbacks) cb(bmp)
                }
            }
            executor.execute { waiting.runNext() }
        } catch (e: RejectedExecutionException) {
            inFlight.remove(k)
            onResult(null)
        }
    }

    private fun fetch(url: String, reqW: Int, reqH: Int): Bitmap? {
        // metahub files some posters under the wrong IMDb id: prefer IMDb's own poster for the id (ImdbPosters).
        ImdbPosters.forMetahub(url, userAgent)?.let { imdb ->
            runCatching { read(imdb, reqW, reqH) }.getOrNull()?.let { return it }
        }
        return read(url, reqW, reqH)
    }

    /** From the disk cache, else downloaded; only what really is an image is kept. */
    private fun read(url: String, reqW: Int, reqH: Int): Bitmap? {
        disk?.get(url)?.let { bytes ->
            decode(bytes, reqW, reqH)?.let { return it }
            disk.remove(url)
        }
        val bytes = download(url, 8 * 1024 * 1024)
        return decode(bytes, reqW, reqH)?.also { disk?.put(url, bytes) }
    }

    private fun decode(bytes: ByteArray, reqW: Int, reqH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (lite) inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun download(url: String, maxBytes: Int): ByteArray {
        var current = url
        // Follows up to 3 redirects manually so an http <-> https hop (which HttpURLConnection refuses) still works.
        repeat(4) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                // Fandom's image server (wiki logos) refuses clients that aren't browsers.
                setRequestProperty("User-Agent", if (current.startsWith("https://static.wikia.nocookie.net/")) BROWSER_UA else userAgent)
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("HTTP $code")
                    current = URL(URL(current), loc).toString()
                    if (!current.startsWith("https://") && !current.startsWith("http://")) throw IllegalStateException("bad redirect")
                    return@repeat
                }
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val contentLength = conn.contentLengthLong
                if (contentLength > maxBytes) throw IllegalStateException("image too large")
                return conn.inputStream.use { input ->
                    val initial = when {
                        contentLength in 1..maxBytes.toLong() -> contentLength.toInt()
                        lite -> 128 * 1024
                        else -> 256 * 1024
                    }
                    val out = ByteArrayOutputStream(initial)
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > maxBytes) throw IllegalStateException("image too large")
                    }
                    out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("too many redirects")
    }
}
