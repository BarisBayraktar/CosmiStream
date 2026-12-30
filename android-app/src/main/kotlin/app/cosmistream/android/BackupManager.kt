package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local portable JSON backup, restore, and rotating auto-backup for CosmiStream Android & Android TV.
 * Uses the same v1 JSON envelope as Desktop so backups can be moved between devices.
 * Sensitive credentials (Trakt/Jellyfin tokens, notifier token, API keys) are excluded.
 */
object BackupManager {
    const val FORMAT = "cosmistream-backup"
    const val VERSION = 1
    const val MAX_AUTO_BACKUPS = 5
    const val PREF_PASSWORD = "backup_password"

    data class Summary(
        val platform: String,
        val appVersion: String,
        val createdAt: String,
        val profilesCount: Int,
        val libraryCount: Int,
        val addonsCount: Int,
        val cloudStreamCount: Int = 0,
        val kodiCount: Int = 0
    )

    /** A Kodi add-on ZIP embedded in a backup; id/name/version are read from the ZIP's own addon.xml. */
    data class EmbeddedKodiZip(
        val id: String,
        val name: String,
        val version: String
    )

    data class AutoBackupEntry(
        val file: File,
        val label: String,
        val modifiedMs: Long
    )

    fun backupsDir(context: Context): File {
        val base = File(context.filesDir, "backups")
        if (!base.exists()) base.mkdirs()
        return base
    }

    private fun isSensitiveKey(key: String): Boolean {
        // Per-profile Library / history keys embed the profile name, which must not trip the word checks below.
        if (ProfileData.isProfileDataKey(key) || key.startsWith("${HomeSections.BASE_KEY}.")) return false
        val k = key.lowercase(Locale.ROOT)
        return k.contains("token") || k.contains("secret") || k.contains("password") ||
            k == "wt_pass" || k == "wt.pass" || k.endsWith("_pass") || k.endsWith(".pass") ||
            k.contains("api_key") || k.contains("apikey") || k.startsWith("trakt_") ||
            k.startsWith("jf_token") || k.startsWith("notifier_") ||
            // Security-notice acknowledgements stay per device: a restored backup must not silence them.
            k.startsWith("ack_") || k == "torrent_notice_ack"
    }

    private const val MAX_EMBEDDED_KODI_ZIP_BYTES = 16 * 1024 * 1024

    /** Android profile photo files: "p_" + hex hash of the lower-case profile name (see avatarFile in the activity). */
    private const val AVATAR_DIR = "avatars"
    private val AVATAR_NAME = Regex("p_[0-9a-f]{1,8}\\.png")
    private const val MAX_AVATAR_BYTES = 2L * 1024 * 1024

    /** PNG or JPEG signature (the avatar decoder reads either, whatever the file extension). */
    private fun isImage(b: ByteArray): Boolean {
        val png = b.size > 8 && (b[0].toInt() and 0xff) == 0x89 && b[1] == 'P'.code.toByte() &&
            b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()
        val jpeg = b.size > 3 && (b[0].toInt() and 0xff) == 0xFF && (b[1].toInt() and 0xff) == 0xD8 && (b[2].toInt() and 0xff) == 0xFF
        return png || jpeg
    }

    /**
     * Restores the backup's "avatars" (name -> base64). Only Android names are written (Desktop's own names are
     * ignored), and only PNG / JPEG data up to 2 MB; anything else is skipped quietly.
     */
    private fun restoreAvatars(context: Context, root: JSONObject) {
        val avatars = root.optJSONObject("avatars") ?: return
        val dir = File(context.filesDir, AVATAR_DIR)
        val keys = avatars.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            if (!AVATAR_NAME.matches(name)) continue
            val b64 = avatars.opt(name) as? String ?: continue
            // Base64 of 2 MB is ~2.8 MB of text: reject oversized entries before decoding them.
            if (b64.length > MAX_AVATAR_BYTES * 4 / 3 + 16) continue
            val bytes = runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull() ?: continue
            if (bytes.size > MAX_AVATAR_BYTES || !isImage(bytes)) continue
            runCatching {
                if (!dir.isDirectory) dir.mkdirs()
                val target = File(dir, name)
                // Belt and braces: the regex already rules out separators and "..".
                if (target.parentFile?.canonicalPath != dir.canonicalPath) return@runCatching
                val tmp = File(dir, "$name.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) tmp.delete() }
            }
        }
    }

    /** The backup as it is written to a file: encrypted when a password is set. Slow then: not on the main thread. */
    fun createBackupFile(prefs: SharedPreferences, appVersion: String, context: Context): String = backupFile(prefs, appVersion, context, null)

    private fun backupFile(prefs: SharedPreferences, appVersion: String, context: Context, box: SecretBox?): String {
        val json = createBackupJson(prefs, appVersion, context).let { if (box == null) it else sealSecrets(it, box) }
        val password = prefs.getString(PREF_PASSWORD, "").orEmpty()
        return if (password.isEmpty()) json else BackupCipher.encrypt(json, password)
    }

    fun createBackupJson(prefs: SharedPreferences, appVersion: String, context: Context? = null): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("platform", "android")
        root.put("appVersion", appVersion)
        root.put("createdAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date()))

        val profiles = prefs.getStringSet("profiles", emptySet()).orEmpty().sorted()
        // Cross-platform fields carry the active profile's Library / history; androidPrefs has every profile's.
        val library = prefs.getStringSet(ProfileData.activeKey(prefs, "library_ids"), emptySet()).orEmpty().sorted()
        val watched = prefs.getStringSet(ProfileData.activeKey(prefs, "watched_ids"), emptySet()).orEmpty().sorted()
        val addons = prefs.getStringSet("custom_addon_urls", emptySet()).orEmpty().sorted()

        root.put("activeProfile", prefs.getString("active_profile", "").orEmpty())
        root.put("themeId", prefs.getString("theme_id", "event-horizon").orEmpty())
        root.put("profiles", JSONArray(profiles))
        root.put("library", JSONArray(library))
        root.put("watched", JSONArray(watched))
        root.put("addonUrls", JSONArray(addons))

        if (context != null) {
            val csReposArr = JSONArray()
            for (r in app.cosmistream.android.cs.CsRepos.loadRepos(context)) {
                csReposArr.put(JSONObject().apply {
                    put("url", r.url)
                    put("name", r.name)
                    put("description", r.description)
                    put("pluginLists", JSONArray(r.pluginLists))
                    put("enabled", r.enabled)
                })
            }
            if (csReposArr.length() > 0) root.put("cloudStreamRepos", csReposArr)

            val csPluginsArr = JSONArray()
            for (p in app.cosmistream.android.cs.CsRepos.loadInstalled(context)) {
                csPluginsArr.put(JSONObject().apply {
                    put("internalName", p.internalName)
                    put("name", p.name)
                    put("description", p.description)
                    put("version", p.version)
                    put("url", p.url)
                    put("iconUrl", p.iconUrl)
                    put("language", p.language)
                    put("tvTypes", JSONArray(p.tvTypes))
                    put("status", p.status)
                    put("repoName", p.repoName)
                })
            }
            if (csPluginsArr.length() > 0) root.put("cloudStreamPlugins", csPluginsArr)

            val kodiArr = JSONArray()
            for (kz in KodiZipAddons.loadInstalled(context)) {
                kodiArr.put(JSONObject().apply {
                    put("id", kz.id)
                    put("name", kz.name)
                    put("version", kz.version)
                    put("provider", kz.provider)
                    put("description", kz.description)
                    put("provides", JSONArray(kz.provides))
                    put("repoInfoUrl", kz.repoInfoUrl)
                    put("repoDatadirUrl", kz.repoDatadirUrl)
                    put("enabled", kz.enabled)
                    if (kz.sourceUrl.isNotBlank()) put("sourceUrl", kz.sourceUrl)
                    val zf = File(kz.zipPath)
                    if (kz.zipPath.isNotBlank() && zf.isFile && zf.length() in 1..MAX_EMBEDDED_KODI_ZIP_BYTES) {
                        runCatching {
                            put("zipBase64", android.util.Base64.encodeToString(zf.readBytes(), android.util.Base64.NO_WRAP))
                        }
                    }
                })
            }
            if (kodiArr.length() > 0) root.put("kodiAddons", kodiArr)

            // Profile photos (filesDir/avatars/p_<hash>.png), name -> base64. Desktop uses the same "avatars" key
            // with its own file names; each platform restores only names matching its own pattern.
            val avatars = JSONObject()
            File(context.filesDir, AVATAR_DIR).listFiles()?.sortedBy { it.name }?.forEach { f ->
                if (!AVATAR_NAME.matches(f.name) || !f.isFile || f.length() !in 1L..MAX_AVATAR_BYTES) return@forEach
                runCatching {
                    val bytes = f.readBytes()
                    if (isImage(bytes)) avatars.put(f.name, android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                }
            }
            if (avatars.length() > 0) root.put("avatars", avatars)
        }

        val androidPrefs = JSONObject()
        for ((key, value) in prefs.all) {
            if (value == null || isSensitiveKey(key)) continue
            val entry = JSONObject()
            when (value) {
                is String -> { entry.put("t", "s"); entry.put("v", value) }
                is Boolean -> { entry.put("t", "b"); entry.put("v", value) }
                is Int -> { entry.put("t", "i"); entry.put("v", value) }
                is Long -> { entry.put("t", "l"); entry.put("v", value) }
                is Float -> { entry.put("t", "f"); entry.put("v", value.toDouble()) }
                is Set<*> -> {
                    entry.put("t", "ss")
                    entry.put("v", JSONArray(value.filterIsInstance<String>()))
                }
                else -> continue
            }
            androidPrefs.put(key, entry)
        }
        root.put("androidPrefs", androidPrefs)
        return root.toString(2) + "\n"
    }

    private fun sealName(key: String) = "backup:$key"

    /**
     * An automatic backup without a password stays on this device: its secrets are encrypted with the device's key,
     * value by value, so it is still an ordinary backup to everything that reads it.
     */
    internal fun sealSecrets(json: String, box: SecretBox): String {
        val root = JSONObject(json)
        fun sealAll(arr: JSONArray, key: String) {
            for (i in 0 until arr.length()) arr.put(i, box.seal(sealName(key), arr.getString(i)))
        }
        root.optJSONArray("addonUrls")?.let { sealAll(it, "custom_addon_urls") }
        root.optJSONObject("androidPrefs")?.let { prefs ->
            for (key in SplitPrefs.SECRET_KEYS) {
                val entry = prefs.optJSONObject(key) ?: continue
                when (entry.optString("t")) {
                    "s" -> entry.put("v", box.seal(sealName(key), entry.getString("v")))
                    "ss" -> entry.optJSONArray("v")?.let { sealAll(it, key) }
                }
            }
        }
        return root.toString(2) + "\n"
    }

    fun inspectBackup(rawJson: String): Summary {
        val root = parseBackup(rawJson)
        val csCount = (root.optJSONArray("cloudStreamRepos")?.length() ?: 0) +
            (root.optJSONArray("cloudStreamPlugins")?.length() ?: 0)
        val kodiCount = root.optJSONArray("kodiAddons")?.length() ?: 0
        return Summary(
            platform = root.optString("platform", "unknown"),
            appVersion = root.optString("appVersion", "?"),
            createdAt = root.optString("createdAt", ""),
            profilesCount = root.optJSONArray("profiles")?.length() ?: 0,
            libraryCount = root.optJSONArray("library")?.length() ?: 0,
            addonsCount = root.optJSONArray("addonUrls")?.length() ?: 0,
            cloudStreamCount = csCount,
            kodiCount = kodiCount
        )
    }

    /** Returns any CloudStream plugins present in [rawJson] whose .cs3 files should be re-downloaded in the background. */
    fun extractBackedUpCloudStreamPlugins(rawJson: String): List<app.cosmistream.android.cs.CsRepos.Plugin> {
        val root = runCatching { parseBackup(rawJson) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("cloudStreamPlugins") ?: return emptyList()
        val out = ArrayList<app.cosmistream.android.cs.CsRepos.Plugin>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val internal = o.optString("internalName").trim()
            val url = o.optString("url").trim()
            if (internal.isEmpty() || url.isEmpty()) continue
            // Restored plugins are downloaded and run as code: only ever fetch them over https.
            if (!app.cosmistream.android.cs.CsRepos.isHttpsUrl(url)) continue
            val tvTypes = ArrayList<String>()
            o.optJSONArray("tvTypes")?.let { t -> for (j in 0 until t.length()) t.optString(j).takeIf { it.isNotBlank() }?.let { tvTypes += it } }
            out += app.cosmistream.android.cs.CsRepos.createPlugin(
                internal,
                o.optString("name", internal).ifBlank { internal },
                o.optString("description", ""),
                o.optInt("version", 1),
                url,
                o.optString("iconUrl", ""),
                o.optString("language", ""),
                tvTypes,
                o.optInt("status", 1),
                o.optString("repoName", "")
            )
        }
        return out
    }

    /**
     * Kodi add-on ZIPs embedded in [rawJson]. The identity shown to the user comes from each ZIP's own
     * addon.xml (not the backup's free-text fields); ZIPs that can't be parsed are left out.
     */
    fun extractEmbeddedKodiZips(rawJson: String): List<EmbeddedKodiZip> {
        val root = runCatching { parseBackup(rawJson) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("kodiAddons") ?: return emptyList()
        val out = ArrayList<EmbeddedKodiZip>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val zipBytes = decodeEmbeddedZip(o) ?: continue
            val parsed = runCatching { KodiZipAddons.parseZipStream(java.io.ByteArrayInputStream(zipBytes)) }.getOrNull() ?: continue
            if (out.any { it.id.equals(parsed.id, ignoreCase = true) }) continue
            out += EmbeddedKodiZip(parsed.id, parsed.name, parsed.version)
        }
        return out
    }

    /** A Kodi add-on in a backup without an embedded ZIP that can be downloaded again from where it was installed. */
    data class DownloadableKodiAddon(val id: String, val name: String, val version: String, val url: String) {
        val host: String get() = runCatching { java.net.URL(url).host }.getOrNull().orEmpty()
    }

    /** Kodi add-ons in [rawJson] that have no usable embedded ZIP but an https source the app may download from. */
    fun extractDownloadableKodiAddons(rawJson: String): List<DownloadableKodiAddon> {
        val root = runCatching { parseBackup(rawJson) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("kodiAddons") ?: return emptyList()
        val out = ArrayList<DownloadableKodiAddon>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (decodeEmbeddedZip(o) != null) continue
            val id = o.optString("id").trim()
            val url = o.optString("sourceUrl").trim()
            if (!KodiZipAddons.isValidAddonId(id) || !KodiRuntime.isAllowedDownloadUrl(url)) continue
            if (!url.startsWith("https://", ignoreCase = true)) continue
            if (out.any { it.id.equals(id, ignoreCase = true) }) continue
            out += DownloadableKodiAddon(id, o.optString("name", id).ifBlank { id }, o.optString("version", ""), url)
        }
        return out
    }

    private fun decodeEmbeddedZip(o: JSONObject): ByteArray? {
        val b64 = o.optString("zipBase64").trim()
        if (b64.isEmpty()) return null
        val bytes = runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull() ?: return null
        return bytes.takeIf { it.size in 4..MAX_EMBEDDED_KODI_ZIP_BYTES }
    }

    /**
     * Restores [rawJson]. Embedded Kodi add-on ZIPs (which contain code) are only imported when their
     * addon.xml id (lower-case) is in [allowedKodiZipIds]; CloudStream plugins are reinstalled by the caller.
     */
    internal fun restoreBackup(
        prefs: SharedPreferences,
        rawJson: String,
        context: Context? = null,
        allowedKodiZipIds: Set<String> = emptySet(),
        deviceBox: () -> SecretBox? = { context?.let { SecretPrefs.box(it) } }
    ): Summary {
        // What [sealSecrets] wrote; a value this device can't open is left as it is here.
        val box by lazy(deviceBox)
        fun open(key: String, v: String): String? = if (SecretBox.isSealed(v)) box?.open(sealName(key), v) else v
        val root = parseBackup(rawJson)
        val ed = prefs.edit()
        val androidPrefs = root.optJSONObject("androidPrefs")
        if (androidPrefs != null && androidPrefs.length() > 0) {
            val keys = androidPrefs.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (isSensitiveKey(key)) continue
                val entry = androidPrefs.optJSONObject(key) ?: continue
                when (entry.optString("t")) {
                    "s" -> open(key, entry.optString("v"))?.let { ed.putString(key, it) }
                    "b" -> ed.putBoolean(key, entry.optBoolean("v"))
                    "i" -> ed.putInt(key, entry.optInt("v"))
                    "l" -> ed.putLong(key, entry.optLong("v"))
                    "f" -> ed.putFloat(key, entry.optDouble("v").toFloat())
                    "ss" -> {
                        val arr = entry.optJSONArray("v")
                        val set = LinkedHashSet<String>()
                        if (arr != null) for (i in 0 until arr.length()) open(key, arr.optString(i))?.let { set += it }
                        if (set.isNotEmpty() || arr == null || arr.length() == 0) ed.putStringSet(key, set)
                    }
                }
            }
        } else {
            // Cross-platform restore (e.g. Desktop backup imported on Android / Android TV)
            fun arrayToSet(arr: JSONArray?): Set<String>? {
                if (arr == null || arr.length() == 0) return null
                val out = LinkedHashSet<String>()
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) out += s
                }
                return out.takeIf { it.isNotEmpty() }
            }
            arrayToSet(root.optJSONArray("profiles"))?.let { ed.putStringSet("profiles", it) }
            arrayToSet(root.optJSONArray("library"))?.let { ed.putStringSet("library_ids", it) }
            arrayToSet(root.optJSONArray("watched"))?.let { ed.putStringSet("watched_ids", it) }
            arrayToSet(root.optJSONArray("addonUrls"))?.let { ed.putStringSet("custom_addon_urls", it) }
            root.optString("activeProfile").takeIf { it.isNotBlank() }?.let { ed.putString("active_profile", it) }
            root.optString("themeId").takeIf { it.isNotBlank() }?.let { ed.putString("theme_id", it) }
        }
        if (androidPrefs?.optJSONObject(ProfileData.SPLIT_FLAG)?.optBoolean("v") != true) {
            // Pre-split (or Desktop) backup: its shared Library / history replace this device's per-profile copies
            // and are split to every profile again when the app reloads its state.
            ed.remove(ProfileData.SPLIT_FLAG)
            for (k in prefs.all.keys) if (ProfileData.isProfileDataKey(k)) ed.remove(k)
        }
        ed.apply()

        if (context != null) {
            // Restore CloudStream repositories
            root.optJSONArray("cloudStreamRepos")?.let { arr ->
                val repos = ArrayList<app.cosmistream.android.cs.CsRepos.Repo>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url").trim()
                    if (u.isEmpty()) continue
                    val lists = ArrayList<String>()
                    o.optJSONArray("pluginLists")?.let { pl ->
                        for (j in 0 until pl.length()) pl.optString(j).takeIf { it.isNotBlank() }?.let { lists += it }
                    }
                    repos += app.cosmistream.android.cs.CsRepos.createRepo(
                        u, o.optString("name", u).ifBlank { u }, o.optString("description", ""),
                        lists, o.optBoolean("enabled", true)
                    )
                }
                if (repos.isNotEmpty()) runCatching { app.cosmistream.android.cs.CsRepos.restoreRepos(context, repos) }
            }
            // Restore Kodi add-ons & repositories (including embedded ZIP payloads when present)
            root.optJSONArray("kodiAddons")?.let { arr ->
                val known = KodiZipAddons.loadInstalled(context)
                val restored = ArrayList<KodiZipAddon>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (!KodiZipAddons.isValidAddonId(id)) continue
                    val b64 = o.optString("zipBase64").trim()
                    if (b64.isNotEmpty()) {
                        val zipBytes = decodeEmbeddedZip(o) ?: continue
                        runCatching {
                            // Check the ZIP's real addon.xml id against what the user ticked before importing it.
                            val parsed = KodiZipAddons.parseZipStream(java.io.ByteArrayInputStream(zipBytes))
                            if (parsed.id.lowercase(Locale.ROOT) in allowedKodiZipIds) {
                                val imported = KodiZipAddons.importZip(context) { java.io.ByteArrayInputStream(zipBytes) }
                                restored += imported.copy(enabled = o.optBoolean("enabled", true))
                            }
                        }
                    } else if ((known + restored).none { it.id.equals(id, ignoreCase = true) }) {
                        val provides = ArrayList<String>()
                        o.optJSONArray("provides")?.let { pa ->
                            for (j in 0 until pa.length()) pa.optString(j).takeIf { it.isNotBlank() }?.let { provides += it }
                        }
                        restored += KodiZipAddon(
                            id = id,
                            name = o.optString("name", id).ifBlank { id },
                            version = o.optString("version", ""),
                            provider = o.optString("provider", ""),
                            description = o.optString("description", ""),
                            provides = provides,
                            repoInfoUrl = o.optString("repoInfoUrl", ""),
                            repoDatadirUrl = o.optString("repoDatadirUrl", ""),
                            zipPath = "",
                            enabled = o.optBoolean("enabled", true)
                        )
                    }
                }
                // Merged into the list as it is now: add-ons added or removed meanwhile stay that way.
                KodiZipAddons.update(context) { now ->
                    val ids = restored.map { it.id.lowercase(Locale.ROOT) }.toSet()
                    now.filterNot { it.id.lowercase(Locale.ROOT) in ids } + restored
                }
            }
            runCatching { restoreAvatars(context, root) }
        }
        return inspectBackup(rawJson)
    }

    fun runAutoBackupIfDue(context: Context, prefs: SharedPreferences, appVersion: String): File? {
        if (!prefs.getBoolean("backup_auto", true)) return null
        val freq = prefs.getString("backup_freq", "daily") ?: "daily"
        val now = System.currentTimeMillis()
        val last = prefs.getLong("backup_last_at", 0L)
        val intervalMs = when (freq) {
            "startup" -> 0L
            "weekly" -> 7L * 24 * 60 * 60 * 1000
            else -> 24L * 60 * 60 * 1000
        }
        if (intervalMs > 0L && now - last < intervalMs) return null
        // Secrets that can't be read now would be missing from it, and it would push a complete one out.
        if (prefs.anyLocked()) return null
        return runCatching {
            val dir = backupsDir(context)
            val ts = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(now))
            val out = File(dir, "auto-$ts.json")
            val password = prefs.getString(PREF_PASSWORD, "").orEmpty()
            // With a password the whole file is encrypted and can be restored anywhere: left as it is.
            writeWhole(out, backupFile(prefs, appVersion, context, if (password.isEmpty()) SecretPrefs.box(context) else null))
            pruneAutoBackups(dir)
            prefs.edit().putLong("backup_last_at", now).apply()
            out
        }.getOrNull()
    }

    private fun writeWhole(out: File, text: String) {
        val tmp = File(out.parentFile, out.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(out)) { tmp.delete(); throw IOException("Could not save the backup") }
    }

    fun saveManualBackupToDir(context: Context, prefs: SharedPreferences, appVersion: String): File {
        val dir = backupsDir(context)
        val ts = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        val out = File(dir, "cosmistream-backup-$ts.json")
        writeWhole(out, createBackupFile(prefs, appVersion, context))
        return out
    }

    fun listAutoBackups(context: Context): List<AutoBackupEntry> {
        val dir = backupsDir(context)
        val fmt = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault())
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                val sz = f.length()
                val kb = if (sz >= 1024) AppI18n.num(sz / 1024.0, 1) + " KB" else "$sz B"
                val tag = if (f.name.startsWith("auto-")) "Auto · " else ""
                AutoBackupEntry(f, "$tag${fmt.format(Date(f.lastModified()))} ($kb)", f.lastModified())
            }
            ?: emptyList()
    }

    private fun pruneAutoBackups(dir: File) {
        val autos = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("auto-") && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        autos.drop(MAX_AUTO_BACKUPS).forEach { it.delete() }
    }

    private fun parseBackup(rawJson: String): JSONObject {
        val obj = runCatching { JSONObject(rawJson) }.getOrElse {
            throw IOException("Invalid backup JSON: ${it.message}")
        }
        if (obj.optString("format") != FORMAT) {
            throw IOException("This file is not a valid CosmiStream backup.")
        }
        return obj
    }
}
