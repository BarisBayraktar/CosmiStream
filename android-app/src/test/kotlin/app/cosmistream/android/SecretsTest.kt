package app.cosmistream.android

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SecretsTest {
    @Test
    fun secretBox() {
        val key = ByteArray(32) { it.toByte() }
        val box = SecretBox(key)
        val value = "https://addon.example/api=KEY/manifest.json ü 🔑"
        val stored = box.seal("url", value)
        assertTrue(SecretBox.isSealed(stored))
        assertFalse("KEY" in stored)
        assertNotEquals(stored, box.seal("url", value)) // a fresh nonce each time
        assertEquals(value, SecretBox(key).open("url", stored))
        assertEquals("plain", box.open("url", "plain"))
        assertNull(box.open("other", stored)) // moved to another setting
        assertNull(SecretBox(ByteArray(32)).open("url", stored)) // another device's key
        assertNull(SecretBox(key).open("url", stored.dropLast(6) + "AAAAA="))
        assertNull(box.open("url", "enc1:%%"))
        assertNull(box.open("url", "enc1:"))
    }

    /** Made by the desktop app's BackupCrypto: both must open each other's files. */
    @Test
    fun backupFormatMatchesDesktop() {
        val fromDesktop = """{"format":"cosmistream-backup-encrypted","version":1,"kdf":"PBKDF2-HMAC-SHA256","iterations":600000,"salt":"AAECAwQFBgcICQoLDA0ODw==","nonce":"EBESExQVFhcYGRob","data":"Qo+dSdtelzzpueNaZXW5ihjsdeI0e9FUbm0="}"""
        val salt = ByteArray(16) { it.toByte() }
        val nonce = ByteArray(12) { (16 + it).toByte() }
        assertTrue(BackupCipher.isEncrypted(fromDesktop))
        assertEquals("{\"a\":\"ü\"}", BackupCipher.decrypt(fromDesktop, "pässwörd"))
        assertEquals("{\"a\":\"ü\"}", BackupCipher.decrypt(fromDesktop, "pa\u0308sswo\u0308rd"))
        assertEquals(fromDesktop, BackupCipher.encrypt("{\"a\":\"ü\"}", "pässwörd", salt, nonce, 600_000).trim())
    }

    @Test
    fun backupPassword() {
        val raw = BackupCipher.encrypt("{}", "right password", ByteArray(16), ByteArray(12), 1000)
        assertEquals("{}", BackupCipher.decrypt(raw, "right password"))
        assertThrows(BackupCipher.WrongPassword::class.java) { BackupCipher.decrypt(raw, "wrong password") }
        val changed = JSONObject(raw).put("iterations", 1001).toString()
        assertThrows(BackupCipher.WrongPassword::class.java) { BackupCipher.decrypt(changed, "right password") }
        assertThrows(java.io.IOException::class.java) { BackupCipher.decrypt(JSONObject(raw).put("iterations", 2_000_000_000).toString(), "x") }
        assertFalse(BackupCipher.isEncrypted("""{"format":"cosmistream-backup","profiles":["cosmistream-backup-encrypted"]}"""))
    }

    @Test
    fun ownPbkdf2MatchesThePlatform() {
        val salt = ByteArray(16) { (it * 7).toByte() }
        val jdk = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(javax.crypto.spec.PBEKeySpec("abcdef".toCharArray(), salt, 777, 256)).encoded
        assertArrayEquals(jdk, BackupCipher.pbkdf2ByHand("abcdef", salt, 777))
    }

    @Test
    fun anilistSignInHasToBeStartedHere() {
        assertFalse(AnimeTracking.signInOpen("", 1000))
        assertFalse(AnimeTracking.signInOpen("1000", 1000))
        assertTrue(AnimeTracking.signInOpen("4600", 1000))
        assertFalse(AnimeTracking.signInOpen("99999", 1000)) // the clock was set back
    }

    @Test
    fun recordingSurvivesARestart() {
        val j = Recorder.Job("Çocuk TV", File("/x/y"), 5, 9, "http://h/live?u=1", mapOf("User-Agent" to "a", "Referer" to "b"))
        j.file = File("/x/y/z.part")
        j.mp4 = true
        val k = Recorder.Job.fromJson(JSONObject(j.toJson().toString()))
        assertEquals(listOf(j.id, j.title, j.folder, 5L, 9L, j.url, j.headers, j.file, true), listOf(k.id, k.title, k.folder, k.startAtMs, k.stopAtMs, k.url, k.headers, k.file, k.mp4))
        assertEquals(Recorder.State.WAITING, k.state)
        assertTrue(k.near(5) && !k.near(-200_000))
    }

    @Test
    fun crashReportsHideAddresses() {
        val t = LogRedact.text("java.io.IOException: http://user:pw@host.tld/live/user/pw/12.ts?token=abc\n\tat a.b.C.d(C.kt:1)")
        assertFalse("pw" in t || "abc" in t)
        assertTrue("at a.b.C.d(C.kt:1)" in t)
    }
}
