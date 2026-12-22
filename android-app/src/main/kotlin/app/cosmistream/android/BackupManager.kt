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

    data class Summary(
        val platform: String,
        val appVersion: String,
        val createdAt: String,
        val profilesCount: Int,
        val libraryCount: Int,
        val addonsCount: Int
    )

    data class AutoBackupEntry(
        val file: File,
        val label: String,
        val modifiedMs: Long
    )

    fun backupsDir(context: Context): File {
        val base = context.getExternalFilesDir("backups") ?: File(context.filesDir, "backups")
        if (!base.exists()) base.mkdirs()
        return base
    }

    private fun isSensitiveKey(key: String): Boolean {
        val k = key.lowercase(Locale.ROOT)
        return k.contains("token") || k.contains("secret") || k.contains("password") ||
            k.contains("api_key") || k.contains("apikey") || k.startsWith("trakt_") ||
            k.startsWith("jf_token") || k.startsWith("notifier_")
    }

    fun createBackupJson(prefs: SharedPreferences, appVersion: String): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("platform", "android")
        root.put("appVersion", appVersion)
        root.put("createdAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date()))

        val profiles = prefs.getStringSet("profiles", emptySet()).orEmpty().sorted()
        val library = prefs.getStringSet("library_ids", emptySet()).orEmpty().sorted()
        val watched = prefs.getStringSet("watched_ids", emptySet()).orEmpty().sorted()
        val addons = prefs.getStringSet("custom_addon_urls", emptySet()).orEmpty().sorted()

        root.put("activeProfile", prefs.getString("active_profile", "").orEmpty())
        root.put("themeId", prefs.getString("theme_id", "event-horizon").orEmpty())
        root.put("profiles", JSONArray(profiles))
        root.put("library", JSONArray(library))
        root.put("watched", JSONArray(watched))
        root.put("addonUrls", JSONArray(addons))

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

    fun inspectBackup(rawJson: String): Summary {
        val root = parseBackup(rawJson)
        return Summary(
            platform = root.optString("platform", "unknown"),
            appVersion = root.optString("appVersion", "?"),
            createdAt = root.optString("createdAt", ""),
            profilesCount = root.optJSONArray("profiles")?.length() ?: 0,
            libraryCount = root.optJSONArray("library")?.length() ?: 0,
            addonsCount = root.optJSONArray("addonUrls")?.length() ?: 0
        )
    }

    fun restoreBackup(prefs: SharedPreferences, rawJson: String): Summary {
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
                    "s" -> ed.putString(key, entry.optString("v"))
                    "b" -> ed.putBoolean(key, entry.optBoolean("v"))
                    "i" -> ed.putInt(key, entry.optInt("v"))
                    "l" -> ed.putLong(key, entry.optLong("v"))
                    "f" -> ed.putFloat(key, entry.optDouble("v").toFloat())
                    "ss" -> {
                        val arr = entry.optJSONArray("v")
                        val set = LinkedHashSet<String>()
                        if (arr != null) for (i in 0 until arr.length()) set += arr.optString(i)
                        ed.putStringSet(key, set)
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
        ed.apply()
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
        return runCatching {
            val dir = backupsDir(context)
            val ts = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(now))
            val out = File(dir, "auto-$ts.json")
            out.writeText(createBackupJson(prefs, appVersion), Charsets.UTF_8)
            pruneAutoBackups(dir)
            prefs.edit().putLong("backup_last_at", now).apply()
            out
        }.getOrNull()
    }

    fun saveManualBackupToDir(context: Context, prefs: SharedPreferences, appVersion: String): File {
        val dir = backupsDir(context)
        val ts = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        val out = File(dir, "cosmistream-backup-$ts.json")
        out.writeText(createBackupJson(prefs, appVersion), Charsets.UTF_8)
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
                val kb = if (sz >= 1024) String.format(Locale.US, "%.1f KB", sz / 1024.0) else "$sz B"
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
