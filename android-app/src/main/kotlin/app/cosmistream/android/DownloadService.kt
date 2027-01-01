package app.cosmistream.android

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service (type dataSync) that keeps the process alive while [Downloads] has work: downloading, queued,
 * waiting for Wi-Fi or seeding. Shows the ongoing progress notification with Pause / Cancel; stops itself when idle.
 *
 * Not sticky: after the process is killed, downloads continue the next time the app starts (Android 12+ doesn't let
 * an app start a foreground service from the background).
 */
class DownloadService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var lastUpdate = 0L
    private var updatePosted = false
    private val listener: () -> Unit = { scheduleUpdate() }
    private val updateRunnable = Runnable {
        updatePosted = false
        update()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Waiting for a network for [PARK_AFTER_MS]: leave the foreground; [Downloads] comes back when it can. */
    private var parkPosted = false
    private val park = Runnable {
        parkPosted = false
        if (!Downloads.onlyWaiting()) return@Runnable
        Downloads.park()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private val awake by lazy { KeepAwake(this, "cosmistream:download") }
    private val renew = object : Runnable {
        override fun run() {
            // Only while bytes are meant to move: not queued, paused, waiting for Wi-Fi or seeding.
            val busy = Downloads.list().any { it.state == DlState.DOWNLOADING }
            awake.set(busy)
            main.removeCallbacks(this)
            if (busy) main.postDelayed(this, 30_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        Downloads.init(this)
        Downloads.addListener(listener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must go foreground promptly after startForegroundService(), even when there turns out to be nothing to do.
        goForeground()
        when (intent?.action) {
            ACTION_PAUSE -> intent.getStringExtra(Downloads.EXTRA_ID)?.let { Downloads.pause(it) } ?: Downloads.pauseAll()
            ACTION_CANCEL -> intent.getStringExtra(Downloads.EXTRA_ID)?.let { Downloads.delete(it) }
            ACTION_STOP_SEEDING -> Downloads.stopSeeding()
        }
        scheduleUpdate()
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type)
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException (Android 12+, app in background) or a time limit reached.
            Log.w(TAG, "Couldn't start the foreground service", e)
            stopSelf()
        }
    }

    private fun scheduleUpdate() {
        if (updatePosted) return
        updatePosted = true
        val wait = (1_000L - (SystemClock.elapsedRealtime() - lastUpdate)).coerceAtLeast(0L)
        main.postDelayed(updateRunnable, wait)
    }

    private fun update() {
        lastUpdate = SystemClock.elapsedRealtime()
        renew.run()
        if (!Downloads.hasWork()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (!Downloads.onlyWaiting()) {
            main.removeCallbacks(park)
            parkPosted = false
        } else if (!parkPosted) {
            parkPosted = true
            main.postDelayed(park, PARK_AFTER_MS)
        }
        try {
            androidx.core.app.NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification())
        } catch (e: SecurityException) {
            // Notifications blocked: the service still runs, just without visible progress.
        }
    }

    private fun buildNotification(): android.app.Notification {
        Downloads.ensureChannels(this)
        val all = Downloads.list()
        val running = all.filter { it.state == DlState.DOWNLOADING }
        val waiting = all.filter { it.state == DlState.QUEUED || it.state == DlState.WAITING_NETWORK }
        val seeding = all.filter { Downloads.isSeeding(it.id) }
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, CosmiStreamActivity::class.java).apply {
                action = Downloads.ACTION_SHOW
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(this, Downloads.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_cosmistream)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val single = running.singleOrNull()
        when {
            single != null -> {
                val live = Downloads.live(single.id)
                val rate = live?.bytesPerSec ?: 0L
                val eta = DownloadMath.formatEta(DownloadMath.etaSeconds(single.totalBytes, single.doneBytes, rate))
                b.setContentTitle(single.title + if (single.subtitle.isNotBlank()) " · ${single.subtitle}" else "")
                b.setContentText(AppI18n.join(listOfNotNull(
                    if (single.totalBytes > 0) "${single.percent}%" else null,
                    live?.stage,
                    if (rate > 0) rateText(rate) else null,
                    eta.takeIf { it.isNotEmpty() }?.let { "$it left" },
                    if (waiting.isNotEmpty()) "${waiting.size} waiting" else null
                )))
                b.setProgress(100, single.percent, single.totalBytes <= 0)
                b.addAction(0, AppI18n.t("Pause"), action(ACTION_PAUSE, single.id))
                b.addAction(0, AppI18n.t("Cancel"), action(ACTION_CANCEL, single.id))
            }
            running.isNotEmpty() -> {
                val total = running.sumOf { it.totalBytes.coerceAtLeast(0L) }
                val done = running.sumOf { it.doneBytes }
                val rate = running.sumOf { Downloads.live(it.id)?.bytesPerSec ?: 0L }
                b.setContentTitle(AppI18n.t("Downloading ${running.size} files"))
                b.setContentText(AppI18n.join(listOfNotNull(rateText(rate), if (waiting.isNotEmpty()) "${waiting.size} waiting" else null)))
                b.setProgress(100, if (total > 0) (done * 100 / total).toInt() else 0, total <= 0)
                b.addAction(0, AppI18n.t("Pause all"), action(ACTION_PAUSE, null))
            }
            waiting.isNotEmpty() -> {
                b.setContentTitle(AppI18n.t("${waiting.size} download${if (waiting.size == 1) "" else "s"} waiting"))
                b.setContentText(AppI18n.t(if (waiting.any { it.state == DlState.WAITING_NETWORK }) Downloads.waitingReason() else "Queued"))
                b.addAction(0, AppI18n.t("Pause all"), action(ACTION_PAUSE, null))
            }
            seeding.isNotEmpty() -> {
                val up = seeding.sumOf { Downloads.live(it.id)?.uploadBytesPerSec ?: 0L }
                b.setContentTitle(AppI18n.t("Seeding ${seeding.size} torrent${if (seeding.size == 1) "" else "s"}"))
                b.setContentText("↑ ${rateText(up)}")
                b.addAction(0, AppI18n.t("Stop seeding"), action(ACTION_STOP_SEEDING, null))
            }
            else -> b.setContentTitle(AppI18n.t("Downloads"))
        }
        return b.build()
    }

    private fun action(action: String, id: String?): PendingIntent {
        val i = Intent(this, DownloadService::class.java).setAction(action)
        if (id != null) i.putExtra(Downloads.EXTRA_ID, id)
        val code = (action + (id ?: "")).hashCode()
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Android 15+: the dataSync time budget (6 h a day) ran out. Pause and stop; downloads resume on the next start. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Downloads.onServiceTimeout()
        main.removeCallbacks(renew)
        awake.set(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        Downloads.removeListener(listener)
        main.removeCallbacks(updateRunnable)
        main.removeCallbacks(renew)
        main.removeCallbacks(park)
        awake.set(false)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CosmiStreamDlService"
        const val NOTIF_ID = 0x0D0A
        private const val PARK_AFTER_MS = 60_000L
        const val ACTION_PAUSE = "app.cosmistream.download.PAUSE"
        const val ACTION_CANCEL = "app.cosmistream.download.CANCEL"
        const val ACTION_STOP_SEEDING = "app.cosmistream.download.STOP_SEEDING"

        @Volatile var running = false
            private set

        /**
         * Starts the service (no-op when it runs). Only works while the app may start foreground services
         * (in the foreground); otherwise downloads go on while the process lives.
         */
        fun start(ctx: Context) {
            if (running) return
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't start the download service", e)
            }
        }

        fun rateText(bytesPerSec: Long): String = when {
            bytesPerSec >= 1_000_000 -> AppI18n.num(bytesPerSec / 1_000_000.0, 1) + " MB/s"
            bytesPerSec >= 1_000 -> "${bytesPerSec / 1_000} KB/s"
            else -> "$bytesPerSec B/s"
        }
    }
}
