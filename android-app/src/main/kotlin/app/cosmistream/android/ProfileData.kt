package app.cosmistream.android

import android.content.SharedPreferences
import java.util.Locale

/**
 * Each profile has its own Library and watch history, stored in the main prefs under the old key names suffixed
 * with a safe profile key ("library_ids.Ali_Veli-3f2a0c1d"). The first run of this version copies the old shared
 * keys to every existing profile (the shared keys stay as a backup); profiles made later start empty.
 * Same key scheme as Desktop's profileFileKey / ensureProfileData.
 */
internal object ProfileData {
    const val SPLIT_FLAG = "profiles_data_split"

    /** Library ids, watched marks, Continue watching / resume positions, and the library's per-title cache. */
    val BASE_KEYS = listOf("library_ids", "watched_ids", "watch_progress", "item_cache")

    /** Safe, collision-free key part for a profile name ("Ali Veli" -> "Ali_Veli-3f2a0c1d"). */
    fun profileKey(name: String): String {
        var safe = name.replace(Regex("[^A-Za-z0-9_-]"), "_")
        if (safe.length > 40) safe = safe.substring(0, 40)
        return safe + "-" + String.format(Locale.ROOT, "%08x", name.hashCode())
    }

    fun key(base: String, profile: String): String = "$base.${profileKey(profile)}"

    fun isProfileDataKey(key: String): Boolean = BASE_KEYS.any { key.startsWith("$it.") }

    /** The profile the app starts with (same rule as the activity: saved active profile, else the first one). */
    fun activeProfile(prefs: SharedPreferences): String {
        val profiles = prefs.getStringSet("profiles", null)?.filter { it.isNotBlank() }?.sorted()
            ?.takeIf { it.isNotEmpty() } ?: listOf("Default")
        return prefs.getString("active_profile", null)?.takeIf { it in profiles } ?: profiles.first()
    }

    /** Where [base] lives for the active profile, for readers outside the activity (notifications, backups). */
    fun activeKey(prefs: SharedPreferences, base: String): String =
        if (prefs.getBoolean(SPLIT_FLAG, false)) key(base, activeProfile(prefs)) else base

    /** One-time copy of the shared keys to every profile in [profiles] that has none of its own yet. */
    fun migrateIfNeeded(prefs: SharedPreferences, profiles: Collection<String>) {
        if (prefs.getBoolean(SPLIT_FLAG, false)) return
        val all = prefs.all
        val ed = prefs.edit()
        for (p in profiles) {
            for (base in BASE_KEYS) {
                val k = key(base, p)
                if (all.containsKey(k)) continue
                when (val v = all[base]) {
                    is String -> ed.putString(k, v)
                    is Set<*> -> ed.putStringSet(k, v.filterIsInstance<String>().toSet())
                }
            }
        }
        ed.putBoolean(SPLIT_FLAG, true).apply()
    }

    /** Moves a profile's keys to [newName] on rename, or deletes them when [newName] is null. */
    fun move(prefs: SharedPreferences, oldName: String, newName: String?) {
        if (oldName == newName) return
        val all = prefs.all
        val ed = prefs.edit()
        for (base in BASE_KEYS) {
            val from = key(base, oldName)
            val v = all[from] ?: continue
            ed.remove(from)
            if (newName == null) continue
            when (v) {
                is String -> ed.putString(key(base, newName), v)
                is Set<*> -> ed.putStringSet(key(base, newName), v.filterIsInstance<String>().toSet())
            }
        }
        ed.apply()
    }
}
