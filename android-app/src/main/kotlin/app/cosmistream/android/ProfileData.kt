package app.cosmistream.android

import android.content.Context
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

    /**
     * Library ids, watched marks, Continue watching / resume positions, the library's per-title cache, and the
     * Documentaries / Cartoons library (FreeSitesLibrary).
     */
    val BASE_KEYS = listOf("library_ids", "watched_ids", "watch_progress", "item_cache", FreeSitesLibrary.BASE_KEY, RadioBrowser.BASE_KEY)

    /**
     * Per-profile settings that aren't Library data: renamed and deleted with the profile, but a restore of an older
     * backup leaves them alone.
     */
    private val SETTING_KEYS = listOf(HomeSections.BASE_KEY, THEME_KEY)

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

    /** The theme: the plain key holds the active profile's (dialogs and backups read it), one key per profile the others'. */
    const val THEME_KEY = "theme_id"

    fun colorKey(name: String) = "avatar_color_" + name.lowercase()

    /** Set while [name] uses the theme's own accent: a theme was picked after the profile's colour. */
    fun themeAccentKey(name: String) = "theme_accent_" + name.lowercase()

    /** The accent colour chosen for [profile], or null to use the theme's. */
    fun accent(prefs: SharedPreferences, profile: String = activeProfile(prefs)): Int? =
        if (!prefs.contains(colorKey(profile)) || prefs.getBoolean(themeAccentKey(profile), false)) null
        else prefs.getInt(colorKey(profile), 0) or 0xFF000000.toInt()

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

    // region per-profile Trakt / tracker accounts
    /** The profile that owned the Trakt / tracker sign-ins before they became per profile (main prefs key). */
    const val ACCOUNT_OWNER = "account_owner_profile"
    /** Trakt / tracker preference files that are per profile. */
    val ACCOUNT_PREF_FILES = listOf("cosmistream_trakt", "cosmistream_trackers")
    private const val ROUTE_PREFS = "cosmistream_account_route"

    /**
     * Suffix of the active profile's Trakt / tracker preference files: "" for the owner profile (its existing
     * sign-ins stay put), ".<profile key>" for every other profile. Also read by background work.
     */
    fun accountSuffix(ctx: Context): String =
        ctx.applicationContext.getSharedPreferences(ROUTE_PREFS, Context.MODE_PRIVATE).getString("suffix", "").orEmpty()

    fun suffixFor(prefs: SharedPreferences, profile: String): String =
        if (prefs.getString(ACCOUNT_OWNER, null) == profile) "" else ".${profileKey(profile)}"

    /** Points Trakt / trackers at [profile]'s accounts; the first profile ever loaded becomes the owner. */
    fun useAccountsOf(ctx: Context, prefs: SharedPreferences, profile: String) {
        if (prefs.getString(ACCOUNT_OWNER, null) == null) prefs.edit().putString(ACCOUNT_OWNER, profile).commit()
        val before = accountSuffix(ctx)
        val suffix = suffixFor(prefs, profile)
        ctx.applicationContext.getSharedPreferences(ROUTE_PREFS, Context.MODE_PRIVATE).edit()
            .putString("suffix", suffix).commit()
        if (suffix != before) accountsChanged()
    }

    /** Drops what Trakt / trackers cached or are still fetching for the previous account. */
    private fun accountsChanged() {
        Trakt.accountsChanged()
        Trackers.accountsChanged()
    }

    /** Rename: [oldName]'s sign-ins follow to [newName]; delete ([newName] null): they are cleared. */
    fun moveAccounts(ctx: Context, prefs: SharedPreferences, oldName: String, newName: String?) {
        if (oldName == newName) return
        val owner = prefs.getString(ACCOUNT_OWNER, null) == oldName
        val fromSuffix = suffixFor(prefs, oldName)
        if (owner) {
            // The owner keeps the unsuffixed files: a rename only changes who owns them; a delete clears them.
            if (newName != null) {
                prefs.edit().putString(ACCOUNT_OWNER, newName).commit()
                return
            }
            // No one owns them now ("" is no profile's name). Without a value the next profile would become the owner and
            // look for its own sign-ins in the files just cleared.
            prefs.edit().putString(ACCOUNT_OWNER, "").commit()
        }
        val toSuffix = newName?.let { ".${profileKey(it)}" }
        for (file in ACCOUNT_PREF_FILES) {
            val from = ctx.applicationContext.getSharedPreferences(file + fromSuffix, Context.MODE_PRIVATE)
            if (toSuffix != null) {
                val to = ctx.applicationContext.getSharedPreferences(file + toSuffix, Context.MODE_PRIVATE).edit().clear()
                for ((k, v) in from.all) {
                    when (v) {
                        is String -> to.putString(k, v)
                        is Boolean -> to.putBoolean(k, v)
                        is Int -> to.putInt(k, v)
                        is Long -> to.putLong(k, v)
                        is Float -> to.putFloat(k, v)
                        is Set<*> -> to.putStringSet(k, v.filterIsInstance<String>().toSet())
                    }
                }
                to.commit()
            }
            from.edit().clear().commit()
        }
        accountsChanged()
    }
    // endregion

    /** Moves a profile's keys to [newName] on rename, or deletes them when [newName] is null. */
    fun move(prefs: SharedPreferences, oldName: String, newName: String?) {
        if (oldName == newName) return
        val all = prefs.all
        val ed = prefs.edit()
        for (base in BASE_KEYS + SETTING_KEYS) {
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
