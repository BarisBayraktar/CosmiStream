package app.cosmistream.android

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Which films are in cinemas now, for the badge on posters (the desktop's InCinemas.java is the same rule). Cinemeta
 * only knows a film's date, which for many is the day it came to a streaming service; Trakt's public list of releases
 * says which kind each one was. It is asked only about films whose date is near today; its answers are kept on disk.
 */
internal object InCinemas {
    /** How long a film counts as in cinemas after it opened. */
    const val RUN_DAYS = 45L
    /** Cinemeta's date can be the streaming one, some weeks after the cinemas' or before the film opens elsewhere. */
    private const val ASK_BEFORE_DAYS = 75L
    private const val ASK_AHEAD_DAYS = 45L
    private const val REFRESH_DAYS = 3L

    /** One film: the day its cinema run started (null: it had none) and the day this was asked. */
    private class Entry(val opened: LocalDate?, val asked: LocalDate)

    /** Set once at start-up; null keeps the answers in memory only. */
    @Volatile var file: File? = null
    @Volatile private var loaded = false
    private val known = ConcurrentHashMap<String, Entry>()
    // Main thread only: films asked about in this run, and the cards waiting for an answer.
    private val asked = HashSet<String>()
    private val waiting = HashMap<String, MutableList<() -> Unit>>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val pool by lazy {
        ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, LinkedBlockingQueue(), BgThreads.factory("in-cinemas"))
            .apply { allowCoreThreadTimeOut(true) }
    }

    /**
     * Main thread. True when the film ([released]: its date from Cinemeta) is known to be in cinemas. Never blocks: an
     * unknown one is looked up with the Trakt app [clientId], and [onShowing] runs later if it turns out to be.
     */
    fun showing(id: String, released: String?, clientId: String?, onShowing: () -> Unit): Boolean {
        val date = day(released) ?: return false
        val today = LocalDate.now()
        if (!worthAsking(date, today)) return false
        val e = if (loaded) known[id] else null
        if (e == null || stale(e, today)) {
            if (clientId != null && asked.add(id)) {
                waiting[id] = ArrayList()
                pool.execute { ask(id, clientId) }
            }
        }
        if (e != null && running(e.opened, today)) return true
        waiting[id]?.add(onShowing)
        return false
    }

    private fun stale(e: Entry, today: LocalDate) = e.asked.plusDays(REFRESH_DAYS).isBefore(today)

    fun worthAsking(released: LocalDate, today: LocalDate): Boolean =
        !released.isBefore(today.minusDays(ASK_BEFORE_DAYS)) && !released.isAfter(today.plusDays(ASK_AHEAD_DAYS))

    fun running(opened: LocalDate?, today: LocalDate): Boolean =
        opened != null && !opened.isAfter(today) && opened.isAfter(today.minusDays(RUN_DAYS))

    /**
     * The day a film opened in cinemas, from Trakt's list of releases: in [country], else in the US, else where it was
     * first. Null when it had no cinema release, or could be streamed or bought before one: a few cinemas show a
     * streaming service's film too.
     */
    fun opened(releases: JSONArray, country: String): LocalDate? {
        var home: LocalDate? = null
        var us: LocalDate? = null
        var first: LocalDate? = null
        var atHome: LocalDate? = null
        for (i in 0 until releases.length()) {
            val r: JSONObject = releases.optJSONObject(i) ?: continue
            val d = day(r.optString("release_date")) ?: continue
            when (r.optString("release_type")) {
                "theatrical", "limited" -> {
                    val c = r.optString("country")
                    first = earlier(first, d)
                    if (c.equals("us", ignoreCase = true)) us = earlier(us, d)
                    if (c.equals(country, ignoreCase = true)) home = earlier(home, d)
                }
                "digital", "physical", "tv" -> atHome = earlier(atHome, d)
                // else: premieres, at festivals
            }
        }
        if (first == null || (atHome != null && !first.isBefore(atHome))) return null
        return home ?: us ?: first
    }

    private fun earlier(a: LocalDate?, b: LocalDate): LocalDate = if (a == null || b.isBefore(a)) b else a

    private fun day(s: String?): LocalDate? =
        if (s == null || s.length < 10) null else runCatching { LocalDate.parse(s.substring(0, 10)) }.getOrNull()

    private fun ask(id: String, clientId: String) {
        load()
        val today = LocalDate.now()
        val have = known[id]
        if (have == null || stale(have, today)) {
            // A failure is asked again next run.
            runCatching { known[id] = Entry(opened(fetch(id, clientId), Locale.getDefault().country), today) }
            if (pool.queue.isEmpty()) save()
        }
        val yes = running(known[id]?.opened, today)
        main.post { waiting.remove(id)?.let { cards -> if (yes) cards.forEach { it() } } }
    }

    private fun fetch(id: String, clientId: String): JSONArray {
        val conn = URL("${Trakt.API}/movies/$id/releases/").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "CosmiStream/" + BuildConfig.VERSION_NAME)
            conn.setRequestProperty("trakt-api-version", "2")
            conn.setRequestProperty("trakt-api-key", clientId)
            val code = conn.responseCode
            if (code == 404) return JSONArray() // not a film Trakt knows
            if (code != 200) throw IOException("HTTP $code")
            return JSONArray(conn.inputStream.use { String(it.readCapped(1024 * 1024), Charsets.UTF_8) })
        } finally {
            conn.disconnect()
        }
    }

    // Kept on disk: "id<TAB>opened or -<TAB>asked".

    @Synchronized private fun load() {
        if (loaded) return
        val old = LocalDate.now().minusDays(ASK_BEFORE_DAYS + ASK_AHEAD_DAYS)
        runCatching {
            file?.takeIf { it.isFile }?.forEachLine { line ->
                val p = line.split('\t')
                val on = if (p.size == 3) day(p[2]) else null
                if (on != null && on.isAfter(old)) known.putIfAbsent(p[0], Entry(day(p[1]), on))
            }
        }
        loaded = true
    }

    @Synchronized private fun save() {
        val f = file ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(known.entries.joinToString("") { (id, e) -> "$id\t${e.opened ?: "-"}\t${e.asked}\n" })
            tmp.renameTo(f)
        }
    }
}
