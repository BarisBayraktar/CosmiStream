package app.cosmistream.android

import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {
    private class Prefs(val map: HashMap<String, Any?> = HashMap()) : SharedPreferences, SharedPreferences.Editor {
        @Suppress("UNCHECKED_CAST")
        private fun <T> get(k: String?, d: T): T = map[k] as T? ?: d
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(k: String?, d: String?): String? = get(k, d)
        override fun getStringSet(k: String?, d: MutableSet<String>?): MutableSet<String>? = get(k, d)
        override fun getInt(k: String?, d: Int) = get(k, d)
        override fun getLong(k: String?, d: Long) = get(k, d)
        override fun getFloat(k: String?, d: Float) = get(k, d)
        override fun getBoolean(k: String?, d: Boolean) = get(k, d)
        override fun contains(k: String?) = k in map
        override fun edit(): SharedPreferences.Editor = this
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        private fun put(k: String?, v: Any?) = apply { map[k!!] = v }
        override fun putString(k: String?, v: String?) = put(k, v)
        override fun putStringSet(k: String?, v: MutableSet<String>?) = put(k, v)
        override fun putInt(k: String?, v: Int) = put(k, v)
        override fun putLong(k: String?, v: Long) = put(k, v)
        override fun putFloat(k: String?, v: Float) = put(k, v)
        override fun putBoolean(k: String?, v: Boolean) = put(k, v)
        override fun remove(k: String?) = apply { map.remove(k) }
        override fun clear() = apply { map.clear() }
        override fun commit() = true
        override fun apply() {}
    }

    private val secrets = listOf("wt_pass", "meta_tmdb_api_key", "trakt_access", "jf_token", "notifier_device", BackupManager.PREF_PASSWORD)

    @Test
    fun backupLeavesSecretsOutAndRestores() {
        val prefs = Prefs()
        secrets.forEach { prefs.map[it] = "hidden-$it" }
        prefs.map["theme_id"] = "oled"
        prefs.map["profiles"] = mutableSetOf("A")
        val json = BackupManager.createBackupJson(prefs, "1")
        assertFalse("hidden-" in json)
        val restored = Prefs()
        assertEquals(1, BackupManager.restoreBackup(restored, json).profilesCount)
        assertEquals("oled", restored.map["theme_id"])
    }

    @Test
    fun restoreIgnoresSecretsFromAFile() {
        val entry = JSONObject().put("t", "s").put("v", "planted")
        val raw = JSONObject().put("format", BackupManager.FORMAT)
            .put("androidPrefs", JSONObject().put("wt_pass", entry).put("theme_id", entry)).toString()
        val prefs = Prefs()
        BackupManager.restoreBackup(prefs, raw)
        assertNull(prefs.map["wt_pass"])
        assertEquals("planted", prefs.map["theme_id"])
    }
}
