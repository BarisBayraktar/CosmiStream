package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** AES-256-GCM for single preference values; the preference's name is bound in, so a value can't be moved to another. */
@OptIn(ExperimentalEncodingApi::class)
internal class SecretBox(key: ByteArray) {
    private val key = SecretKeySpec(key, "AES")
    /** Decrypted values by their encrypted text: preferences are read often, and AES + Base64 each time adds up. */
    private class Opened(val name: String, val value: String)
    private val opened = ConcurrentHashMap<String, Opened>()

    fun seal(name: String, value: String): String {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        c.updateAAD(name.toByteArray())
        val out = PREFIX + Base64.encode(nonce + c.doFinal(value.toByteArray()))
        remember(name, out, value)
        return out
    }

    /** The value; [stored] itself when it isn't encrypted; null when it can't be decrypted with this key. */
    fun open(name: String, stored: String): String? {
        if (!isSealed(stored)) return stored
        opened[stored]?.let { if (it.name == name) return it.value }
        return try {
            val raw = Base64.decode(stored.substring(PREFIX.length))
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw, 0, NONCE))
            c.updateAAD(name.toByteArray())
            String(c.doFinal(raw, NONCE, raw.size - NONCE)).also { remember(name, stored, it) }
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun remember(name: String, stored: String, value: String) {
        if (opened.size > 300) opened.clear()
        opened[stored] = Opened(name, value)
    }

    companion object {
        private const val PREFIX = "enc1:"
        private const val NONCE = 12
        private val random = SecureRandom()
        fun isSealed(v: String?) = v != null && v.startsWith(PREFIX)
    }
}

/**
 * Preference files whose texts are kept encrypted: sign-ins, add-on addresses (they carry debrid keys), IPTV logins.
 * The key is random, wrapped by a key that never leaves the Android Keystore, so a copy of the app's files (a rooted
 * device's dump, a backup) is of no use elsewhere. Numbers and switches stay readable.
 *
 * Callers use ordinary [SharedPreferences] calls. Existing readable values are encrypted when a file is first opened.
 * Where the Keystore doesn't work (it is faulty on some boxes), values stay as they were: a sign-in is never lost to it.
 */
internal class SecretPrefs private constructor(
    private val raw: SharedPreferences,
    /** Large caches without anything secret (watched lists, id lookups), kept readable for speed. */
    private val plainKeys: Set<String>
) : SharedPreferences {

    private fun sealed(key: String?, value: String): String =
        if (key == null || key in plainKeys) value else Vault.box()?.seal(key, value) ?: value

    private fun opened(key: String?, stored: String): String? =
        if (key == null || !SecretBox.isSealed(stored)) stored else Vault.box()?.open(key, stored)

    override fun getAll(): MutableMap<String, *> {
        val out = HashMap<String, Any?>()
        for ((k, v) in raw.all) when (v) {
            is String -> opened(k, v)?.let { out[k] = it }
            is Set<*> -> out[k] = v.filterIsInstance<String>().mapNotNull { opened(k, it) }.toSet()
            else -> out[k] = v
        }
        return out
    }

    override fun getString(key: String?, defValue: String?): String? {
        val v = raw.getString(key, null) ?: return defValue
        return opened(key, v) ?: defValue
    }

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
        val v = raw.getStringSet(key, null) ?: return defValues
        val out = v.mapNotNullTo(LinkedHashSet()) { opened(key, it) }
        return if (out.isEmpty() && v.isNotEmpty()) defValues else out
    }

    override fun contains(key: String?): Boolean {
        if (!raw.contains(key)) return false
        // Not a text: a number, switch or set. Asking this way spares a copy of the whole file.
        val v = try { raw.getString(key, null) } catch (e: ClassCastException) { return true }
        return v == null || opened(key, v) != null
    }

    override fun getInt(key: String?, defValue: Int): Int = raw.getInt(key, defValue)
    override fun getLong(key: String?, defValue: Long): Long = raw.getLong(key, defValue)
    override fun getFloat(key: String?, defValue: Float): Float = raw.getFloat(key, defValue)
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = raw.getBoolean(key, defValue)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) =
        raw.registerOnSharedPreferenceChangeListener(l)
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) =
        raw.unregisterOnSharedPreferenceChangeListener(l)

    override fun edit(): SharedPreferences.Editor = Editor(raw.edit())

    private inner class Editor(private val e: SharedPreferences.Editor) : SharedPreferences.Editor {
        override fun putString(key: String?, value: String?) = apply { e.putString(key, value?.let { sealed(key, it) }) }
        override fun putStringSet(key: String?, values: MutableSet<String>?) =
            apply { e.putStringSet(key, values?.mapTo(LinkedHashSet()) { sealed(key, it) }) }
        override fun putInt(key: String?, value: Int) = apply { e.putInt(key, value) }
        override fun putLong(key: String?, value: Long) = apply { e.putLong(key, value) }
        override fun putFloat(key: String?, value: Float) = apply { e.putFloat(key, value) }
        override fun putBoolean(key: String?, value: Boolean) = apply { e.putBoolean(key, value) }
        override fun remove(key: String?) = apply { e.remove(key) }
        override fun clear() = apply { e.clear() }
        override fun commit(): Boolean = e.commit()
        override fun apply() = e.apply()
    }

    /** Encrypts what is still readable, and drops what no key can open any more. */
    private fun tidy() {
        val ed = raw.edit()
        var changed = false
        for ((k, v) in raw.all) {
            if (k in plainKeys) continue
            when (v) {
                is String -> {
                    if (SecretBox.isSealed(v)) {
                        if (Vault.keyWasLost && opened(k, v) == null) { ed.remove(k); changed = true }
                    } else if (Vault.box() != null) {
                        ed.putString(k, sealed(k, v)); changed = true
                    }
                }
                is Set<*> -> {
                    val all = v.filterIsInstance<String>()
                    if (all.any { !SecretBox.isSealed(it) } && Vault.box() != null) {
                        ed.putStringSet(k, all.mapTo(LinkedHashSet()) { if (SecretBox.isSealed(it)) it else sealed(k, it) }); changed = true
                    } else if (Vault.keyWasLost && all.isNotEmpty() && all.none { opened(k, it) != null }) {
                        ed.remove(k); changed = true
                    }
                }
            }
        }
        if (changed) ed.commit()
    }

    companion object {
        private val open = ConcurrentHashMap<String, SecretPrefs>()

        fun open(ctx: Context, name: String, plainKeys: Set<String> = emptySet()): SharedPreferences {
            open[name]?.let { return it }
            synchronized(open) {
                open[name]?.let { return it }
                val app = ctx.applicationContext
                Vault.init(app)
                val p = SecretPrefs(app.getSharedPreferences(name, Context.MODE_PRIVATE), plainKeys)
                runCatching { p.tidy() }.onFailure { Log.w("CosmiSecrets", "Couldn't encrypt $name: ${it.javaClass.simpleName}") }
                open[name] = p
                return p
            }
        }
    }

    /** The data key: kept in its own file, wrapped by an AES key inside the Android Keystore. */
    @OptIn(ExperimentalEncodingApi::class)
    private object Vault {
        private const val FILE = "cosmistream_vault"
        private const val WRAPPED = "key"
        private const val ALIAS = "cosmistream-secrets"
        private const val ATTEMPTS = 4
        private lateinit var app: Context
        private var tried = false
        private var box: SecretBox? = null

        /** The Keystore's key is gone for good (app data copied to another device, Keystore wiped by the system). */
        @Volatile var keyWasLost = false
            private set

        @Synchronized fun init(ctx: Context) { if (!::app.isInitialized) app = ctx }

        @Synchronized fun box(): SecretBox? {
            if (!tried) {
                tried = true
                box = runCatching { load() }.onFailure { Log.w("CosmiSecrets", "Keystore unavailable: ${it.javaClass.simpleName}") }.getOrNull()
            }
            return box
        }

        private fun load(): SecretBox? {
            val sp = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val wrapped = sp.getString(WRAPPED, null)
            if (wrapped != null) {
                // The Keystore service is known to stumble right after a start, and some boxes then say the key is
                // missing or wrong: only an answer that stays the same counts.
                var error: Exception? = null
                var lost = 0
                for (attempt in 0 until ATTEMPTS) {
                    if (attempt > 0) Thread.sleep(80L * attempt)
                    try {
                        val master = master()
                        if (master != null) return SecretBox(cipher(Cipher.DECRYPT_MODE, master, Base64.decode(wrapped)))
                        lost++
                    } catch (e: AEADBadTagException) {
                        lost++ // made again under the same name, or the file was changed
                    } catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) {
                        lost++
                    } catch (e: Exception) {
                        error = e
                    }
                }
                keyWasLost = lost == ATTEMPTS
                // Not lost, only out of reach: leave everything as it is and work without it until the next start.
                if (!keyWasLost) throw error ?: IllegalStateException("no key")
            }
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val fresh = Base64.encode(cipher(Cipher.ENCRYPT_MODE, master() ?: create(), key))
            // Used only once it is proven that the Keystore gives it back.
            if (!cipher(Cipher.DECRYPT_MODE, master()!!, Base64.decode(fresh)).contentEquals(key)) return null
            if (!sp.edit().putString(WRAPPED, fresh).commit()) return null
            return SecretBox(key)
        }

        private fun master(): SecretKey? {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return if (ks.containsAlias(ALIAS)) ks.getKey(ALIAS, null) as? SecretKey else null
        }

        private fun create(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }

        /** nonce + ciphertext; the Keystore picks the nonce itself. */
        private fun cipher(mode: Int, master: SecretKey, data: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            if (mode == Cipher.ENCRYPT_MODE) {
                c.init(mode, master)
                return c.iv + c.doFinal(data)
            }
            c.init(mode, master, GCMParameterSpec(128, data, 0, 12))
            return c.doFinal(data, 12, data.size - 12)
        }
    }
}
