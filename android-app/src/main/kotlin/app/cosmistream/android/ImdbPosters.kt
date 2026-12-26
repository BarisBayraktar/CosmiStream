package app.cosmistream.android

import android.content.SharedPreferences
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * IMDb's own poster for a title (port of Desktop's Artwork.imdbPoster): metahub files some posters under the wrong
 * IMDb id (tt2092588 Frozen Planet shows a Korean variety show), so metahub poster URLs are answered with the image
 * IMDb's suggestion API names for that id. Results are kept in memory and in [store] ("-" = IMDb has none); a
 * failed lookup isn't remembered, so it's tried again next run. Blocking; call off the main thread.
 */
internal object ImdbPosters {
    /** images.metahub.space/poster/<size>/<tt>/img(.jpg) */
    val METAHUB_POSTER = Regex("""^https://images\.metahub\.space/poster/(small|medium|large)/(tt\d+)/img(?:\.jpg)?$""")
    private val V1 = Regex("""\._V1_.*\.jpg$""")
    private val memory = ConcurrentHashMap<String, String>()
    @Volatile var store: SharedPreferences? = null

    /** The IMDb poster URL to load instead of metahub [url], or null (not a metahub poster, or IMDb has none). */
    fun forMetahub(url: String, userAgent: String): String? {
        val m = METAHUB_POSTER.matchEntire(url) ?: return null
        return poster(m.groupValues[2], m.groupValues[1], userAgent)
    }

    fun poster(id: String, size: String, userAgent: String): String? {
        var known = memory[id] ?: store?.getString(id, null)
        if (known == null) {
            known = try {
                val body = get("https://v3.sg.media-imdb.com/suggestion/x/$id.json", userAgent)
                val d = JSONObject(body).optJSONArray("d")
                var found = "-"
                if (d != null) {
                    for (i in 0 until d.length()) {
                        val e = d.optJSONObject(i) ?: continue
                        if (e.optString("id") != id) continue
                        val u = e.optJSONObject("i")?.optString("imageUrl").orEmpty()
                        if (u.startsWith("https://")) { found = u; break }
                    }
                }
                store?.edit()?.putString(id, found)?.apply()
                found
            } catch (e: Exception) {
                return null
            }
        }
        memory[id] = known
        if (known == "-") return null
        // Amazon image URLs take a resize directive before the extension: ..._V1_.jpg -> ..._V1_QL75_UY<h>_.jpg
        val h = when (size) { "small" -> 300; "large" -> 900; else -> 450 }
        return known.replace(V1, "._V1_QL75_UY${h}_.jpg")
    }

    /** IMDb's own name, year and image for a title id (suggestion API). */
    data class Basics(val name: String, val year: Int, val image: String?)

    private val basicsMemory = ConcurrentHashMap<String, Basics>()

    /** [Basics] for [id], kept in memory; null when IMDb has none or can't be reached (then it is asked again). */
    fun basics(id: String, userAgent: String): Basics? {
        basicsMemory[id]?.let { return it }
        return try {
            val d = JSONObject(get("https://v3.sg.media-imdb.com/suggestion/x/$id.json", userAgent)).optJSONArray("d") ?: return null
            for (i in 0 until d.length()) {
                val e = d.optJSONObject(i) ?: continue
                if (e.optString("id") != id) continue
                val name = e.optString("l").trim().takeIf { it.isNotEmpty() } ?: return null
                val image = e.optJSONObject("i")?.optString("imageUrl")?.takeIf { it.startsWith("https://") }
                return Basics(name, e.optInt("y", 0), image).also { basicsMemory[id] = it }
            }
            null
        } catch (e: Exception) {
            null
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
