package app.cosmistream.android

import org.json.JSONObject
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Backups with a password: AES-256-GCM, the key from PBKDF2-HMAC-SHA256 (600,000 rounds, random salt). The same file
 * format as the desktop app's BackupCrypto, so backups open on either. Slow on purpose: never call it on the main thread.
 */
@OptIn(ExperimentalEncodingApi::class)
internal object BackupCipher {
    const val FORMAT = "cosmistream-backup-encrypted"
    private const val ROUNDS = 600_000
    private const val MOST_ROUNDS = 5_000_000

    /** Wrong password, or a changed file: the two can't be told apart. */
    class WrongPassword : IOException("Wrong password, or the file is damaged")

    fun isEncrypted(raw: String): Boolean =
        raw.length < 200_000_000 && FORMAT in raw.take(400) && runCatching { JSONObject(raw).optString("format") == FORMAT }.getOrDefault(false)

    fun encrypt(json: String, password: String): String {
        val r = SecureRandom()
        return encrypt(json, password, ByteArray(16).also { r.nextBytes(it) }, ByteArray(12).also { r.nextBytes(it) }, ROUNDS)
    }

    fun encrypt(json: String, password: String, salt: ByteArray, nonce: ByteArray, rounds: Int): String {
        val data = try {
            run(Cipher.ENCRYPT_MODE, password, salt, nonce, rounds, json.toByteArray())
        } catch (e: GeneralSecurityException) {
            throw IOException("Could not encrypt the backup", e)
        }
        // Written by hand so "format" comes first; every value is plain ASCII.
        return "{\"format\":\"$FORMAT\",\"version\":1,\"kdf\":\"PBKDF2-HMAC-SHA256\",\"iterations\":$rounds," +
            "\"salt\":\"${Base64.encode(salt)}\",\"nonce\":\"${Base64.encode(nonce)}\",\"data\":\"${Base64.encode(data)}\"}\n"
    }

    fun decrypt(raw: String, password: String): String {
        val m = JSONObject(raw)
        val rounds = m.optInt("iterations")
        if (m.optInt("version") != 1 || m.optString("kdf") != "PBKDF2-HMAC-SHA256" || rounds !in 1..MOST_ROUNDS) {
            throw IOException("This backup was made by a newer CosmiStream. Update the app to restore it.")
        }
        return try {
            String(run(Cipher.DECRYPT_MODE, password, Base64.decode(m.getString("salt")), Base64.decode(m.getString("nonce")),
                rounds, Base64.decode(m.getString("data"))))
        } catch (e: GeneralSecurityException) {
            throw WrongPassword()
        } catch (e: RuntimeException) {
            throw WrongPassword()
        }
    }

    private fun run(mode: Int, password: String, salt: ByteArray, nonce: ByteArray, rounds: Int, data: ByteArray): ByteArray {
        // Hashed first, so what a system's PBKDF2 does with letters outside ASCII can't make two devices disagree.
        val text = Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray()
        val ascii = MessageDigest.getInstance("SHA-256").digest(text).joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(mode, SecretKeySpec(pbkdf2(ascii, salt, rounds), "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD("$FORMAT 1".toByteArray())
        return c.doFinal(data)
    }

    private fun pbkdf2(ascii: String, salt: ByteArray, rounds: Int): ByteArray = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(ascii.toCharArray(), salt, rounds, 256)).encoded
    } catch (e: java.security.NoSuchAlgorithmException) {
        pbkdf2ByHand(ascii, salt, rounds) // Android 7: only the SHA-1 variant is built in
    }

    /** One block is all a 256-bit key needs. */
    internal fun pbkdf2ByHand(ascii: String, salt: ByteArray, rounds: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(ascii.toByteArray(), "HmacSHA256")) }
        var u = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
        val out = u.copyOf()
        repeat(rounds - 1) {
            u = mac.doFinal(u)
            for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
        }
        return out
    }
}
