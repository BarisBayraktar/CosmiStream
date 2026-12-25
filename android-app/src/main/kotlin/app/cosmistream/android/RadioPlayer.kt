package app.cosmistream.android

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo

/**
 * The radio player (port of Desktop's RadioUi player): an audio-only ExoPlayer that keeps playing in the background
 * through [YtPlaybackService] (mediaPlayback foreground service + MediaSession: lock screen, headset and
 * notification controls with station + song). The song title comes from the stream's ICY metadata. Main thread only.
 *
 * It pauses when video playback starts ([pause] from the activity) and stops when another audio source takes the
 * media session (YouTube background audio).
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object RadioPlayer {
    private val main = Handler(Looper.getMainLooper())
    private var exo: ExoPlayer? = null
    private var appCtx: Context? = null

    var station: RadioBrowser.Station? = null
        private set
    /** The list the station was started from (previous / next). */
    var queue: List<RadioBrowser.Station> = emptyList()
        private set
    var paused = false
        private set
    var buffering = false
        private set
    /** Current song (ICY "StreamTitle"), or null. */
    var nowTitle: String? = null
        private set
    var error: String? = null
        private set
    /** Epoch ms the sleep timer stops playback at; 0 = off. */
    var sleepAt = 0L
        private set
    /** 0..100. */
    var volume = 80
        private set
    var artwork: Bitmap? = null

    /** Called (main thread) whenever the state changes, and once a second while playing. */
    private val listeners = LinkedHashSet<() -> Unit>()
    /** Called when a station starts, to record it in the profile's Recent list. */
    var onStarted: ((RadioBrowser.Station) -> Unit)? = null

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() { for (l in listeners.toList()) runCatching { l() } }

    val isActive: Boolean get() = station != null
    val isPlaying: Boolean get() = station != null && !paused

    /** The media-session controller while the radio owns it. */
    val bridge: YtPlaybackBridge.Controller = object : YtPlaybackBridge.Controller {
        override val title: String get() = station?.name ?: "Radio"
        override val artist: String get() = nowTitle?.let { "♪ $it" } ?: station?.subtitle.orEmpty()
        override val artwork: Bitmap? get() = this@RadioPlayer.artwork
        override val isPlaying: Boolean get() = this@RadioPlayer.isPlaying
        override val positionMs: Long get() = 0L
        override val durationMs: Long get() = 0L
        override val hasNext: Boolean get() = queue.size > 1
        override val hasPrevious: Boolean get() = queue.size > 1
        override val openClass: Class<*> get() = CosmiStreamActivity::class.java
        override fun play() = resume()
        override fun pause() = this@RadioPlayer.pause()
        override fun next() = step(1)
        override fun previous() = step(-1)
        override fun seekTo(ms: Long) {}
        override fun stop() = this@RadioPlayer.stop()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (station == null) return
            // Another audio source (YouTube background audio) took the media session: stop.
            if (YtPlaybackBridge.controller !== bridge) {
                stop()
                return
            }
            if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
                sleepAt = 0
                stop()
                return
            }
            changed()
            main.postDelayed(this, 1000L)
        }
    }

    /** Plays [s] (from [list], for previous / next). */
    fun play(ctx: Context, s: RadioBrowser.Station, list: List<RadioBrowser.Station>) {
        val app = ctx.applicationContext
        appCtx = app
        releaseExo()
        station = s
        queue = if (list.any { it.url == s.url }) list else listOf(s)
        paused = false
        buffering = true
        nowTitle = null
        error = null
        artwork = null
        val p = ExoPlayer.Builder(app)
            .setMediaSourceFactory(DefaultMediaSourceFactory(
                DefaultHttpDataSource.Factory().setUserAgent("CosmiStream/" + BuildConfig.VERSION_NAME).setAllowCrossProtocolRedirects(true)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setHandleAudioBecomingNoisy(true)
            .build()
        p.volume = volume / 100f
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) error = "The station stopped streaming."
                changed()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Audio focus loss / headphones unplugged pause the player itself: show it as paused.
                if (!isPlaying && !p.playWhenReady) paused = true
                if (isPlaying) paused = false
                changed()
            }

            override fun onMetadata(metadata: Metadata) {
                for (i in 0 until metadata.length()) {
                    when (val e = metadata.get(i)) {
                        is IcyInfo -> e.title?.trim()?.takeIf { it.isNotEmpty() && it != "-" }?.let { nowTitle = it }
                        is IcyHeaders -> {}
                    }
                }
                changed()
            }

            override fun onPlayerError(e: PlaybackException) {
                error = "Couldn't play this station: " + (e.message ?: e.errorCodeName)
                buffering = false
                changed()
            }
        })
        p.setMediaItem(MediaItem.fromUri(s.url))
        p.prepare()
        p.playWhenReady = true
        exo = p
        YtPlaybackBridge.controller = bridge
        YtPlaybackService.start(app)
        RadioBrowser.countClick(s)
        onStarted?.invoke(s)
        main.removeCallbacks(tick)
        main.postDelayed(tick, 1000L)
        changed()
    }

    fun pause() {
        val p = exo ?: return
        if (station == null) return
        p.playWhenReady = false
        paused = true
        changed()
    }

    fun resume() {
        val p = exo ?: return
        val s = station ?: return
        if (YtPlaybackBridge.controller !== bridge) {
            YtPlaybackBridge.controller = bridge
            appCtx?.let { YtPlaybackService.start(it) }
        }
        if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED || error != null) {
            // A dropped stream: reconnect.
            appCtx?.let { play(it, s, queue) }
            return
        }
        p.playWhenReady = true
        paused = false
        main.removeCallbacks(tick)
        main.postDelayed(tick, 1000L)
        changed()
    }

    fun toggle() { if (paused) resume() else pause() }

    /** Previous / next station of the list it was started from. */
    fun step(delta: Int) {
        val s = station ?: return
        val ctx = appCtx ?: return
        if (queue.size < 2) return
        val i = queue.indexOfFirst { it.url == s.url }.coerceAtLeast(0)
        play(ctx, queue[(i + delta).mod(queue.size)], queue)
    }

    fun setVolume(v: Int) {
        volume = v.coerceIn(0, 100)
        exo?.volume = volume / 100f
        changed()
    }

    /** Sleep timer: stop after [minutes] (0 = off). */
    fun setSleep(minutes: Int) {
        sleepAt = if (minutes <= 0) 0L else System.currentTimeMillis() + minutes * 60_000L
        changed()
    }

    fun stop() {
        main.removeCallbacks(tick)
        releaseExo()
        val ctx = appCtx
        station = null
        queue = emptyList()
        nowTitle = null
        error = null
        paused = false
        buffering = false
        sleepAt = 0L
        artwork = null
        if (YtPlaybackBridge.controller === bridge) {
            YtPlaybackBridge.controller = null
            if (ctx != null) YtPlaybackService.stop(ctx)
        }
        changed()
    }

    private fun releaseExo() {
        exo?.let { runCatching { it.release() } }
        exo = null
    }
}
