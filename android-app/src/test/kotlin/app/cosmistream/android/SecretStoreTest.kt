package app.cosmistream.android

import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretStoreTest {
    private class Prefs(val map: HashMap<String, Any?> = HashMap()) : SharedPreferences {
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?) = if (map.containsKey(key)) map[key] as String? else defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?) =
            if (map.containsKey(key)) map[key] as MutableSet<String>? else defValues
        override fun getInt(key: String?, defValue: Int) = map[key] as Int? ?: defValue
        override fun getLong(key: String?, defValue: Long) = map[key] as Long? ?: defValue
        override fun getFloat(key: String?, defValue: Float) = map[key] as Float? ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean) = map[key] as Boolean? ?: defValue
        override fun contains(key: String?) = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val ops = ArrayList<() -> Unit>()
            private fun op(f: () -> Unit) = apply { ops += f }
            override fun putString(key: String?, value: String?) = op { map[key!!] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = op { map[key!!] = values }
            override fun putInt(key: String?, value: Int) = op { map[key!!] = value }
            override fun putLong(key: String?, value: Long) = op { map[key!!] = value }
            override fun putFloat(key: String?, value: Float) = op { map[key!!] = value }
            override fun putBoolean(key: String?, value: Boolean) = op { map[key!!] = value }
            override fun remove(key: String?) = op { map.remove(key) }
            override fun clear() = op { map.clear() }
            override fun commit(): Boolean { ops.forEach { it() }; return true }
            override fun apply() { commit() }
        }
    }

    private class Keys(var up: Boolean = true, var gaveUp: Boolean = false) : SecretKeys {
        val real = SecretBox(ByteArray(32) { 7 })
        override fun box() = if (up) real else null
        override fun givenUp() = gaveUp
    }

    private val raw = Prefs()
    private val stash = Prefs()
    private val keys = Keys()
    private fun open() = SecretPrefs(raw, emptySet(), keys) { stash }

    @Test
    fun nothingEncryptedIsLostWhileTheKeyIsAway() {
        val p = open()
        p.edit().putString("jobs", "[1]").putStringSet("urls", mutableSetOf("a", "b")).commit()
        val before = HashMap(raw.map)
        keys.up = false
        assertTrue(p.isLocked("jobs") && p.isLocked("urls") && p.anyLocked())
        assertFalse(p.isLocked("missing"))
        assertEquals("[]", p.getString("jobs", "[]"))
        assertTrue(p.contains("jobs"))
        assertFalse(p.edit().putString("jobs", "[]").commit())
        assertFalse(p.edit().putStringSet("urls", mutableSetOf("c")).commit())
        assertFalse(p.edit().remove("jobs").commit())
        p.edit().clear().apply()
        assertEquals(before, raw.map)
        // Something new has nothing to destroy.
        assertTrue(p.edit().putString("new", "v").commit())
        keys.up = true
        assertEquals("[1]", p.getString("jobs", "[]"))
        assertEquals(setOf("a", "b"), p.getStringSet("urls", null))
        assertFalse(p.anyLocked())
        assertTrue(p.edit().putString("jobs", "[]").commit())
    }

    @Test
    fun afterALongFailureACopyIsKeptAndTheValueCanBeReplaced() {
        val p = open()
        p.edit().putString("login", "secret").commit()
        val sealed = raw.map["login"]
        keys.up = false
        keys.gaveUp = true
        assertTrue(p.edit().putString("login", "typed again").commit())
        assertEquals("typed again", p.getString("login", null))
        assertEquals(sealed, stash.map["login"])
    }

    @Test
    fun aDeviceWithoutAKeystoreStoresReadableValues() {
        keys.up = false
        val p = open()
        assertTrue(p.edit().putString("login", "a").commit())
        assertTrue(p.edit().putString("login", "b").commit())
        assertEquals("b", raw.map["login"])
        assertFalse(p.anyLocked())
    }

    @Test
    fun aFailedKeyLoadIsTriedAgain() {
        var now = 0L
        var calls = 0
        var works = false
        val retry = BoxRetry({ now }) { calls++; if (works) SecretBox(ByteArray(32)) else error("not yet") }
        assertNull(retry.get())
        assertNull(retry.get())
        assertEquals(1, calls) // not before the pause is over
        now = 1_000
        works = true
        assertNotNull(retry.get())
        assertNotNull(retry.get())
        assertEquals(2, calls)
    }

    @Test
    fun automaticBackupSecretsAreSealedAndRestore() {
        val box = SecretBox(ByteArray(32) { 3 })
        val from = Prefs(HashMap(mapOf<String, Any?>(
            "custom_addon_urls" to mutableSetOf("https://addon.example/KEY/manifest.json"),
            "iptv_playlist_url" to "http://tv.example/get?password=PW",
            "iptv_favourites" to """[{"url":"http://tv.example/PW/1.ts"}]""",
            "theme_id" to "nebula")))
        val plain = BackupManager.createBackupJson(from, "1")
        val sealed = BackupManager.sealSecrets(plain, box)
        assertFalse("addon.example" in sealed || "tv.example" in sealed) // "." never occurs in Base64
        assertEquals(1, BackupManager.inspectBackup(sealed).addonsCount)
        assertEquals("cosmistream-backup", JSONObject(sealed).getString("format"))
        val to = Prefs()
        BackupManager.restoreBackup(to, sealed, deviceBox = { box })
        assertEquals(from.map, to.map)
        // Another device: the sealed values are left out, what is there stays.
        val other = Prefs(HashMap(mapOf<String, Any?>("iptv_playlist_url" to "mine")))
        BackupManager.restoreBackup(other, sealed, deviceBox = { SecretBox(ByteArray(32)) })
        assertEquals("mine", other.map["iptv_playlist_url"])
        assertFalse(other.map.containsKey("custom_addon_urls"))
        assertEquals("nebula", other.map["theme_id"])
        // Older, readable automatic backups.
        val old = Prefs()
        BackupManager.restoreBackup(old, plain, deviceBox = { null })
        assertEquals(from.map, old.map)
    }

    @Test
    fun resumeStartsOverWhenTheSizeChanged() {
        val same = DownloadMath.resumeDecision(500, 206, "bytes 500-999/1000", 500, 1000)
        assertEquals(DownloadMath.Resume.Append(500, 1000), same)
        assertTrue(DownloadMath.resumeDecision(500, 206, "bytes 500-1199/1200", 700, 1000) is DownloadMath.Resume.Fail)
        assertTrue(DownloadMath.resumeDecision(1200, 416, "bytes */1200", 0, 1000) is DownloadMath.Resume.Fail)
    }

    @Test
    fun errorPagesAreNotVideos() {
        fun page(type: String?, body: String) = DownloadMath.isWebPage(type, body.toByteArray(), body.length)
        assertTrue(page("text/html; charset=utf-8", "\n <!DOCTYPE html><p>no"))
        assertFalse(page("text/html", "\u001aE\u00df\u00a3 matroska with a wrong label"))
        assertFalse(page("video/mp4", "<html>"))
        assertFalse(page(null, "<html>"))
    }

    @Test
    fun recordingPlaylists() {
        val muxed = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"x\",URI=\"a.m3u8\"\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=9,AUDIO=\"a\"\nhigh.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow.m3u8\n"
        assertEquals("http://h/low.m3u8", Recorder.bestVariant("http://h/m.m3u8", muxed))
        val inVideo = "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"x\"\n#EXT-X-STREAM-INF:BANDWIDTH=9,AUDIO=\"a\"\nv.m3u8\n"
        assertEquals("http://h/v.m3u8", Recorder.bestVariant("http://h/m.m3u8", inVideo))
        assertThrows(IllegalStateException::class.java) {
            Recorder.bestVariant("http://h/m.m3u8", muxed.substringBefore("#EXT-X-STREAM-INF:BANDWIDTH=1\n"))
        }
        assertTrue(Recorder.sequenceReset(newest = 3, seenUpTo = 9000, listed = 5))
        assertFalse(Recorder.sequenceReset(newest = 8995, seenUpTo = 9000, listed = 5)) // a slightly older copy
        assertFalse(Recorder.sequenceReset(newest = 4, seenUpTo = -1, listed = 5))
        assertEquals(10, Recorder.readCapped(ByteArray(10).inputStream(), 10).size)
        assertThrows(java.io.IOException::class.java) { Recorder.readCapped(ByteArray(11).inputStream(), 10) }
    }
}
