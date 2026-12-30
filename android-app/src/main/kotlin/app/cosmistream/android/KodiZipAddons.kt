package app.cosmistream.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Safe importer & registry for user-uploaded Kodi add-on `.zip` archives (standalone add-ons and
 * Kodi repository ZIPs) on Android. Reads `addon.xml` without executing any code.
 */
internal data class KodiZipAddon(
    val id: String,
    val name: String,
    val version: String,
    val provider: String,
    val description: String,
    val provides: List<String>,
    val repoInfoUrl: String = "",
    val repoDatadirUrl: String = "",
    val zipPath: String = "",
    val enabled: Boolean = true,
    /** https:// URL the ZIP was downloaded from (repo installs), so a backup can fetch it again. "" for uploads. */
    val sourceUrl: String = ""
) {
    val isRepository: Boolean get() = repoInfoUrl.isNotBlank()
    val isVideoPlugin: Boolean get() =
        id.lowercase().startsWith("plugin.video.")
            || provides.any { it.equals("video", ignoreCase = true) }
            || !isRepository
}

internal object KodiZipAddons {
    private const val PREFS = "cosmistream_kodi_zips"
    private const val KEY_LIST = "installed"
    private const val MAX_ZIP_BYTES = 64L * 1024 * 1024
    private const val MAX_XML_BYTES = 2 * 1024 * 1024

    /** Held over every read-change-write of the list, and over the code swap that goes with it. */
    private val listLock = Any()

    /** Where the list is kept (an interface so the locking can be tested without Android). */
    internal interface ListStore {
        fun read(): String?
        fun write(value: String)
    }

    private fun store(ctx: Context): ListStore {
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return object : ListStore {
            override fun read() = prefs.getString(KEY_LIST, null)
            override fun write(value: String) = prefs.edit().putString(KEY_LIST, value).apply()
        }
    }

    private val ADDON_TAG_RE = Regex("""<addon\s+([^>]+)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val XML_ATTR_RE = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val SUMMARY_EN_RE = Regex("""<summary[^>]*lang=["']en[^"']*["'][^>]*>(.*?)</summary>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SUMMARY_ANY_RE = Regex("""<summary[^>]*>(.*?)</summary>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DESC_EN_RE = Regex("""<description[^>]*lang=["']en[^"']*["'][^>]*>(.*?)</description>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DESC_ANY_RE = Regex("""<description[^>]*>(.*?)</description>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val PROVIDES_RE = Regex("""<provides>(.*?)</provides>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val REPO_INFO_RE = Regex("""<info[^>]*>\s*(https?://[^<\s]+)\s*</info>""", RegexOption.IGNORE_CASE)
    private val REPO_DATADIR_RE = Regex("""<datadir[^>]*>\s*(https?://[^<\s]+)\s*</datadir>""", RegexOption.IGNORE_CASE)

    private val ADDON_ID_RE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

    internal fun isValidAddonId(id: String): Boolean =
        id.isNotEmpty() && id != "." && id != ".." && ".." !in id && ADDON_ID_RE.matches(id)

    /** Pure parser for a Kodi `addon.xml` string. */
    fun parseAddonXml(xml: String, zipPath: String = ""): KodiZipAddon {
        val tagM = ADDON_TAG_RE.find(xml) ?: throw IOException("Invalid addon.xml: missing <addon> element")
        val attrs = LinkedHashMap<String, String>()
        for (am in XML_ATTR_RE.findAll(tagM.groupValues[1])) {
            val rawVal = am.groupValues[2].ifEmpty { am.groupValues[3] }
            attrs[am.groupValues[1]] = unescapeXml(rawVal)
        }
        val id = clean(attrs["id"])
        if (!isValidAddonId(id)) throw IOException("Invalid addon.xml: unsafe or missing addon id")
        val name = clean(attrs["name"]).ifEmpty { id }
        val version = clean(attrs["version"])
        val provider = clean(attrs["provider-name"])
        val desc = listOf(DESC_EN_RE, SUMMARY_EN_RE, DESC_ANY_RE, SUMMARY_ANY_RE)
            .firstNotNullOfOrNull { p -> p.find(xml)?.groupValues?.get(1)?.let { unescapeXml(it).trim() }?.takeIf { it.isNotEmpty() } }
            .orEmpty()
        val providesRaw = PROVIDES_RE.find(xml)?.groupValues?.get(1).orEmpty().lowercase()
        val provides = providesRaw.split(Regex("\\s+")).filter { it.isNotBlank() }.distinct().ifEmpty {
            when {
                id.startsWith("plugin.video.") -> listOf("video")
                id.startsWith("plugin.audio.") -> listOf("audio")
                id.startsWith("service.subtitles.") -> listOf("subtitles")
                id.startsWith("repository.") -> listOf("repository")
                else -> emptyList()
            }
        }
        val repoInfo = REPO_INFO_RE.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        var repoData = REPO_DATADIR_RE.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        if (repoData.isNotEmpty() && !repoData.endsWith("/")) repoData += "/"
        return KodiZipAddon(id, name, version, provider, clean(desc), provides, repoInfo, repoData, zipPath, true)
    }

    /** Extracts `addon.xml` from a ZIP stream (pure, unit-testable). */
    fun parseZipStream(input: InputStream, zipPath: String = ""): KodiZipAddon {
        var addonXml: String? = null
        var bestDepth = Int.MAX_VALUE
        ZipInputStream(input).use { zis ->
            var seen = 0
            while (seen++ < 2000) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/')
                if (".." in name) continue
                val lower = name.lowercase()
                if (lower == "addon.xml" || lower.endsWith("/addon.xml")) {
                    val depth = name.split('/').size
                    if (depth <= 4 && depth < bestDepth) {
                        addonXml = readCappedUtf8(zis, MAX_XML_BYTES)
                        bestDepth = depth
                        if (depth <= 2) break
                    }
                }
            }
        }
        val xml = addonXml ?: throw IOException("This ZIP does not contain a Kodi addon.xml file")
        return parseAddonXml(xml, zipPath)
    }

    /** Imports a user-selected Kodi `.zip` stream into app storage and updates the installed list. */
    fun importZip(ctx: Context, openStream: () -> InputStream?): KodiZipAddon {
        val dir = File(ctx.filesDir, "kodi-addons").apply { mkdirs() }
        val tmp = File(dir, "upload-${System.currentTimeMillis()}.zip.tmp")
        try {
            val stream = openStream() ?: throw IOException("Couldn't open the selected file")
            stream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_ZIP_BYTES) throw IOException("ZIP file exceeds 64 MB limit")
                        out.write(buf, 0, n)
                    }
                    if (total == 0L) throw IOException("Selected ZIP file is empty")
                }
            }
            val parsed = tmp.inputStream().use { parseZipStream(it) }
            val safeId = parsed.id.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dest = File(dir, "$safeId.zip")
            val stored = parsed.copy(zipPath = dest.absolutePath, enabled = true)
            add(store(ctx), stored) {
                // Before the old ZIP goes: if the new code can't be unpacked, the installed version stays.
                KodiRuntime.updateExtracted(ctx, tmp, parsed.id)
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            }
            return stored
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** Puts [addon] on the list; [swap] (moving its new files into place) runs under the same lock. */
    internal fun add(store: ListStore, addon: KodiZipAddon, swap: () -> Unit) {
        synchronized(listLock) {
            swap()
            update(store) { list -> list.filterNot { it.id.equals(addon.id, ignoreCase = true) } + addon }
        }
    }

    /** Takes [id] off the list; [delete] removes its files under the same lock. */
    internal fun drop(store: ListStore, id: String, delete: (KodiZipAddon) -> Unit) {
        synchronized(listLock) {
            parseList(store.read()).filter { it.id.equals(id, ignoreCase = true) }.forEach(delete)
            update(store) { list -> list.filterNot { it.id.equals(id, ignoreCase = true) } }
        }
    }

    /** The only way the list changes: read, change and write as one step. */
    internal fun update(store: ListStore, change: (List<KodiZipAddon>) -> List<KodiZipAddon>) {
        synchronized(listLock) { store.write(encodeList(change(parseList(store.read())))) }
    }

    fun update(ctx: Context, change: (List<KodiZipAddon>) -> List<KodiZipAddon>) = update(store(ctx), change)

    fun loadInstalled(ctx: Context): List<KodiZipAddon> {
        val raw = store(ctx).read()
        // Asked for on every title page: parsed again only when the stored list changed.
        parsed?.let { if (it.first == raw) return it.second }
        return parseList(raw).also { parsed = raw to it }
    }

    @Volatile private var parsed: Pair<String?, List<KodiZipAddon>>? = null

    internal fun parseList(raw: String?): List<KodiZipAddon> {
        if (raw == null) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<KodiZipAddon>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = clean(o.optString("id"))
            val name = clean(o.optString("name"))
            if (id.isEmpty() || name.isEmpty()) continue
            val provs = ArrayList<String>()
            o.optJSONArray("provides")?.let { pa ->
                for (j in 0 until pa.length()) pa.optString(j).takeIf { it.isNotBlank() }?.let { provs += it }
            }
            out += KodiZipAddon(
                id = id,
                name = name,
                version = clean(o.optString("version")),
                provider = clean(o.optString("provider")),
                description = clean(o.optString("description")),
                provides = provs,
                repoInfoUrl = clean(o.optString("repoInfoUrl")),
                repoDatadirUrl = clean(o.optString("repoDatadirUrl")),
                zipPath = clean(o.optString("zipPath")),
                enabled = o.optBoolean("enabled", true),
                sourceUrl = clean(o.optString("sourceUrl"))
            )
        }
        return out
    }

    private fun encodeList(list: List<KodiZipAddon>): String {
        val arr = JSONArray()
        for (a in list) {
            arr.put(JSONObject()
                .put("id", a.id)
                .put("name", a.name)
                .put("version", a.version)
                .put("provider", a.provider)
                .put("description", a.description)
                .put("provides", JSONArray(a.provides))
                .put("repoInfoUrl", a.repoInfoUrl)
                .put("repoDatadirUrl", a.repoDatadirUrl)
                .put("zipPath", a.zipPath)
                .put("enabled", a.enabled)
                .put("sourceUrl", a.sourceUrl))
        }
        return arr.toString()
    }

    fun remove(ctx: Context, id: String) {
        drop(store(ctx), id) { a ->
            if (a.zipPath.isNotBlank()) runCatching { File(a.zipPath).delete() }
            KodiRuntime.removeExtracted(ctx, a.id) // its modules must not stay importable
        }
    }

    private fun readCappedUtf8(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw IOException("addon.xml exceeds size limit")
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun unescapeXml(s: String): String =
        s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")

    private fun clean(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val t = s.replace(Regex("[\\p{Cntrl}&&[^\\n]]"), " ").replace('\n', ' ').replace(Regex("\\s{2,}"), " ").trim()
        return if (t.length > 600) t.substring(0, 600) + "…" else t
    }
}
