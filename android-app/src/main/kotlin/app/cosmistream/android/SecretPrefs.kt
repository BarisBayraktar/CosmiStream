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

    /** nonce + ciphertext of [len] bytes of [plain], for files; [aad] must be given again to open them. */
    fun sealBytes(aad: ByteArray, plain: ByteArray, len: Int = plain.size): ByteArray {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        c.updateAAD(aad)
        return nonce + c.doFinal(plain, 0, len)
    }

    /** Throws [GeneralSecurityException] when [sealed] was changed or [aad] differs. */
    fun openBytes(aad: ByteArray, sealed: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, NONCE))
        c.updateAAD(aad)
        return c.doFinal(sealed, NONCE, sealed.size - NONCE)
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

/** Where the data key comes from; a stand-in in tests. */
internal interface SecretKeys {
    /** Null while the key can't be had: asked again later. */
    fun box(): SecretBox?
    /** Out of reach for so long that sign-ins have to be allowed to be entered again. */
    fun givenUp(): Boolean
}

/** A preference store that may hold values it can't read right now; writes to those are refused. */
internal interface Lockable {
    fun isLocked(key: String): Boolean
    fun anyLocked(): Boolean
}

internal fun SharedPreferences.isLocked(key: String): Boolean = (this as? Lockable)?.isLocked(key) == true
internal fun SharedPreferences.anyLocked(): Boolean = (this as? Lockable)?.anyLocked() == true

/** For sign-ins: a refused write (see [Lockable]) must be reported, not pass for a sign-in. */
internal fun SharedPreferences.Editor.commitOrFail() {
    if (!commit()) throw java.io.IOException(AppI18n.t("Failed") + " · " + AppI18n.t("Try again"))
}

/**
 * Loads the key once, keeps only a success: the Keystore often fails just after a start and works a little later,
 * so a failure is tried again after a short, growing pause.
 */
internal class BoxRetry(private val now: () -> Long, private val load: (first: Boolean) -> SecretBox) {
    private var box: SecretBox? = null
    private var failures = 0
    private var nextTry = 0L

    @Synchronized fun get(): SecretBox? {
        box?.let { return it }
        if (failures > 0 && now() < nextTry) return null
        return try {
            load(failures == 0).also { box = it }
        } catch (e: Exception) {
            nextTry = now() + PAUSES[minOf(failures, PAUSES.lastIndex)]
            failures++
            null
        }
    }

    private companion object {
        val PAUSES = longArrayOf(1_000, 3_000, 10_000, 30_000, 60_000, 300_000)
    }
}

/**
 * Preference files whose texts are kept encrypted: sign-ins, add-on addresses (they carry debrid keys), IPTV logins.
 * The key is random, wrapped by a key that never leaves the Android Keystore, so a copy of the app's files (a rooted
 * device's dump, a backup) is of no use elsewhere. Numbers and switches stay readable.
 *
 * Callers use ordinary [SharedPreferences] calls. Existing readable values are encrypted when a file is first opened.
 * Where the Keystore doesn't work (it is faulty on some boxes), values are stored readable, as before.
 *
 * A stored encrypted value that can't be opened right now is not "no value": it reads as the default, but nothing
 * overwrites or removes it ([Lockable], commit() returns false), so it is back once the Keystore answers. Only after
 * days of failure may it be replaced, and then a copy is kept in the "_stash" file.
 */
internal class SecretPrefs internal constructor(
    private val raw: SharedPreferences,
    /** Large caches without anything secret (watched lists, id lookups), kept readable for speed. */
    private val plainKeys: Set<String>,
    private val keys: SecretKeys,
    private val stash: () -> SharedPreferences?
) : SharedPreferences, Lockable {

    private fun sealed(key: String?, value: String): String =
        if (key == null || key in plainKeys) value else keys.box()?.seal(key, value) ?: value

    private fun opened(key: String?, stored: String): String? =
        if (key == null || !SecretBox.isSealed(stored)) stored else keys.box()?.open(key, stored)

    private fun holdsSealed(key: String): Boolean = try {
        SecretBox.isSealed(raw.getString(key, null))
    } catch (e: ClassCastException) {
        runCatching { raw.getStringSet(key, null)?.any { SecretBox.isSealed(it) } == true }.getOrDefault(false)
    }

    override fun isLocked(key: String): Boolean = keys.box() == null && holdsSealed(key)

    override fun anyLocked(): Boolean = keys.box() == null && raw.all.values.any { v ->
        if (v is Set<*>) v.any { SecretBox.isSealed(it as? String) } else SecretBox.isSealed(v as? String)
    }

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
        // Locked away is still there.
        return v == null || opened(key, v) != null || key != null && isLocked(key)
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

    /** Held while [tidy] rewrites values and while a change is saved, so neither undoes the other. Reads don't take it. */
    private val writes = Any()

    private inner class Editor(private val e: SharedPreferences.Editor) : SharedPreferences.Editor {
        private var refused = false

        /** False when [key] holds something that can't be read now: it must not be overwritten. */
        private fun may(key: String?): Boolean {
            if (key == null || !isLocked(key)) return true
            if (keys.givenUp() && keep(key)) return true
            refused = true
            return false
        }

        /** Copies the unreadable value aside before it is replaced. */
        private fun keep(key: String): Boolean {
            val to = stash() ?: return false
            val old = raw.all[key]
            if (to.contains(key)) return true // the first one is the one worth keeping
            val ed = to.edit()
            if (old is Set<*>) ed.putStringSet(key, old.filterIsInstance<String>().toSet()) else ed.putString(key, old as? String)
            return ed.commit()
        }

        override fun putString(key: String?, value: String?) = apply { if (may(key)) e.putString(key, value?.let { sealed(key, it) }) }
        override fun putStringSet(key: String?, values: MutableSet<String>?) =
            apply { if (may(key)) e.putStringSet(key, values?.mapTo(LinkedHashSet()) { sealed(key, it) }) }
        override fun putInt(key: String?, value: Int) = apply { if (may(key)) e.putInt(key, value) }
        override fun putLong(key: String?, value: Long) = apply { if (may(key)) e.putLong(key, value) }
        override fun putFloat(key: String?, value: Float) = apply { if (may(key)) e.putFloat(key, value) }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (may(key)) e.putBoolean(key, value) }
        override fun remove(key: String?) = apply { if (may(key)) e.remove(key) }
        override fun clear() = apply {
            if (!anyLocked()) e.clear()
            else for (k in raw.all.keys) if (may(k)) e.remove(k)
        }
        override fun commit(): Boolean = synchronized(writes) { e.commit() } && !refused
        override fun apply() = synchronized(writes) { e.apply() }
    }

    /** Encrypts what is still readable. Nothing is dropped: what can't be opened just reads as absent. */
    internal fun tidy() {
        if (keys.box() == null) return
        synchronized(writes) { sealPlain() }
    }

    private fun sealPlain() {
        val ed = raw.edit()
        var changed = false
        for ((k, v) in raw.all) {
            if (k in plainKeys) continue
            when (v) {
                is String -> if (!SecretBox.isSealed(v)) { ed.putString(k, sealed(k, v)); changed = true }
                is Set<*> -> {
                    val all = v.filterIsInstance<String>()
                    if (all.any { !SecretBox.isSealed(it) }) {
                        ed.putStringSet(k, all.mapTo(LinkedHashSet()) { if (SecretBox.isSealed(it)) it else sealed(k, it) }); changed = true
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
            val p = synchronized(open) {
                open[name]?.let { return it }
                val app = ctx.applicationContext
                Vault.init(app)
                SecretPrefs(app.getSharedPreferences(name, Context.MODE_PRIVATE), plainKeys, Vault) {
                    app.getSharedPreferences(name + "_stash", Context.MODE_PRIVATE)
                }.also { open[name] = it }
            }
            // Outside the lock: opened by the start-up thread, this (the Keystore, then a write) held up the main thread
            // asking for the same file. It can read at once; what it saves waits for this.
            runCatching { p.tidy() }.onFailure { Log.w("CosmiSecrets", "Couldn't encrypt $name: ${it.javaClass.simpleName}") }
            return p
        }

        /** The device's own key, for other files that must be readable only here; null while it can't be had. */
        fun box(ctx: Context): SecretBox? {
            Vault.init(ctx.applicationContext)
            return Vault.box()
        }
    }

    /** The data key: kept in its own file, wrapped by an AES key inside the Android Keystore. */
    @OptIn(ExperimentalEncodingApi::class)
    private object Vault : SecretKeys {
        private const val FILE = "cosmistream_vault"
        private const val WRAPPED = "key"
        private const val LOST_SINCE = "lost_since"
        private const val FAIL_SINCE = "fail_since"
        private const val FAIL_STARTS = "fail_starts"
        private const val ALIAS = "cosmistream-secrets"
        private const val ATTEMPTS = 4
        /** A key counts as gone only when it is still gone this much later. */
        private const val LOST_CONFIRM_MS = 60_000L
        private const val GIVE_UP_MS = 24L * 60 * 60 * 1000
        private const val GIVE_UP_STARTS = 3
        private lateinit var app: Context
        private var counted = false
        private val retry = BoxRetry({ android.os.SystemClock.elapsedRealtime() }) { first -> attempt(first) }

        @Synchronized fun init(ctx: Context) { if (!::app.isInitialized) app = ctx }

        override fun box(): SecretBox? = retry.get()

        private fun vault() = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        override fun givenUp(): Boolean {
            val sp = vault()
            val since = sp.getLong(FAIL_SINCE, 0L)
            return since > 0 && System.currentTimeMillis() - since >= GIVE_UP_MS && sp.getInt(FAIL_STARTS, 0) >= GIVE_UP_STARTS
        }

        private fun attempt(first: Boolean): SecretBox {
            try {
                val box = load(first) ?: throw IllegalStateException("key not given back")
                if (vault().contains(FAIL_SINCE)) vault().edit().remove(FAIL_SINCE).remove(FAIL_STARTS).apply()
                return box
            } catch (e: Exception) {
                Log.w("CosmiSecrets", "Keystore unavailable: ${e.javaClass.simpleName}")
                if (!counted) {
                    counted = true
                    val sp = vault()
                    sp.edit().putLong(FAIL_SINCE, sp.getLong(FAIL_SINCE, 0L).takeIf { it > 0 } ?: System.currentTimeMillis())
                        .putInt(FAIL_STARTS, sp.getInt(FAIL_STARTS, 0) + 1).apply()
                }
                throw e
            }
        }

        private fun load(first: Boolean): SecretBox? {
            val sp = vault()
            val wrapped = sp.getString(WRAPPED, null)
            if (wrapped != null) {
                // The Keystore service is known to stumble right after a start, and some boxes then say the key is
                // missing or wrong: only an answer that stays the same, also a while later, counts.
                val now = System.currentTimeMillis()
                val lostSince = sp.getLong(LOST_SINCE, 0L)
                val confirming = lostSince > 0 && now - lostSince >= LOST_CONFIRM_MS
                val attempts = if (first || confirming) ATTEMPTS else 1
                var error: Exception? = null
                var lost = 0
                for (attempt in 0 until attempts) {
                    if (attempt > 0) Thread.sleep(80L * attempt)
                    try {
                        val master = master()
                        if (master != null) {
                            val box = SecretBox(cipher(Cipher.DECRYPT_MODE, master, Base64.decode(wrapped)))
                            if (lostSince > 0) sp.edit().remove(LOST_SINCE).apply()
                            return box
                        }
                        lost++
                    } catch (e: AEADBadTagException) {
                        lost++ // made again under the same name, or the file was changed
                    } catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) {
                        lost++
                    } catch (e: Exception) {
                        error = e
                    }
                }
                // Not lost, or not surely yet: leave everything as it is.
                if (lost != attempts) throw error ?: IllegalStateException("no key")
                if (!confirming) {
                    if (lostSince == 0L || now < lostSince) sp.edit().putLong(LOST_SINCE, now).apply()
                    throw IllegalStateException("no key")
                }
            }
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val fresh = Base64.encode(cipher(Cipher.ENCRYPT_MODE, master() ?: create(), key))
            // Used only once it is proven that the Keystore gives it back.
            if (!cipher(Cipher.DECRYPT_MODE, master()!!, Base64.decode(fresh)).contentEquals(key)) return null
            if (!sp.edit().putString(WRAPPED, fresh).remove(LOST_SINCE).commit()) return null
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
