package app.cosmistream.android

import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Machine translation of English biographies and plot summaries into the app language, through Google Translate's
 * keyless web endpoint (translate.googleapis.com, client gtx). Only used when Settings → Metadata → Translate
 * biographies & plots is on (off by default): then only that public text is sent, nothing about the user.
 * Unofficial, so it can stop working; callers keep the English text then. Cached in memory; blocking, never on the
 * main thread. The same as the desktop app's Translator.java.
 */
internal object Translator {
    const val PREF = "meta_translate_text"
    private val cache = ConcurrentHashMap<String, String>()
    /** Google's web endpoint takes about 5,000 characters per request; paragraphs go in chunks well under that. */
    private const val CHUNK = 1800

    fun translate(text: String?, lang: String?): String? {
        var l = MultiLangTitles.normalizeLang(lang)
        if (text.isNullOrBlank() || l.isEmpty() || l == "en") return null
        if (l == "zh") l = "zh-CN"
        val key = "$l|${text.hashCode()}|${text.length}"
        cache[key]?.let { return it }
        val out = StringBuilder()
        for (chunk in chunks(text.trim())) {
            val t = translateChunk(chunk, l) ?: return null
            if (out.isNotEmpty()) out.append("\n\n")
            out.append(t.trim())
        }
        val result = out.toString().ifBlank { return null }
        cache[key] = result
        return result
    }

    private fun chunks(text: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (para in text.split(Regex("""\n\s*\n"""))) {
            val parts = if (para.length <= CHUNK) listOf(para) else para.split(Regex("""(?<=[.!?])\s+"""))
            for (p in parts) {
                if (cur.isNotEmpty() && cur.length + p.length + 2 > CHUNK) {
                    out += cur.toString()
                    cur.setLength(0)
                }
                if (cur.isNotEmpty()) cur.append(if (parts.size == 1) "\n\n" else " ")
                cur.append(p)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private fun translateChunk(text: String, lang: String): String? {
        val conn = runCatching {
            URL("https://translate.googleapis.com/translate_a/single").openConnection() as HttpURLConnection
        }.getOrNull() ?: return null
        return try {
            conn.connectTimeout = 6_000
            conn.readTimeout = 12_000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            val form = "client=gtx&sl=en&tl=" + URLEncoder.encode(lang, "UTF-8") + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8")
            conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.use { input ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    total += n
                    if (total > 1024 * 1024) return null
                    buf.write(chunk, 0, n)
                }
                String(buf.toByteArray(), Charsets.UTF_8)
            }
            // [[["translated part","original part",...], ...], ...]
            val segs = JSONArray(body).optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until segs.length()) segs.optJSONArray(i)?.optString(0)?.let { if (it != "null") sb.append(it) }
            sb.toString().ifEmpty { null }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
