package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences

/**
 * The app's main preferences (`cosmistream_prefs`) with a few secret keys transparently stored in a
 * separate file (`cosmistream_secrets`) that is excluded from Android cloud backup and device transfer
 * (see res/xml/backup_rules.xml and res/xml/data_extraction_rules.xml).
 *
 * The secret file's values are encrypted ([SecretPrefs]).
 *
 * Callers keep using ordinary [SharedPreferences] calls; reads and writes of [SECRET_KEYS] are routed to
 * the secret file. [getAll] returns both, so the user's own JSON export still contains the add-on URLs
 * (wt_pass is dropped by BackupManager's sensitive-key filter).
 */
internal class SplitPrefs private constructor(
    private val main: SharedPreferences,
    private val secret: SharedPreferences
) : SharedPreferences, Lockable {

    companion object {
        const val MAIN_FILE = "cosmistream_prefs"
        const val SECRET_FILE = "cosmistream_secrets"

        /** Passwords, add-on URLs (often carry debrid/API keys), IPTV/Xtream logins and private server URLs. */
        val SECRET_KEYS: Set<String> = setOf(
            "wt_pass",
            "custom_addon_urls",
            // Add-on manifest URL -> name (the URLs can carry the same keys as custom_addon_urls).
            "addon_name_cache",
            "iptv_playlist_url",
            "iptv_epg_url",
            "streaming_server_urls",
            "meta_tmdb_api_key",
            // Starred channels and opened links carry stream addresses with logins and tokens.
            PREF_IPTV_FAVOURITES,
            "recent_files",
            BackupManager.PREF_PASSWORD
        )

        fun open(ctx: Context): SharedPreferences {
            val app = ctx.applicationContext
            val main = app.getSharedPreferences(MAIN_FILE, Context.MODE_PRIVATE)
            val secret = SecretPrefs.open(app, SECRET_FILE)
            runCatching { migrate(main, secret) }
            return SplitPrefs(main, secret)
        }

        /** One-time (idempotent) move of secret keys out of the backed-up file: read old -> write new -> remove old. */
        private fun migrate(main: SharedPreferences, secret: SharedPreferences) {
            val toMove = SECRET_KEYS.filter { main.contains(it) }
            if (toMove.isEmpty()) return
            val all = main.all
            val se = secret.edit()
            for (k in toMove) {
                if (secret.contains(k)) continue // a value already in the secret file wins
                when (val v = all[k]) {
                    is String -> se.putString(k, v)
                    is Set<*> -> se.putStringSet(k, v.filterIsInstance<String>().toSet())
                    is Boolean -> se.putBoolean(k, v)
                    is Int -> se.putInt(k, v)
                    is Long -> se.putLong(k, v)
                    is Float -> se.putFloat(k, v)
                }
            }
            if (se.commit()) {
                val me = main.edit()
                for (k in toMove) me.remove(k)
                me.commit()
            }
        }
    }

    private fun src(key: String?): SharedPreferences =
        if (key != null && key in SECRET_KEYS) secret else main

    override fun isLocked(key: String): Boolean = src(key).isLocked(key)

    override fun anyLocked(): Boolean = secret.anyLocked()

    override fun getAll(): MutableMap<String, *> {
        val out = HashMap<String, Any?>(main.all)
        for ((k, v) in secret.all) if (k in SECRET_KEYS) out[k] = v
        return out
    }

    override fun getString(key: String?, defValue: String?): String? = src(key).getString(key, defValue)

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        src(key).getStringSet(key, defValues)

    override fun getInt(key: String?, defValue: Int): Int = src(key).getInt(key, defValue)

    override fun getLong(key: String?, defValue: Long): Long = src(key).getLong(key, defValue)

    override fun getFloat(key: String?, defValue: Float): Float = src(key).getFloat(key, defValue)

    override fun getBoolean(key: String?, defValue: Boolean): Boolean = src(key).getBoolean(key, defValue)

    override fun contains(key: String?): Boolean = src(key).contains(key)

    override fun edit(): SharedPreferences.Editor = SplitEditor(main.edit(), secret.edit())

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        main.registerOnSharedPreferenceChangeListener(listener)
        secret.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        main.unregisterOnSharedPreferenceChangeListener(listener)
        secret.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private class SplitEditor(
        private val m: SharedPreferences.Editor,
        private val s: SharedPreferences.Editor
    ) : SharedPreferences.Editor {
        private fun ed(key: String?): SharedPreferences.Editor =
            if (key != null && key in SECRET_KEYS) s else m

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            ed(key).putString(key, value); return this
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
            ed(key).putStringSet(key, values); return this
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
            ed(key).putInt(key, value); return this
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
            ed(key).putLong(key, value); return this
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
            ed(key).putFloat(key, value); return this
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
            ed(key).putBoolean(key, value); return this
        }

        override fun remove(key: String?): SharedPreferences.Editor {
            ed(key).remove(key); return this
        }

        override fun clear(): SharedPreferences.Editor {
            m.clear(); s.clear(); return this
        }

        override fun commit(): Boolean {
            val a = s.commit()
            val b = m.commit()
            return a && b
        }

        override fun apply() {
            s.apply()
            m.apply()
        }
    }
}
