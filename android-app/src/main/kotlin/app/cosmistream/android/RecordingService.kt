package app.cosmistream.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service (dataSync) that keeps the process and the device awake while a Live TV recording runs or is about
 * to start ([Recorder]); shows what is being recorded, and stops itself when nothing is left. Recordings further away
 * wait for their alarm ([RecordingReceiver]) without it: Android 15 allows such a service six hours a day.
 */
class RecordingService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            Recorder.startDue()
            keepAwake(Recorder.hasNear())
            if (!Recorder.needsService(this@RecordingService)) {
                ServiceCompat.stopForeground(this@RecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            runCatching { androidx.core.app.NotificationManagerCompat.from(this@RecordingService).notify(NOTIF_ID, notification()) }
            main.postDelayed(this, 5_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, notification(), type)
        } catch (e: Exception) {
            Log.w("CosmiRecord", "Couldn't start the foreground service", e)
            stopSelf()
            return START_NOT_STICKY
        }
        keepAwake(Recorder.hasNear())
        main.removeCallbacks(tick)
        main.postDelayed(tick, 1_000)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        keepAwake(false)
        super.onDestroy()
    }

    /** Android 15+: the time for this kind of service (6 h a day) ran out. It has to stop at once, or the app is killed. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Recorder.timeUp()
        main.removeCallbacks(tick)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private var cpu: android.os.PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null

    /** Holds the CPU and Wi-Fi on; renewed with every tick, so a lock can't outlive a stuck service by much. */
    private fun keepAwake(on: Boolean) {
        runCatching {
            if (!on) {
                cpu?.takeIf { it.isHeld }?.release()
                wifi?.takeIf { it.isHeld }?.release()
                return
            }
            val c = cpu ?: getSystemService(android.os.PowerManager::class.java)
                .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "cosmistream:recording").also { it.setReferenceCounted(false); cpu = it }
            c.acquire(60_000)
            @Suppress("DEPRECATION")
            val w = wifi ?: (applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager)
                .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "cosmistream:recording").also { it.setReferenceCounted(false); wifi = it }
            if (!w.isHeld) w.acquire()
        }.onFailure { Log.w("CosmiRecord", "Couldn't keep the device awake", it) }
    }

    private fun notification(): android.app.Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Live TV recordings", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val active = Recorder.jobs.filter { it.active }
        val recording = active.filter { it.state == Recorder.State.RECORDING }
        val open = PendingIntent.getActivity(this, 0, Intent(this, CosmiStreamActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cosmistream)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(if (recording.isNotEmpty()) "Recording ${recording.joinToString(", ") { it.title }}"
                else "${active.size} recording${if (active.size == 1) "" else "s"} scheduled")
            .setContentText(recording.firstOrNull()?.let { "${it.bytes / (1024 * 1024)} MB" } ?: "Keep the device on")
            .build()
    }

    companion object {
        private const val NOTIF_ID = 4711
        private const val CHANNEL = "cosmistream-recordings"
        fun ensure(ctx: Context) {
            if (!Recorder.needsService(ctx)) return
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, RecordingService::class.java)) }
        }
    }
}

/** Wakes the app for a scheduled recording, and sets the alarms again after a restart or an update of the app. */
class RecordingReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val due = intent.action == ACTION_DUE
        val pending = goAsync()
        // The device may go back to sleep as soon as this returns: hold it until the service has its own lock.
        val lock = runCatching {
            app.getSystemService(android.os.PowerManager::class.java)
                .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "cosmistream:recording-start").apply { acquire(45_000) }
        }.getOrNull()
        // From an alarm this is allowed at once; it has to happen before the receiver ends.
        Thread {
            try {
                Recorder.restore(app, report = false)
                if (due) RecordingService.ensure(app)
            } catch (e: Exception) {
                Log.w("CosmiRecord", "Couldn't restore the recordings: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
                if (!due) runCatching { lock?.release() }
            }
        }.start()
        // Without the service (Android refused it), the start still happens while the process lives.
        if (due) Handler(Looper.getMainLooper()).postDelayed({ Recorder.startDue() }, 31_000)
    }

    companion object {
        const val ACTION_DUE = "app.cosmistream.action.RECORDING_DUE"
    }
}
