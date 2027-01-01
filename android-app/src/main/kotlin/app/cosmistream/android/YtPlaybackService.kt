package app.cosmistream.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Keeps YouTube audio playing while the app is in the background: a mediaPlayback foreground service with a
 * MediaSession (lock screen / headset / notification controls). The player itself stays in [YouTubeActivity]; the
 * two talk through [YtPlaybackBridge] on the main thread.
 */
internal object YtPlaybackBridge {
    interface Controller {
        val title: String
        val artist: String
        val artwork: Bitmap?
        val isPlaying: Boolean
        val positionMs: Long
        val durationMs: Long
        val hasNext: Boolean
        fun play()
        fun pause()
        fun next()
        fun seekTo(ms: Long)
        /** Stop requested from the notification: stop playback and release. */
        fun stop()
        /** Previous item (radio: previous station); off by default. */
        val hasPrevious: Boolean get() = false
        fun previous() {}
        /** The activity the notification opens (radio: the main app). */
        val openClass: Class<*> get() = YouTubeActivity::class.java
    }

    var controller: Controller? = null
}

class YtPlaybackService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null
    private var started = false

    /** Seconds without a controller (between two videos the activity resolves the next one). */
    private var idleSeconds = 0

    private val tick = object : Runnable {
        override fun run() {
            if (YtPlaybackBridge.controller == null) {
                if (++idleSeconds > 20) { stopSelf(); return }
            } else {
                idleSeconds = 0
                update()
            }
            main.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, AppI18n.t("Background playback"), NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                })
            }
        }
        session = MediaSession(this, "CosmiStreamYouTube").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { YtPlaybackBridge.controller?.play(); update() }
                override fun onPause() { YtPlaybackBridge.controller?.pause(); update() }
                override fun onSkipToNext() { YtPlaybackBridge.controller?.next(); update() }
                override fun onSkipToPrevious() { YtPlaybackBridge.controller?.previous(); update() }
                override fun onSeekTo(pos: Long) { YtPlaybackBridge.controller?.seekTo(pos); update() }
                override fun onStop() { YtPlaybackBridge.controller?.stop(); stopSelf() }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> YtPlaybackBridge.controller?.let { if (it.isPlaying) it.pause() else it.play() }
            ACTION_NEXT -> YtPlaybackBridge.controller?.next()
            ACTION_PREVIOUS -> YtPlaybackBridge.controller?.previous()
            ACTION_STOP -> {
                YtPlaybackBridge.controller?.stop()
                if (!started) {
                    // Satisfy startForegroundService contract before stopping so Android never raises FGS timeout.
                    runCatching { promoteForeground(buildNotification()) }
                }
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val n = buildNotification()
        if (!started) {
            try {
                promoteForeground(n)
                started = true
                main.post(tick)
            } catch (_: Throwable) {
                stopSelf()
                return START_NOT_STICKY
            }
        } else {
            runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n) }
        }
        return START_NOT_STICKY
    }

    private fun promoteForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    /** What the metadata and the notification were last built from: rebuilding them (artwork and all) costs. */
    private data class Shown(val title: String, val artist: String, val durationMs: Long, val artwork: Bitmap?,
                             val playing: Boolean, val next: Boolean, val previous: Boolean)
    private var shown: Shown? = null

    private fun update() {
        val c = YtPlaybackBridge.controller ?: return
        val s = session ?: return
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
        if (c.hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (c.hasPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        s.setPlaybackState(PlaybackState.Builder()
            .setActions(actions)
            .setState(if (c.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, c.positionMs, if (c.isPlaying) 1f else 0f)
            .build())
        val now = Shown(c.title, c.artist, c.durationMs.coerceAtLeast(0L), c.artwork, c.isPlaying, c.hasNext, c.hasPrevious)
        if (now == shown) return
        shown = now
        s.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, c.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, c.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, c.durationMs.coerceAtLeast(0L))
            .apply { c.artwork?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }
            .build())
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification()) }
    }

    private fun pending(action: String, code: Int): PendingIntent {
        val intent = Intent(this, YtPlaybackService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, code, intent, flags)
        } else {
            PendingIntent.getService(this, code, intent, flags)
        }
    }

    private fun buildNotification(): Notification {
        val c = YtPlaybackBridge.controller
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, c?.openClass ?: YouTubeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE)
        val playing = c?.isPlaying == true
        val b = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        })
            .setSmallIcon(R.drawable.ic_stat_cosmistream)
            .setContentTitle(c?.title ?: "YouTube")
            .setContentText(c?.artist.orEmpty())
            .setContentIntent(open)
            .setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        val compact = ArrayList<Int>()
        var index = 0
        if (c?.hasPrevious == true) {
            b.addAction(Notification.Action.Builder(null, AppI18n.t("Previous"), pending(ACTION_PREVIOUS, 4)).build())
            compact += index++
        }
        b.addAction(Notification.Action.Builder(null, AppI18n.t(if (playing) "Pause" else "Play"), pending(ACTION_TOGGLE, 1)).build())
        compact += index++
        if (c?.hasNext == true) {
            b.addAction(Notification.Action.Builder(null, AppI18n.t("Next"), pending(ACTION_NEXT, 2)).build())
            compact += index++
        }
        b.addAction(Notification.Action.Builder(null, AppI18n.t("Stop"), pending(ACTION_STOP, 3)).build())
        c?.artwork?.let { b.setLargeIcon(it) }
        b.style = Notification.MediaStyle().setMediaSession(session?.sessionToken)
            .setShowActionsInCompactView(*compact.toIntArray())
        return b.build()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        session?.isActive = false
        session?.release()
        session = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "youtube_playback"
        // Not the recording service's 4711: the two can run at once.
        private const val NOTIF_ID = 4712
        private const val ACTION_TOGGLE = "app.cosmistream.yt.TOGGLE"
        private const val ACTION_NEXT = "app.cosmistream.yt.NEXT"
        private const val ACTION_STOP = "app.cosmistream.yt.STOP"
        private const val ACTION_PREVIOUS = "app.cosmistream.yt.PREVIOUS"

        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, YtPlaybackService::class.java)) }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, YtPlaybackService::class.java))
        }
    }
}
