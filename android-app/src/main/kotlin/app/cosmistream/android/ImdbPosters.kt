package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * IMDb's own poster for a title (port of Desktop's Artwork.imdbPoster): metahub files some posters under the wrong
 * IMDb id (tt2092588 Frozen Planet shows a Korean variety show), so metahub poster URLs are answered with the image
 * IMDb's suggestion API names for that id. Results are kept in memory and in a small file of their own ([init];
 * "-" = IMDb has none); a failed lookup isn't remembered, so it's tried again next run. Blocking; call off the main
 * thread.
 */
internal object ImdbPosters {
    /** images.metahub.space/poster/<size>/<tt>/img(.jpg) */
    val METAHUB_POSTER = Regex("""^https://images\.metahub\.space/poster/(small|medium|large)/(tt\d+)/img(?:\.jpg)?$""")
    private val V1 = Regex("""\._V1_.*\.jpg$""")
    private val memory = ConcurrentHashMap<String, String>()
    private val basicsMemory = ConcurrentHashMap<String, Basics>()
    private val kindMemory = ConcurrentHashMap<String, String>()
    @Volatile private var table: KvFile? = null
    /** Where the lookups were kept before [init]'s file; only read to move them. */
    @Volatile var store: SharedPreferences? = null

    private const val OLD_PREFS = "cosmistream_imdb_posters"
    private const val BASICS = "basics."
    private const val KIND = "kind."

    /** Once per process, from the application. Cheap: the file is read on first use (or by [preload]). */
    fun init(context: Context) {
        val app = context.applicationContext
        val old = { app.getSharedPreferences(OLD_PREFS, Context.MODE_PRIVATE) }
        table = KvFile(File(app.noBackupFilesDir, "imdb_lookups.tsv"),
            seed = { migrated(old().all) }, seeded = { old().edit().clear().apply() })
    }

    /** The old preferences' entries (posters as text, "mislinked." flags as booleans) as this file's. */
    fun migrated(old: Map<String, *>): Map<String, String> {
        val out = HashMap<String, String>(old.size)
        for ((k, v) in old) when (v) {
            is String -> out[k] = v
            true -> out[k] = "1"
        }
        return out
    }

    fun preload() { table?.get("") }

    fun flush() { table?.flush() }

    /** A yes/no remembered beside the posters (Cinemeta's mislinked ids). */
    fun flag(key: String): Boolean = table?.get(key) == "1"

    fun setFlag(key: String) { table?.put(key, "1") }

    /** What is already known for a metahub poster [url]: nothing (null), or IMDb's poster, or that IMDb has none. */
    class Known(val url: String?)

    /** Without the network: null when IMDb still has to be asked. Other URLs are known to have no replacement. */
    fun cachedForMetahub(url: String): Known? {
        val m = METAHUB_POSTER.matchEntire(url) ?: return Known(null)
        val id = m.groupValues[2]
        val known = memory[id] ?: table?.get(id)?.also { memory[id] = it } ?: return null
        return Known(sized(known, m.groupValues[1]))
    }

    /** The IMDb poster URL to load instead of metahub [url], or null (not a metahub poster, or IMDb has none). */
    fun forMetahub(url: String, userAgent: String): String? {
        val m = METAHUB_POSTER.matchEntire(url) ?: return null
        return poster(m.groupValues[2], m.groupValues[1], userAgent)
    }

    fun poster(id: String, size: String, userAgent: String): String? {
        var known = memory[id] ?: table?.get(id)
        if (known == null) {
            if (!lookup(id, userAgent)) return null
            known = memory[id] ?: return null
        }
        memory[id] = known
        return sized(known, size)
    }

    private fun sized(known: String, size: String): String? {
        if (known == "-") return null
        // Amazon image URLs take a resize directive before the extension: ..._V1_.jpg -> ..._V1_QL75_UY<h>_.jpg
        val h = when (size) { "small" -> 300; "large" -> 900; else -> 450 }
        return known.replace(V1, "._V1_QL75_UY${h}_.jpg")
    }

    /** IMDb's own name, year and image for a title id (suggestion API). */
    data class Basics(val name: String, val year: Int, val image: String?)

    private fun encode(b: Basics) = "${b.year}\t${b.image.orEmpty()}\t${b.name.replace('\t', ' ')}"

    fun decodeBasics(s: String): Basics? {
        val parts = s.split('\t', limit = 3)
        if (parts.size < 3 || parts[2].isEmpty()) return null
        return Basics(parts[2], parts[0].toIntOrNull() ?: 0, parts[1].ifEmpty { null })
    }

    /** [Basics] for [id] when already known, without the network. */
    fun cachedBasics(id: String): Basics? =
        basicsMemory[id] ?: table?.get(BASICS + id)?.let(::decodeBasics)?.also { basicsMemory[id] = it }

    /** [Basics] for [id], kept across runs; null when IMDb has none or can't be reached (then it is asked again). */
    fun basics(id: String, userAgent: String): Basics? {
        cachedBasics(id)?.let { return it }
        lookup(id, userAgent)
        return basicsMemory[id]
    }

    /** Whether IMDb lists [id] as a series; null when it can't be reached or doesn't say. Kept across runs. */
    fun isSeries(id: String, userAgent: String): Boolean? {
        val key = KIND + id
        val kind = table?.get(key) ?: kindMemory[id] ?: run {
            lookup(id, userAgent)
            kindMemory[id]
        }
        return kind?.let(::isSeriesKind)
    }

    /** IMDb's own kinds: "movie", "tvMovie", "short", "video", "tvSeries", "tvMiniSeries", "tvEpisode"... */
    fun isSeriesKind(kind: String): Boolean = kind == "tvSeries" || kind == "tvMiniSeries"

    /** One request answers both questions: the poster and the basics of [id] are remembered. False when it failed. */
    private fun lookup(id: String, userAgent: String): Boolean {
        try {
            val d = JSONObject(get("https://v3.sg.media-imdb.com/suggestion/x/$id.json", userAgent)).optJSONArray("d")
            var found = "-"
            var basics: Basics? = null
            if (d != null) {
                for (i in 0 until d.length()) {
                    val e = d.optJSONObject(i) ?: continue
                    if (e.optString("id") != id) continue
                    val image = e.optJSONObject("i")?.optString("imageUrl")?.takeIf { it.startsWith("https://") }
                    if (image != null && found == "-") found = image
                    val kind = e.optString("qid")
                    if (kind.isNotEmpty()) { kindMemory[id] = kind; table?.put(KIND + id, kind) }
                    val name = e.optString("l").trim()
                    if (basics == null && name.isNotEmpty()) basics = Basics(name, e.optInt("y", 0), image)
                }
            }
            memory[id] = found
            table?.put(id, found)
            basics?.let { basicsMemory[id] = it; table?.put(BASICS + id, encode(it)) }
            return true
        } catch (e: Exception) {
            return false
        }
    }

    private fun get(url: String, userAgent: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            return conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 512 * 1024) break
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } finally {
            conn.disconnect()
        }
    }
}
