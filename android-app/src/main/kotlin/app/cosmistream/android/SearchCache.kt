package app.cosmistream.android

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/**
 * What the source searches of a title or episode found (memory only), so opening it again or coming back from the
 * player doesn't search again. A page rebuilt while a search runs waits for that search instead of starting another.
 */
internal class SearchCache(private val max: Int = 300, private val now: () -> Long = System::currentTimeMillis) {
    private class Found(val until: Long, val value: Any)
    private val found = ConcurrentHashMap<String, Found>()
    private val running = ConcurrentHashMap<String, FutureTask<Any>>()
    @Volatile private var round = 0

    /** Blocking. [keepMs] says how long an answer stays good; a failure or a cancelled search is never kept. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(key: String, keepMs: (T) -> Long, search: () -> T): T {
        found[key]?.takeIf { now() < it.until }?.let { return it.value as T }
        val startedIn = round
        val mine = FutureTask<Any> {
            search().also { value ->
                val until = now() + keepMs(value)
                synchronized(this) { if (startedIn == round) keep(key, Found(until, value)) }
            }
        }
        val other = running.putIfAbsent(key, mine)
        if (other == null) try { mine.run() } finally { running.remove(key, mine) }
        try {
            return (other ?: mine).get() as T
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    /** A list: an empty one, which may only mean a site didn't answer, is asked again after a few minutes. */
    fun <T> list(key: String, keepMs: Long = PAGES_MS, search: () -> List<T>): List<T> =
        get(key, { if (it.isEmpty()) minOf(EMPTY_MS, keepMs) else keepMs }, search)

    private fun keep(key: String, value: Found) {
        val t = now()
        found.entries.removeIf { t >= it.value.until }
        if (found.size >= max) found.entries.minByOrNull { it.value.until }?.let { found.remove(it.key) }
        found[key] = value
    }

    /** The running searches were cancelled: what they still return may be cut short, and nobody waits for them. */
    fun cancelled() = synchronized(this) {
        round++
        running.clear()
    }

    fun clear() {
        cancelled()
        found.clear()
    }

    companion object {
        /** Pages and torrents stay good; plugin links carry tokens that run out. */
        const val PAGES_MS = 3 * 60 * 60_000L
        const val LINKS_MS = 60 * 60_000L
        const val EMPTY_MS = 5 * 60_000L
    }
}
