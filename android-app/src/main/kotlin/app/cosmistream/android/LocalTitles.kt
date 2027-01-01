package app.cosmistream.android

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Titles as shown on screen, in the metadata language ("Arka Sokaklar" for Cinemeta's "Back Streets"), by IMDb id.
 * Only for display: stream searches, trackers and saved records keep the English title. The titles asked for within a
 * moment go to Wikidata in one request; found ones are kept on disk, "nothing found" only until the app restarts.
 */
internal object LocalTitles {
    private const val BATCH = 80
    private const val MAX_STORED = 6000
    private val IMDB = Regex("""tt\d+""")

    /** "id|lang" -> title; "" when there is none. */
    private val titles = ConcurrentHashMap<String, String>()
    /** The English title of films Cinemeta names by their original one, by [MultiLangTitles.englishKey]. */
    private val english = ConcurrentHashMap<String, String>()
    private class Asker(val title: String, val onFound: (String) -> Unit)
    private val waiting = HashMap<String, MutableList<Asker>>() // guarded by itself
    private val loaded = HashSet<String>() // worker thread only
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val worker by lazy {
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "cosmistream-titles").apply { isDaemon = true } }
    }

    fun applies(id: String, lang: String): Boolean = lang.isNotEmpty() && lang != "en" && IMDB.matches(id)

    /** The known title, or null (none, or not looked up yet). [lang] is ISO 639-1. */
    fun cached(id: String, lang: String): String? =
        if (lang.isEmpty() || lang == "en") null else titles["$id|$lang"]?.ifEmpty { null }

    /** What to show for [title]: the [cached] title, else the English one if [title] is a foreign original. */
    fun shown(id: String, lang: String, title: String): String? = cached(id, lang)
        ?: if (applies(id, lang)) english[MultiLangTitles.englishKey(id, title)] else null

    /** A title found elsewhere (TMDB, TVmaze), when Wikidata has none; kept on disk too when [dir] is given. */
    fun put(id: String, lang: String, title: String, dir: File? = null) {
        titles["$id|$lang"] = title
        if (dir != null) worker.execute {
            if (loaded.add(lang)) load(dir, lang) // before saving: the file is written whole
            save(dir, lang)
        }
    }

    /** Looks [id] up unless that was done already; [onFound] runs on the main thread, only when [shown] has a title. */
    fun request(dir: File, id: String, lang: String, title: String, onFound: (String) -> Unit) {
        if (!applies(id, lang) || titles.containsKey("$id|$lang")) return
        val first = synchronized(waiting) {
            val wasEmpty = waiting.isEmpty()
            waiting.getOrPut("$id|$lang") { ArrayList() } += Asker(title, onFound)
            wasEmpty
        }
        if (first) worker.schedule({ runCatching { drain(dir) } }, 120, TimeUnit.MILLISECONDS)
    }

    private fun drain(dir: File) {
        val asked = synchronized(waiting) { HashMap(waiting).also { waiting.clear() } }
        for ((lang, keys) in asked.keys.groupBy { it.substringAfter('|') }) {
            if (loaded.add(lang)) load(dir, lang)
            deliver(asked, keys)
            var changed = false
            for (chunk in keys.filterNot { titles.containsKey(it) }.chunked(BATCH)) {
                // Unreachable: not remembered, the next card that shows the title asks again.
                val found = MultiLangTitles.labels(chunk.map { it.substringBefore('|') }, lang, english) ?: break
                for (key in chunk) titles.putIfAbsent(key, found[key.substringBefore('|')].orEmpty()) // put() came first: keep it
                changed = changed || found.isNotEmpty()
                deliver(asked, chunk)
            }
            if (changed) save(dir, lang)
        }
    }

    private fun deliver(asked: MutableMap<String, MutableList<Asker>>, keys: List<String>) {
        val ready = keys.filter { titles.containsKey(it) }.flatMap { k ->
            asked.remove(k).orEmpty().mapNotNull { a ->
                shown(k.substringBefore('|'), k.substringAfter('|'), a.title)?.let { a.onFound to it }
            }
        }
        if (ready.isNotEmpty()) main.post { for ((onFound, title) in ready) onFound(title) }
    }

    private fun file(dir: File, lang: String) = File(dir, "titles-$lang.json")

    private fun load(dir: File, lang: String) {
        runCatching {
            val o = JSONObject(file(dir, lang).takeIf { it.exists() }?.readText() ?: return)
            for (id in o.keys()) titles.putIfAbsent("$id|$lang", o.getString(id))
        }
    }

    private fun save(dir: File, lang: String) {
        runCatching {
            val o = JSONObject()
            titles.entries.asSequence().filter { it.value.isNotEmpty() && it.key.endsWith("|$lang") }.take(MAX_STORED)
                .forEach { o.put(it.key.substringBefore('|'), it.value) }
            val tmp = File(dir, "titles-$lang.json.tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(file(dir, lang))
        }
    }
}
