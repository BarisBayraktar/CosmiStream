package app.cosmistream.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * A partial wake lock and a Wi-Fi lock: a foreground service alone doesn't keep the CPU awake with the screen off.
 * The wake lock always has a timeout, so it can't outlive a stuck owner by much; [set] renews it.
 */
internal class KeepAwake(context: Context, private val tag: String) {
    private val app = context.applicationContext
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    fun set(on: Boolean, timeoutMs: Long = 120_000L) {
        runCatching {
            if (!on) {
                cpu?.takeIf { it.isHeld }?.release()
                wifi?.takeIf { it.isHeld }?.release()
                return
            }
            val c = cpu ?: app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).also { it.setReferenceCounted(false); cpu = it }
            c.acquire(timeoutMs)
            @Suppress("DEPRECATION")
            val w = wifi ?: (app.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, tag).also { it.setReferenceCounted(false); wifi = it }
            if (!w.isHeld) w.acquire()
        }.onFailure { Log.w("CosmiAwake", "Couldn't keep the device awake", it) }
    }
}

/**
 * Foreground service (mediaPlayback) that keeps the process, CPU and Wi-Fi alive while the phone serves a cast: the
 * receiver reads through this device (relay or torrent), so a sleeping phone stalls the TV.
 */
class CastService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val awake by lazy { KeepAwake(this, "cosmistream:cast") }
    private val renew = object : Runnable {
        override fun run() {
            awake.set(true)
            main.postDelayed(this, 30_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, notification(intent?.getStringExtra(EXTRA_DEVICE).orEmpty()), type)
        } catch (e: Exception) {
            Log.w("CosmiCast", "Couldn't start the foreground service", e)
            stopSelf()
            return START_NOT_STICKY
        }
        // Stopped before it got here: startForeground() still had to be called.
        if (!wanted) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        main.removeCallbacks(renew)
        renew.run()
        return START_NOT_STICKY
    }

    /** Swiped away: the relay goes with the activity. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacks(renew)
        awake.set(false)
        super.onDestroy()
    }

    private fun notification(device: String): android.app.Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // The channel of the other playback service (YtPlaybackService).
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, AppI18n.t("Background playback"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, CosmiStreamActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cosmistream)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(if (device.isBlank()) "CosmiStream" else AppI18n.t("Casting to") + " " + device)
            .build()
    }

    companion object {
        private const val CHANNEL = "youtube_playback"
        private const val NOTIF_ID = 4713
        private const val EXTRA_DEVICE = "device"
        @Volatile private var wanted = false
        @Volatile private var running = false

        /** Call while the app is on screen. */
        fun start(ctx: Context, device: String = "") {
            wanted = true
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, CastService::class.java).putExtra(EXTRA_DEVICE, device)) }
                .onFailure { Log.w("CosmiCast", "Couldn't start the cast service", it) }
        }

        fun stop(ctx: Context) {
            wanted = false
            // Not yet in the foreground: stopping it now would crash the app; it stops itself when it gets there.
            if (running) ctx.stopService(Intent(ctx, CastService::class.java))
        }
    }
}
