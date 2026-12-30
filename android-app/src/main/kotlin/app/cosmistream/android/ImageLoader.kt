package app.cosmistream.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.util.LruCache
import android.view.View
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Tiny poster/backdrop loader: reads the disk cache and decodes on [executor] (a small pool), downloads on its own
 * network threads, decodes to what the card shows, and keeps decoded bitmaps in an in-memory LRU cache sized to
 * 1/8 of the heap, shared by every loader of the same profile (Home and the YouTube screens).
 *
 * [get], [load] and [cancel] must be called on the main thread; callbacks are delivered on the main thread via [main].
 */
private const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/** Above this asked-for width an image is page art, which may be shown larger than asked for: never scaled. */
private const val MAX_SHRINK_WIDTH = 640
/** A focused TV card grows by this much. */
private const val FOCUS_POP = 1.17f

/**
 * The size to scale a decoded [w]×[h] image down to for a [reqW]×[reqH] card: still covering the focused card,
 * or null when it should stay as decoded (page art, unknown size, or too little to gain). Never upscales.
 */
internal fun shrunkSize(w: Int, h: Int, reqW: Int, reqH: Int): Pair<Int, Int>? {
    if (w <= 0 || h <= 0 || reqW <= 0 || reqH <= 0 || reqW > MAX_SHRINK_WIDTH) return null
    // By the width bucket the cache key is made of, so every request sharing an entry is covered.
    val cardW = widthStep(reqW)
    val cardH = reqH.toFloat() * cardW / reqW
    val scale = maxOf(cardW * FOCUS_POP / w, cardH * FOCUS_POP / h)
    if (scale >= 0.9f) return null
    return kotlin.math.ceil(w * scale).toInt() to kotlin.math.ceil(h * scale).toInt()
}

private fun widthStep(reqW: Int): Int = (reqW + 31) / 32 * 32

/** How much of the decoded-image cache a memory warning costs. */
internal enum class CacheTrim { NONE, HALF, ALL }

/**
 * For a [android.content.ComponentCallbacks2] level. "UI hidden" (Home button, YouTube, a picker, the screensaver) is
 * not a shortage: the posters are wanted again as soon as the app is back.
 */
internal fun cacheTrimFor(level: Int): CacheTrim = when {
    level >= 40 /* TRIM_MEMORY_BACKGROUND and worse */ -> CacheTrim.ALL
    level == 20 /* TRIM_MEMORY_UI_HIDDEN */ -> CacheTrim.HALF
    level >= 15 /* TRIM_MEMORY_RUNNING_CRITICAL */ -> CacheTrim.ALL
    level >= 10 /* TRIM_MEMORY_RUNNING_LOW */ -> CacheTrim.HALF
    else -> CacheTrim.NONE
}

/** A pending [ImageLoader.load]. */
internal interface ImageRequest {
    /** The callback won't run; a download or decode nobody else waits for is dropped. */
    fun cancel()

    /** Ahead of everything else still waiting. */
    fun prioritize()
}

private object FinishedRequest : ImageRequest {
    override fun cancel() = Unit
    override fun prioritize() = Unit
}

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
    private val downloads = NewestBatchFirst(android.os.SystemClock::elapsedRealtime)
    private val network = ThreadPoolExecutor(NETWORK_THREADS, NETWORK_THREADS, 10L, TimeUnit.SECONDS,
        LinkedBlockingQueue(), BgThreads.factory("cosmistream-image-net")).apply { allowCoreThreadTimeOut(true) }

    /** [shrunk] entries were scaled to one card, so a taller request for the same URL and width decodes again. */
    private class Entry(val bitmap: Bitmap, val shrunk: Boolean)

    private val cache = cacheFor(lite)

    /** One image being fetched, however many wait for it. */
    private inner class Flight(val id: String, val key: String, val url: String, val reqW: Int, val reqH: Int) {
        /** Main-thread only. */
        val waiters = ArrayList<Waiter>(1)
        @Volatile var cancelled = false
        @Volatile var ticket: NewestBatchFirst.Ticket? = null
        val targetW = bucket(reqW)
        val targetH = if (reqW > 0) (reqH.toLong() * targetW / reqW).toInt() else reqH
    }

    private inner class Waiter(val flight: Flight, val onResult: (Bitmap?) -> Unit, val target: Any?) : ImageRequest {
        override fun cancel() {
            if (target != null && targets[target] === this) targets.remove(target)
            if (!flight.waiters.remove(this) || flight.waiters.isNotEmpty()) return
            if (inFlight[flight.id] === flight) inFlight.remove(flight.id)
            flight.cancelled = true
            flight.ticket?.let { if (!waiting.remove(it)) downloads.remove(it) }
        }

        override fun prioritize() = boost(listOf(flight))
    }

    /** Main-thread only: requests in flight, so the same image is fetched once. */
    private val inFlight = HashMap<String, Flight>()

    /** Main-thread only: the request each target (usually a view) waits for. */
    private val targets = WeakHashMap<Any, Waiter>()

    /** Main-thread only: URLs that failed recently; retried after a short cooldown or [clearFailures]. */
    private val failed = HashMap<String, Long>()

    /** Dead artwork hosts are left alone for a while; after a Wi-Fi hiccup the posters still come back by themselves. */
    private val failureTtlMs = if (lite) 90_000L else 45_000L

    /** Narrow width steps: a copy scaled for a small card must not be handed to a larger one. */
    private fun key(url: String, reqW: Int) = url + "|" + widthStep(reqW)

    /** Width buckets for decoding (inSampleSize). */
    private fun bucket(reqW: Int): Int = when {
        reqW <= 200 -> 200
        reqW <= 400 -> 400
        reqW <= 800 || lite -> 800
        else -> 1600
    }

    fun get(url: String, reqW: Int): Bitmap? = cache.get(key(url, reqW))?.bitmap

    fun clearFailures() = failed.clear()

    /** Releases cached bitmaps under memory pressure (important on low-RAM Android TV boxes). */
    fun trimMemory(level: Int) {
        when (cacheTrimFor(level)) {
            CacheTrim.ALL -> cache.evictAll()
            CacheTrim.HALF -> cache.trimToSize(cache.maxSize() / 2)
            CacheTrim.NONE -> Unit
        }
    }

    /** [target] no longer wants its image (a recycled or discarded view). */
    fun cancel(target: Any) {
        targets[target]?.cancel()
    }

    /** Drops the requests of [root] and everything in it: a page that is closed for good. */
    fun cancelTree(root: View) {
        for (r in targets.entries.filter { isIn(it.key, root) }.map { it.value }) r.cancel()
    }

    /** The images waited for inside [root] (the focused row) go ahead of the rest. */
    fun prioritize(root: View) = boost(targets.entries.filter { isIn(it.key, root) }.map { it.value.flight })

    private fun isIn(target: Any, root: View): Boolean {
        var v: Any? = target as? View
        while (v is View) {
            if (v === root) return true
            v = v.parent
        }
        return false
    }

    private fun boost(flights: List<Flight>) {
        val tickets = flights.mapNotNull { it.ticket }
        // A ticket waits in at most one of the two lines.
        waiting.boost(tickets)
        downloads.boost(tickets)
    }

    /**
     * Loads [url]; [onResult] gets the bitmap, or null on failure. May call back synchronously on a cache hit.
     * With a [target] (the view that shows it) the request that target waited for before is cancelled.
     */
    fun load(url: String, reqW: Int, reqH: Int, target: Any? = null, onResult: (Bitmap?) -> Unit): ImageRequest {
        val previous = target?.let { targets.remove(it) }
        val request = start(url, reqW, reqH, target, onResult)
        // After the new one joined: the same image keeps its download.
        previous?.cancel()
        return request
    }

    private fun start(url: String, reqW: Int, reqH: Int, target: Any?, onResult: (Bitmap?) -> Unit): ImageRequest {
        val k = key(url, reqW)
        cache.get(k)?.let {
            if (!it.shrunk || shrunkCovers(it.bitmap, reqW, reqH)) { onResult(it.bitmap); return FinishedRequest }
        }
        failed[k]?.let { at ->
            if (android.os.SystemClock.elapsedRealtime() - at < failureTtlMs) { onResult(null); return FinishedRequest }
            failed.remove(k)
        }
        val id = "$k|$reqH"
        val joined = inFlight[id]
        val flight = joined ?: Flight(id, k, url, reqW, reqH).also { inFlight[id] = it }
        val waiter = Waiter(flight, onResult, target)
        flight.waiters += waiter
        if (target != null) targets[target] = waiter
        if (joined != null) return waiter
        try {
            flight.ticket = waiting.add { fromDisk(flight) }
            executor.execute { waiting.runNext() }
        } catch (e: RejectedExecutionException) {
            inFlight.remove(id)
            flight.waiters.clear()
            if (target != null) targets.remove(target)
            onResult(null)
            return FinishedRequest
        }
        return waiter
    }

    private fun shrunkCovers(bmp: Bitmap, reqW: Int, reqH: Int): Boolean =
        reqW <= 0 || reqH <= 0 || (bmp.width >= reqW && bmp.height >= reqH)

    /** Disk thread: the cached file, if it can answer; else on to the network. */
    private fun fromDisk(f: Flight) {
        if (f.cancelled) return
        val entry = runCatching {
            // metahub files some posters under the wrong IMDb id: IMDb's own poster for the id is preferred (ImdbPosters).
            // Not looked up yet: the network thread asks, and the metahub copy isn't shown in the meantime.
            val known = ImdbPosters.cachedForMetahub(f.url)
            if (known == null) null else cached(known.url ?: f.url, f)
        }.getOrNull()
        if (entry != null) deliver(f, entry) else toNetwork(f, null, 0)
    }

    private fun cached(url: String, f: Flight): Entry? {
        val d = disk ?: return null
        val bytes = d.get(url) ?: return null
        val entry = decode(bytes, f)
        if (entry == null) d.remove(url)
        return entry
    }

    private fun toNetwork(f: Flight, urls: List<String>?, from: Int) {
        val at = f.ticket ?: return
        if (executor.isShutdown || f.cancelled) return
        f.ticket = downloads.add(at) { fromNetwork(f, urls, from) }
        try { network.execute { downloads.runNext() } } catch (e: RejectedExecutionException) { deliver(f, null) }
    }

    /** Network thread: the first of [urls] that can be had (from disk, else downloaded); decoding goes back to disk's pool. */
    private fun fromNetwork(f: Flight, urls: List<String>?, from: Int) {
        if (f.cancelled || executor.isShutdown) return
        val candidates = urls ?: listOfNotNull(runCatching { ImdbPosters.forMetahub(f.url, userAgent) }.getOrNull(), f.url)
        for (i in from until candidates.size) {
            if (f.cancelled) return
            val url = candidates[i]
            val stored = disk?.get(url)
            val bytes = stored ?: runCatching { download(url, 8 * 1024 * 1024, f) }.getOrNull() ?: continue
            val at = f.ticket ?: return
            f.ticket = waiting.add(at) { decodeDownloaded(f, candidates, i, bytes, stored != null) }
            try { executor.execute { waiting.runNext() } } catch (e: RejectedExecutionException) { /* destroyed */ }
            return
        }
        deliver(f, null)
    }

    /** From the disk cache, else downloaded; only what really is an image is kept. */
    private fun decodeDownloaded(f: Flight, urls: List<String>, i: Int, bytes: ByteArray, fromDisk: Boolean) {
        if (f.cancelled) return
        val entry = runCatching { decode(bytes, f) }.getOrNull()
        if (entry == null) {
            // A broken cached file is downloaded again; a broken download gives way to the next address.
            if (fromDisk) disk?.remove(urls[i])
            toNetwork(f, urls, if (fromDisk) i else i + 1)
            return
        }
        if (!fromDisk) disk?.put(urls[i], bytes)
        deliver(f, entry)
    }

    private fun deliver(f: Flight, entry: Entry?) {
        main.post {
            if (inFlight[f.id] !== f) return@post // cancelled meanwhile
            inFlight.remove(f.id)
            if (entry != null) { cache.put(f.key, entry); failed.remove(f.key) } else failed[f.key] = android.os.SystemClock.elapsedRealtime()
            for (w in f.waiters.toList()) {
                if (w.target != null && targets[w.target] === w) targets.remove(w.target)
                w.onResult(entry?.bitmap)
            }
            f.waiters.clear()
        }
    }

    /**
     * Decoded straight to the size the card shows (one bitmap, not a full decode and then a scaled copy), and the GPU
     * upload is started here rather than in the first frame.
     */
    private fun decode(bytes: ByteArray, f: Flight): Entry? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= f.targetW && bounds.outHeight / (sample * 2) >= f.targetH) sample *= 2
        val w = bounds.outWidth / sample
        val size = shrunkSize(w, bounds.outHeight / sample, f.reqW, f.reqH)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (lite) inPreferredConfig = Bitmap.Config.RGB_565
            if (size != null) {
                inScaled = true
                inDensity = w
                inTargetDensity = size.first
            }
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        // The scaling densities above aren't the screen's: views would size the picture by them.
        if (size != null) bmp.density = android.content.res.Resources.getSystem().displayMetrics.densityDpi
        bmp.prepareToDraw()
        return Entry(bmp, size != null)
    }

    private fun download(url: String, maxBytes: Int, f: Flight): ByteArray {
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
                        if (f.cancelled) throw IllegalStateException("cancelled")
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

    private companion object {
        const val NETWORK_THREADS = 4

        /** Main-thread only: one cache per profile (their pixel formats differ). */
        private val caches = HashMap<Boolean, LruCache<String, Entry>>()

        private fun cacheFor(lite: Boolean): LruCache<String, Entry> = synchronized(caches) {
            caches.getOrPut(lite) {
                object : LruCache<String, Entry>(
                    (Runtime.getRuntime().maxMemory() / 1024L / (if (lite) 12L else 8L)).toInt()
                        .coerceIn(8 * 1024, if (lite) 40 * 1024 else 96 * 1024)
                ) {
                    override fun sizeOf(key: String, value: Entry): Int = (value.bitmap.byteCount / 1024).coerceAtLeast(1)
                }
            }
        }
    }
}
