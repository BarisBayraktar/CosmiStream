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
 * Foreground service (dataSync) that keeps the process alive while a Live TV recording waits for its start or runs
 * ([Recorder]); shows what is being recorded, and stops itself when nothing is left.
 */
class RecordingService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!Recorder.hasActive()) {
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
        main.removeCallbacks(tick)
        main.postDelayed(tick, 5_000)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        super.onDestroy()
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
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, RecordingService::class.java)) }
        }
    }
}
