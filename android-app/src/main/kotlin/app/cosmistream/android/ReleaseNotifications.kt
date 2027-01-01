package app.cosmistream.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class NotifierException(message: String, val status: Int = 0) : Exception(message)

/** Client for the self-hosted CosmiStream notifier (`/v1`). Blocking IO: call off the main thread only. */
internal class NotifierClient(
    private val base: String,
    private val token: String,
    private val userAgent: String,
    /** Per-install secret ([ReleaseNotifications.deviceKey]) sent on device PUT / DELETE / test requests. */
    private val deviceKey: String? = null
) {

    /** `GET /v1/health`; the server version. */
    fun health(): String = call("GET", "/v1/health", null).optString("version")

    /** `GET /v1/vapid`; the server's VAPID public key (base64url P-256). */
    fun vapid(): String = call("GET", "/v1/vapid", null).optString("publicKey").trim()
        .takeIf { it.length in 40..200 } ?: throw NotifierException("The notifier sent no VAPID key")

    /** `PUT /v1/devices/{id}`; number of follows the server stored. */
    fun putDevice(deviceId: String, body: JSONObject): Int = call("PUT", "/v1/devices/$deviceId", body).optInt("follows", -1)

    fun deleteDevice(deviceId: String) { call("DELETE", "/v1/devices/$deviceId", null) }

    fun test(deviceId: String) { call("POST", "/v1/devices/$deviceId/test", JSONObject()) }

    private fun call(method: String, path: String, body: JSONObject?): JSONObject {
        val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            // Never resend the bearer token to wherever a redirect points.
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Authorization", "Bearer $token")
            if (deviceKey != null && path.startsWith("/v1/devices/")) setRequestProperty("X-CosmiStream-Device-Key", deviceKey)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code < 400) conn.inputStream else conn.errorStream
            val text = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 256 * 1024) throw NotifierException("The notifier's response is too large")
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            val error = json?.takeIf { it.has("error") && !it.isNull("error") }?.optString("error")?.trim()?.take(300)
            if (code == 401 || code == 403) throw NotifierException("The notifier rejected the access token", code)
            if (code in 300..399) throw NotifierException("The notifier redirected (HTTP $code); use its final https:// address", code)
            if (code !in 200..299) throw NotifierException(error?.ifBlank { null } ?: "The notifier answered HTTP $code", code)
            if (json == null) {
                if (text.isBlank()) return JSONObject()
                throw NotifierException("That address doesn't look like a CosmiStream notifier", code)
            }
            if (json.has("ok") && !json.optBoolean("ok")) throw NotifierException(error?.ifBlank { null } ?: "The notifier reported an error", code)
            return json
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Release notifications: follows, notifier/UnifiedPush registration, the local WorkManager fallback and
 * posting notifications. Safe to call from any component (activity, push service, worker).
 */
internal object ReleaseNotifications {
    private const val TAG = "CosmiStreamNotify"
    const val INSTANCE = "default"
    private const val WORK_PERIODIC = "release-check"
    private const val WORK_NOW = "release-check-now"
    private const val SYNC_DEBOUNCE_MS = 2_500L

    // Main prefs (shared with the activity; library_ids / item_cache are the activity's).
    private const val KEY_ENABLED = "notify_enabled"
    private const val KEY_FOLLOWS = "notify_follows"
    private const val KEY_MUTED = "notify_muted"
    private const val KEY_LOCAL_STATE = "notify_local_state"
    private const val KEY_LOCAL_LAST = "notify_local_last"
    private const val KEY_LOCAL_RESULT = "notify_local_result"

    // Private notifier prefs (excluded from backups: holds the access token).
    const val NOTIFIER_PREFS = "cosmistream_notifier"
    private const val KEY_SERVER = "server"
    private const val KEY_TOKEN = "token"
    private const val KEY_DEVICE = "device_id"
    private const val KEY_DEVICE_KEY = "device_key"
    private const val KEY_VAPID = "vapid"
    private const val KEY_LOCAL_VAPID = "local_vapid"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_P256DH = "p256dh"
    private const val KEY_AUTH = "auth"
    private const val KEY_REGISTERED = "registered"
    private const val KEY_STATUS = "status"
    private const val KEY_STATUS_ERROR = "status_error"
    const val KEY_STATUS_REV = "status_rev"
    private const val KEY_LAST_SYNC = "last_sync"
    @Volatile private var ignoreUnregisterUntilMs = 0L

    enum class Mode { OFF, PUSH, LOCAL }

    private val main by lazy { Handler(Looper.getMainLooper()) }
    /** Notifier requests, in order. */
    private val syncExecutor = Executors.newSingleThreadExecutor()
    /** Poster downloads + posting, apart from sync so a slow image never delays registration. */
    private val postExecutor = Executors.newSingleThreadExecutor()
    private val localLock = Any()
    private var syncRunnable: Runnable? = null

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)
    fun notifierPrefs(ctx: Context): SharedPreferences = SecretPrefs.open(ctx, NOTIFIER_PREFS)

    fun userAgent(ctx: Context): String {
        val v = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "dev"
        return "CosmiStream-Android/$v"
    }

    // region follows

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ENABLED, false)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled && !isDistributorRegistered(ctx)) {
            val all = installedDistributors(ctx)
            val pick = distributor(ctx)?.takeIf { it in all } ?: all.firstOrNull()
            if (pick != null) register(ctx, pick)
        }
        followsChanged(ctx)
    }

    /** The last parse of the stored follows: every Details page asks. */
    @Volatile
    private var parsedFollows: Pair<String?, List<Follow>>? = null

    fun explicitFollows(ctx: Context): List<Follow> {
        val raw = prefs(ctx).getString(KEY_FOLLOWS, null)
        parsedFollows?.let { if (it.first == raw) return it.second }
        return FollowSet.parseExplicit(raw).also { parsedFollows = raw to it }
    }

    fun isExplicitlyFollowed(ctx: Context, id: String): Boolean = explicitFollows(ctx).any { it.id == id }

    fun follow(ctx: Context, f: Follow) {
        if (!FollowSet.isValidId(f.id) || !FollowSet.isValidType(f.type)) return
        val list = explicitFollows(ctx).filter { it.id != f.id } + f.copy(fromLibrary = false)
        prefs(ctx).edit().putString(KEY_FOLLOWS, FollowSet.encodeExplicit(list)).apply()
        followsChanged(ctx)
    }

    fun unfollow(ctx: Context, id: String) {
        val list = explicitFollows(ctx).filter { it.id != id }
        prefs(ctx).edit().putString(KEY_FOLLOWS, FollowSet.encodeExplicit(list)).apply()
        followsChanged(ctx)
    }

    fun muted(ctx: Context): Set<String> = prefs(ctx).getStringSet(KEY_MUTED, emptySet()).orEmpty().toSet()

    fun setMuted(ctx: Context, id: String, muted: Boolean) {
        val set = muted(ctx).toMutableSet()
        if (muted) set += id else set -= id
        prefs(ctx).edit().putStringSet(KEY_MUTED, set).apply()
        followsChanged(ctx)
    }

    fun librarySeries(ctx: Context): List<Follow> {
        val p = prefs(ctx)
        // The active profile's Library (each profile has its own; see ProfileData).
        return FollowSet.librarySeries(
            p.getStringSet(ProfileData.activeKey(p, "library_ids"), emptySet()).orEmpty().toSet(),
            p.getString(ProfileData.activeKey(p, "item_cache"), null)
        )
    }

    fun effectiveFollows(ctx: Context): List<Follow> = FollowSet.effective(explicitFollows(ctx), librarySeries(ctx), muted(ctx))

    /** Library, follow or mute state changed: re-send the follow list (debounced) and re-pick the mode. */
    fun followsChanged(ctx: Context) {
        val app = ctx.applicationContext
        applyMode(app)
        scheduleSync(app, SYNC_DEBOUNCE_MS)
    }

    // endregion

    // region notifier config & mode

    fun server(ctx: Context): String = notifierPrefs(ctx).getString(KEY_SERVER, "").orEmpty()
    fun token(ctx: Context): String = notifierPrefs(ctx).getString(KEY_TOKEN, "").orEmpty()
    fun isPushConfigured(ctx: Context): Boolean = server(ctx).isNotBlank() && token(ctx).isNotBlank()
    fun endpoint(ctx: Context): String? = notifierPrefs(ctx).getString(KEY_ENDPOINT, null)
    fun lastSync(ctx: Context): Long = notifierPrefs(ctx).getLong(KEY_LAST_SYNC, 0L)

    fun deviceId(ctx: Context): String {
        val p = notifierPrefs(ctx)
        p.getString(KEY_DEVICE, null)?.takeIf { NotifierConfig.isValidDeviceId(it) }?.let { return it }
        synchronized(this) {
            p.getString(KEY_DEVICE, null)?.takeIf { NotifierConfig.isValidDeviceId(it) }?.let { return it }
            val id = NotifierConfig.newDeviceId()
            p.edit().putString(KEY_DEVICE, id).commit()
            return id
        }
    }

    /**
     * Per-install secret proving to the notifier that device-specific requests come from this install:
     * 32 SecureRandom bytes, base64url without padding (43 characters). Kept in the notifier prefs, which are
     * excluded from backups.
     */
    fun deviceKey(ctx: Context): String {
        val p = notifierPrefs(ctx)
        p.getString(KEY_DEVICE_KEY, null)?.takeIf { NotifierConfig.isValidDeviceKey(it) }?.let { return it }
        synchronized(this) {
            p.getString(KEY_DEVICE_KEY, null)?.takeIf { NotifierConfig.isValidDeviceKey(it) }?.let { return it }
            val key = NotifierConfig.newDeviceKey()
            p.edit().putString(KEY_DEVICE_KEY, key).commit()
            return key
        }
    }

    fun distributor(ctx: Context): String? = runCatching { UnifiedPush.getAckDistributor(ctx) }.getOrNull()
        ?: runCatching { UnifiedPush.getSavedDistributor(ctx) }.getOrNull()

    fun installedDistributors(ctx: Context): List<String> = runCatching { UnifiedPush.getDistributors(ctx) }.getOrDefault(emptyList())

    fun isDistributorRegistered(ctx: Context): Boolean =
        endpoint(ctx) != null && runCatching { UnifiedPush.getAckDistributor(ctx) }.getOrNull() != null

    /** Push is in charge once the distributor gave an endpoint and the notifier accepted this device. */
    fun isPushReady(ctx: Context): Boolean {
        val p = notifierPrefs(ctx)
        return isPushConfigured(ctx) && p.getString(KEY_ENDPOINT, null) != null && p.getBoolean(KEY_REGISTERED, false) &&
            runCatching { UnifiedPush.getAckDistributor(ctx) }.getOrNull() != null
    }

    /** Normalizes a VAPID public key to unpadded base64url (required by UnifiedPush 3.x VAPID_REGEX). */
    internal fun normalizeVapid(raw: String?): String? {
        val s = raw?.trim()?.replace('+', '-')?.replace('/', '_')?.trimEnd('=') ?: return null
        return s.takeIf { it.length == 87 && it.startsWith("B") && it.all { c -> c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' } }
    }

    /**
     * Generates (once) and stores a valid RFC 8292 P-256 uncompressed public key (87-char base64url)
     * so distributors like Sunup (Mozilla Autopush) accept UnifiedPush registration even before a
     * self-hosted notifier server is connected.
     */
    internal fun localVapidKey(ctx: Context): String {
        val p = notifierPrefs(ctx)
        normalizeVapid(p.getString(KEY_LOCAL_VAPID, null))?.let { return it }
        synchronized(this) {
            normalizeVapid(p.getString(KEY_LOCAL_VAPID, null))?.let { return it }
            val key = generateP256VapidPublicKey()
            p.edit().putString(KEY_LOCAL_VAPID, key).commit()
            return key
        }
    }

    internal fun generateP256VapidPublicKey(): String {
        val kpg = java.security.KeyPairGenerator.getInstance("EC")
        kpg.initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        val pub = kpg.generateKeyPair().public as java.security.interfaces.ECPublicKey
        val uncompressed = ByteArray(65)
        uncompressed[0] = 0x04
        copyFixed32(pub.w.affineX.toByteArray(), uncompressed, 1)
        copyFixed32(pub.w.affineY.toByteArray(), uncompressed, 33)
        return Base64Compat.encodeUrlNoPad(uncompressed)
    }

    private fun copyFixed32(src: ByteArray, dst: ByteArray, dstOffset: Int) {
        var sOff = 0
        var len = src.size
        while (len > 32 && sOff < src.size && src[sOff] == 0.toByte()) { sOff++; len-- }
        val copyLen = len.coerceAtMost(32)
        val pad = 32 - copyLen
        System.arraycopy(src, sOff + (len - copyLen), dst, dstOffset + pad, copyLen)
    }

    private fun effectiveVapid(ctx: Context): String {
        val serverVapid = if (isPushConfigured(ctx)) normalizeVapid(notifierPrefs(ctx).getString(KEY_VAPID, null)) else null
        return serverVapid ?: localVapidKey(ctx)
    }

    fun mode(ctx: Context): Mode = when {
        !isEnabled(ctx) -> Mode.OFF
        isPushReady(ctx) -> Mode.PUSH
        else -> Mode.LOCAL
    }

    fun status(ctx: Context): Pair<String, Boolean>? {
        val p = notifierPrefs(ctx)
        val s = p.getString(KEY_STATUS, null) ?: return null
        return s to p.getBoolean(KEY_STATUS_ERROR, false)
    }

    private fun setStatus(ctx: Context, message: String?, error: Boolean, edit: (SharedPreferences.Editor) -> Unit = {}) {
        val p = notifierPrefs(ctx)
        val ed = p.edit()
        edit(ed)
        if (message == null) ed.remove(KEY_STATUS) else ed.putString(KEY_STATUS, message)
        ed.putBoolean(KEY_STATUS_ERROR, error)
        ed.putInt(KEY_STATUS_REV, p.getInt(KEY_STATUS_REV, 0) + 1)
        ed.apply()
    }

    /** Schedules (or cancels) the local fallback worker so it runs exactly when push isn't in charge. */
    fun applyMode(ctx: Context) {
        val wm = runCatching { WorkManager.getInstance(ctx.applicationContext) }.getOrNull() ?: return
        if (mode(ctx) == Mode.LOCAL) {
            val request = PeriodicWorkRequestBuilder<ReleaseCheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(15, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            wm.cancelUniqueWork(WORK_PERIODIC)
        }
    }

    /** Runs the local check once soon (Settings → "Check now"). */
    fun checkNow(ctx: Context) {
        val request = OneTimeWorkRequestBuilder<ReleaseCheckWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx.applicationContext).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.REPLACE, request)
    }

    /** App start: channels, refresh the UnifiedPush registration, re-send follows, pick the mode. */
    fun onAppStart(ctx: Context) {
        val app = ctx.applicationContext
        ensureChannels(app)
        val p = notifierPrefs(app)
        val ack = runCatching { UnifiedPush.getAckDistributor(app) }.getOrNull()
        val saved = runCatching { UnifiedPush.getSavedDistributor(app) }.getOrNull()
        val dist = ack ?: saved
        if (dist != null && (isPushConfigured(app) || isEnabled(app) || endpoint(app) != null)) {
            // Re-registering is cheap and ensures Sunup / ntfy keeps CosmiStream registered and refreshes endpoint.
            val vapid = effectiveVapid(app)
            runCatching {
                UnifiedPush.saveDistributor(app, dist)
                UnifiedPush.register(app, INSTANCE, "CosmiStream", vapid)
            }.onFailure { Log.w(TAG, "UnifiedPush re-register failed: ${LogRedact.err(it)}") }
        }
        if (isPushConfigured(app) && p.getString(KEY_ENDPOINT, null) != null) scheduleSync(app, SYNC_DEBOUNCE_MS)
        // Do not initialize WorkManager on an ordinary app launch when release notifications have never been
        // configured. Setting/follow changes still call applyMode() directly, so disabling the feature cancels an
        // existing periodic job at the time it is disabled.
        if (isEnabled(app) || isPushConfigured(app) || endpoint(app) != null) applyMode(app)
    }

    /**
     * First step of Connect (blocking, off the main thread): checks the server and token and stores them with the
     * server's VAPID key. Throws [NotifierException] / IO errors.
     */
    fun prepare(ctx: Context, server: String, token: String): String {
        val client = NotifierClient(server, token, userAgent(ctx))
        val rawVapid = client.vapid()
        val vapid = normalizeVapid(rawVapid) ?: rawVapid
        val app = ctx.applicationContext
        val changed = server != server(app)
        val ed = notifierPrefs(app).edit().putString(KEY_SERVER, server).putString(KEY_TOKEN, token).putString(KEY_VAPID, vapid)
        if (changed) ed.putBoolean(KEY_REGISTERED, false)
        ed.commitOrFail()
        setStatus(app, "Server OK · waiting for the push distributor…", false)
        return vapid
    }

    /** Registers CosmiStream with [distributorPkg] using the notifier's VAPID key (or a local P-256 VAPID key for Sunup). */
    fun register(ctx: Context, distributorPkg: String) {
        val app = ctx.applicationContext
        val vapid = effectiveVapid(app)
        val current = runCatching { UnifiedPush.getAckDistributor(app) }.getOrNull()
        if (current != null && current != distributorPkg) {
            // Switching distributors: guard against the old distributor's late UNREGISTERED broadcast clobbering our new registration.
            ignoreUnregisterUntilMs = System.currentTimeMillis() + 5_000L
            runCatching { UnifiedPush.unregister(app, INSTANCE) }
            setStatus(app, "Switching distributor…", false) { it.remove(KEY_ENDPOINT).putBoolean(KEY_REGISTERED, false) }
        } else {
            setStatus(app, "Registering with push distributor…", false)
        }
        runCatching {
            UnifiedPush.saveDistributor(app, distributorPkg)
            UnifiedPush.register(app, INSTANCE, "CosmiStream", vapid)
        }.onFailure {
            Log.w(TAG, "UnifiedPush register failed: ${LogRedact.err(it)}")
            setStatus(app, "The distributor rejected the registration (${it.message ?: it.javaClass.simpleName})", true)
        }
        applyMode(app)
    }

    /** Uses UnifiedPush 3.x's LinkActivity / default-distributor flow from an Activity, then registers. */
    fun linkAndRegister(activity: android.app.Activity, onDone: (Boolean) -> Unit = {}) {
        val app = activity.applicationContext
        runCatching {
            UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { ok ->
                if (ok) {
                    val vapid = effectiveVapid(app)
                    setStatus(app, "Registering with push distributor…", false)
                    runCatching { UnifiedPush.register(app, INSTANCE, "CosmiStream", vapid) }
                        .onFailure {
                            Log.w(TAG, "UnifiedPush register failed after link: ${LogRedact.err(it)}")
                            setStatus(app, "The distributor rejected the registration (${it.message ?: it.javaClass.simpleName})", true)
                        }
                }
                main.post { onDone(ok) }
            }
        }.onFailure {
            val fallback = installedDistributors(app).firstOrNull()
            if (fallback != null) {
                register(app, fallback)
                onDone(true)
            } else {
                onDone(false)
            }
        }
    }

    /** Unregisters CosmiStream from the UnifiedPush distributor without erasing a saved notifier URL. */
    fun unregisterDistributor(ctx: Context) {
        val app = ctx.applicationContext
        runCatching { UnifiedPush.unregister(app, INSTANCE) }
        runCatching { UnifiedPush.removeDistributor(app) }
        setStatus(app, "Unregistered from UnifiedPush distributor", false) { ed ->
            ed.remove(KEY_ENDPOINT).remove(KEY_P256DH).remove(KEY_AUTH).putBoolean(KEY_REGISTERED, false)
        }
        applyMode(app)
    }

    /** Forgets the notifier: deletes this device on the server (best effort) and unregisters from the distributor. */
    fun disconnect(ctx: Context) {
        val app = ctx.applicationContext
        val server = server(app)
        val token = token(app)
        val id = deviceId(app)
        runCatching { UnifiedPush.unregister(app, INSTANCE) }
        setStatus(app, null, false) { ed ->
            ed.remove(KEY_TOKEN).remove(KEY_VAPID).remove(KEY_ENDPOINT).remove(KEY_P256DH).remove(KEY_AUTH)
                .putBoolean(KEY_REGISTERED, false).remove(KEY_LAST_SYNC)
        }
        if (server.isNotBlank() && token.isNotBlank()) {
            syncExecutor.execute {
                runCatching { NotifierClient(server, token, userAgent(app), deviceKey(app)).deleteDevice(id) }
                    .onFailure { Log.w(TAG, "Device delete failed: ${LogRedact.err(it)}") }
            }
        }
        applyMode(app)
    }

    /** "Send test notification": through the notifier when push is set up, else posted locally. */
    fun sendTest(ctx: Context, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        if (!isPushReady(app)) {
            post(app, PushPayload(PushPayload.TEST, "", "", "CosmiStream test notification"))
            onDone(null)
            return
        }
        val client = NotifierClient(server(app), token(app), userAgent(app), deviceKey(app))
        val id = deviceId(app)
        syncExecutor.execute {
            val r = runCatching { client.test(id) }
            main.post { onDone(r.exceptionOrNull()?.let { errorText(it) }) }
        }
    }

    fun errorText(t: Throwable): String = when (t) {
        is NotifierException -> t.message ?: "Notifier error"
        is java.net.UnknownHostException -> "Couldn't find that server"
        is java.net.SocketTimeoutException -> "The notifier didn't answer in time"
        is java.net.ConnectException -> "Couldn't connect to the notifier"
        is javax.net.ssl.SSLException -> "Secure connection failed (${t.message ?: "TLS"})"
        else -> t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
    }

    private fun scheduleSync(ctx: Context, delayMs: Long) {
        if (!isPushConfigured(ctx) || endpoint(ctx) == null) return
        val app = ctx.applicationContext
        main.post {
            syncRunnable?.let { main.removeCallbacks(it) }
            val r = Runnable { syncExecutor.execute { syncNow(app) } }
            syncRunnable = r
            main.postDelayed(r, delayMs)
        }
    }

    /** `PUT /v1/devices/{id}` with the current endpoint and follows (blocking). */
    private fun syncNow(ctx: Context) {
        val p = notifierPrefs(ctx)
        val server = server(ctx)
        val token = token(ctx)
        val endpoint = p.getString(KEY_ENDPOINT, null) ?: return
        val p256dh = p.getString(KEY_P256DH, null) ?: return
        val auth = p.getString(KEY_AUTH, null) ?: return
        if (server.isBlank() || token.isBlank()) return
        // While notifications are off the device stays registered but follows nothing.
        val follows = if (isEnabled(ctx)) effectiveFollows(ctx) else emptyList()
        val lang = Locale.getDefault().language.ifBlank { "en" }
        val body = FollowSet.devicePayload(endpoint, p256dh, auth, follows, lang)
        try {
            val n = NotifierClient(server, token, userAgent(ctx), deviceKey(ctx)).putDevice(deviceId(ctx), body)
            val count = if (n >= 0) n else follows.size
            setStatus(ctx, "Connected · the notifier watches $count title${if (count == 1) "" else "s"} for you", false) {
                it.putBoolean(KEY_REGISTERED, true).putLong(KEY_LAST_SYNC, System.currentTimeMillis())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Device sync failed: ${LogRedact.err(e)}")
            val rejected = e is NotifierException && (e.status == 401 || e.status == 403 || e.status == 404 || e.status == 400)
            setStatus(ctx, "Couldn't update the notifier: ${errorText(e)}", true) {
                // A rejected token / device means push won't work: fall back to local checks. Network errors keep the mode.
                if (rejected) it.putBoolean(KEY_REGISTERED, false)
            }
        }
        main.post { applyMode(ctx) }
    }

    // UnifiedPush callbacks (from CosmiPushService)

    fun onNewEndpoint(ctx: Context, endpoint: PushEndpoint) {
        val app = ctx.applicationContext
        val keys = endpoint.pubKeySet
        val changed = endpoint.url != endpoint(app)
        if (keys == null && isPushConfigured(app)) {
            setStatus(app, "The distributor gave no encryption keys; update it and reconnect", true) { ed ->
                ed.putString(KEY_ENDPOINT, endpoint.url)
            }
            return
        }
        val distPkg = distributor(app)
        val distName = distPkg?.let {
            runCatching { app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(it, 0)).toString() }.getOrNull()
        } ?: "UnifiedPush"
        val msg = when {
            isPushConfigured(app) -> if (changed) "Distributor connected · registering with the notifier…" else status(app)?.first
            else -> "Registered with $distName · endpoint active"
        }
        setStatus(app, msg, false) { ed ->
            ed.putString(KEY_ENDPOINT, endpoint.url)
            if (keys != null) ed.putString(KEY_P256DH, keys.pubKey).putString(KEY_AUTH, keys.auth)
        }
        if (isPushConfigured(app)) scheduleSync(app, if (changed) 0L else SYNC_DEBOUNCE_MS)
        main.post { applyMode(app) }
    }

    fun onRegistrationFailed(ctx: Context, reason: FailedReason) {
        val app = ctx.applicationContext
        val msg = when (reason) {
            FailedReason.NETWORK -> "The distributor couldn't reach its push server; it retries when online"
            FailedReason.ACTION_REQUIRED -> "Open your distributor app and finish its setup (e.g. sign in), then connect again"
            FailedReason.VAPID_REQUIRED -> "The distributor needs a VAPID key; tap Register again"
            else -> "The distributor couldn't register CosmiStream ($reason)"
        }
        setStatus(app, msg, true) { it.putBoolean(KEY_REGISTERED, false) }
        main.post { applyMode(app) }
    }

    fun onUnregistered(ctx: Context) {
        val app = ctx.applicationContext
        if (System.currentTimeMillis() < ignoreUnregisterUntilMs) return
        val connected = isPushConfigured(app)
        setStatus(app, if (connected) "The distributor dropped CosmiStream's registration; connect again" else null, connected) {
            it.remove(KEY_ENDPOINT).remove(KEY_P256DH).remove(KEY_AUTH).putBoolean(KEY_REGISTERED, false)
        }
        main.post { applyMode(app) }
    }

    fun onPush(ctx: Context, content: ByteArray) {
        val app = ctx.applicationContext
        if (!isEnabled(app)) return
        val payload = PushPayload.parse(content) ?: run { Log.w(TAG, "Ignoring malformed push (${content.size} bytes)"); return }
        if (payload.kind != PushPayload.TEST) {
            // Unfollowed (or muted) since the server last heard from us.
            val follow = effectiveFollows(app).firstOrNull { it.id == payload.id } ?: return
            post(app, if (payload.poster == null) payload.copy(poster = follow.poster?.takeIf { it.startsWith("https://") }) else payload)
            return
        }
        post(app, payload.copy(poster = null))
    }

    // endregion

    // region local fallback

    fun localLastRun(ctx: Context): Long = prefs(ctx).getLong(KEY_LOCAL_LAST, 0L)
    fun localLastResult(ctx: Context): String? = prefs(ctx).getString(KEY_LOCAL_RESULT, null)

    /** One pass of the local check (blocking; worker thread). */
    fun runLocalCheck(ctx: Context) = synchronized(localLock) {
        if (mode(ctx) != Mode.LOCAL) return@synchronized
        val follows = effectiveFollows(ctx)
        var state = LocalReleaseCheck.State.parse(prefs(ctx).getString(KEY_LOCAL_STATE, null))
        val now = Instant.now()
        val ua = userAgent(ctx)
        var failures = 0
        var posted = 0
        for (f in follows) {
            val meta = try {
                Cinemeta.meta(f.type, f.id, ua)
            } catch (e: Exception) {
                failures++
                continue
            } ?: continue
            val (events, next) = LocalReleaseCheck.check(f, ReleaseInfo(meta.released, meta.videos), state, now)
            state = next
            val poster = f.poster ?: meta.poster
            for (e in events) {
                postBlocking(ctx, if (e.poster == null) e.copy(poster = poster?.takeIf { it.startsWith("https://") }) else e)
                posted++
            }
        }
        state = state.retain(follows.mapTo(HashSet()) { it.id })
        val result = when {
            follows.isEmpty() -> "Nothing followed yet"
            failures == follows.size -> "Couldn't reach Cinemeta"
            failures > 0 -> "Checked ${follows.size - failures} of ${follows.size} titles"
            else -> "Checked ${follows.size} title${if (follows.size == 1) "" else "s"}"
        } + if (posted > 0) " · $posted new" else ""
        prefs(ctx).edit()
            .putString(KEY_LOCAL_STATE, state.toJson())
            .putLong(KEY_LOCAL_LAST, System.currentTimeMillis())
            .putString(KEY_LOCAL_RESULT, result)
            .apply()
        setStatus(ctx, status(ctx)?.first, status(ctx)?.second ?: false)
    }

    // endregion

    // region posting

    fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(listOf(
            NotificationChannel(ReleaseTexts.CHANNEL_EPISODES, AppI18n.t("New episodes"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = AppI18n.t("New episodes of series you follow")
            },
            NotificationChannel(ReleaseTexts.CHANNEL_MOVIES, AppI18n.t("Movie releases"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = AppI18n.t("Followed movies coming out or out now")
            },
            NotificationChannel(ReleaseTexts.CHANNEL_TEST, AppI18n.t("Test"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = AppI18n.t("Test notifications from Settings")
            }
        ))
    }

    fun post(ctx: Context, payload: PushPayload) {
        val app = ctx.applicationContext
        postExecutor.execute { runCatching { postBlocking(app, payload) }.onFailure { Log.w(TAG, "Posting failed", it) } }
    }

    private fun postBlocking(ctx: Context, p: PushPayload) {
        if (!canPost(ctx)) return
        AppI18n.ensure(ctx)
        ensureChannels(ctx)
        val t = ReleaseTexts.of(p, Instant.now(), ZoneId.systemDefault(), AppI18n.locale())
        val intent = Intent(ctx, CosmiStreamActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            if (p.kind != PushPayload.TEST) {
                val season = if (p.kind == PushPayload.EPISODE) p.season else null
                val episode = if (p.kind == PushPayload.EPISODE) p.episode else null
                data = Uri.parse(DetailsLink(p.type, p.id, season, episode).toUri())
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val notifId = t.key.hashCode()
        val pending = PendingIntent.getActivity(ctx, notifId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val poster = p.poster?.let { loadPoster(it) }
        val builder = NotificationCompat.Builder(ctx, t.channel)
            .setSmallIcon(R.drawable.ic_stat_cosmistream)
            .setContentTitle(t.title)
            .setContentText(t.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(t.text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setGroup(t.group)
            .setWhen(System.currentTimeMillis())
        if (poster != null) builder.setLargeIcon(poster)
        val nm = NotificationManagerCompat.from(ctx)
        try {
            nm.notify(notifId, builder.build())
            if (p.kind != PushPayload.TEST) {
                // Group summary per show (the system shows it once a show has several notifications).
                val summary = NotificationCompat.Builder(ctx, t.channel)
                    .setSmallIcon(R.drawable.ic_stat_cosmistream)
                    .setContentTitle(p.title)
                    .setContentText(t.title)
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setGroup(t.group)
                    .setGroupSummary(true)
                    .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                    .build()
                nm.notify(t.group.hashCode(), summary)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission revoked", e)
        }
    }

    /** Poster for the large icon: small, with tight timeouts, no redirects, public HTTPS only; null on any failure. */
    private fun loadPoster(url: String): Bitmap? = runCatching {
        val parsed = URL(url)
        if (!parsed.protocol.equals("https", ignoreCase = true)) return@runCatching null
        val host = parsed.host.orEmpty().lowercase()
        if (host.isBlank() || host == "localhost" || host.endsWith(".local")) return@runCatching null
        val addrs = java.net.InetAddress.getAllByName(host)
        if (addrs.any { it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress }) {
            return@runCatching null
        }
        val conn = (parsed.openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 6_000
            instanceFollowRedirects = false
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val bytes = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 4 * 1024 * 1024) return@runCatching null
                }
                out.toByteArray()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 256 && bounds.outHeight / (sample * 2) >= 256) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    // endregion
}

/** UnifiedPush entry point (declared in the manifest with the connector's PUSH_EVENT action). */
class CosmiPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        if (instance == ReleaseNotifications.INSTANCE) ReleaseNotifications.onNewEndpoint(this, endpoint)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        if (instance != ReleaseNotifications.INSTANCE) return
        // Only RFC 8291 (Web Push) messages the connector decrypted with this device's keys: the notifier always
        // encrypts, and anyone who learns the endpoint URL (e.g. an ntfy topic) could otherwise inject notifications.
        if (!message.decrypted) return
        ReleaseNotifications.onPush(this, message.content)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        if (instance == ReleaseNotifications.INSTANCE) ReleaseNotifications.onRegistrationFailed(this, reason)
    }

    override fun onUnregistered(instance: String) {
        if (instance == ReleaseNotifications.INSTANCE) ReleaseNotifications.onUnregistered(this)
    }
}

/** Local fallback: checks Cinemeta for followed titles every few hours when push isn't set up. */
class ReleaseCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        ReleaseNotifications.runLocalCheck(applicationContext)
        return Result.success()
    }
}
