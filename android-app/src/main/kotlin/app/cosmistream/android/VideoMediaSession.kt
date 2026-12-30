package app.cosmistream.android

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * The MediaSession of the video / Jellyfin audio player: remote and headset media keys, Assistant "pause", phone
 * remotes and Now Playing cards. (The radio and the YouTube page have their own, in YtPlaybackService.)
 */
internal class VideoMediaSession(context: Context, private val controls: Controls) {
    interface Controls {
        fun play()
        fun pause()
        fun seekTo(positionMs: Long)
        fun skipBy(deltaMs: Long)
        fun next()
        fun previous()
        fun stop()
    }

    data class State(
        val playing: Boolean,
        val buffering: Boolean,
        val positionMs: Long,
        /** <= 0: live. */
        val durationMs: Long,
        val speed: Float,
        val hasNext: Boolean,
        val hasPrevious: Boolean
    )

    private val session = MediaSession(context, "CosmiStreamPlayer")
    private var metadata: List<Any?>? = null
    private var last: State? = null
    private var lastAt = 0L
    private var released = false

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = controls.play()
            override fun onPause() = controls.pause()
            override fun onStop() = controls.stop()
            override fun onSeekTo(pos: Long) = controls.seekTo(pos)
            override fun onFastForward() = controls.skipBy(SKIP_MS)
            override fun onRewind() = controls.skipBy(-SKIP_MS)
            override fun onSkipToNext() = controls.next()
            override fun onSkipToPrevious() = controls.previous()
        }, Handler(Looper.getMainLooper()))
        session.isActive = true
    }

    fun setMetadata(title: String, subtitle: String?, durationMs: Long, artUrl: String?) {
        if (released) return
        val next = listOf(title, subtitle, durationMs, artUrl)
        if (next == metadata) return
        metadata = next
        val b = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
        if (!subtitle.isNullOrBlank()) {
            b.putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
            b.putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, subtitle)
        }
        if (durationMs > 0L) b.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
        artUrl?.takeIf { it.startsWith("http") }?.let { b.putString(MediaMetadata.METADATA_KEY_ART_URI, it) }
        session.setMetadata(b.build())
    }

    /** Called often; the session is only told about changes (the system extrapolates the position). */
    fun setState(s: State) {
        if (released) return
        val now = SystemClock.elapsedRealtime()
        val before = last
        if (before != null && before.copy(positionMs = 0L) == s.copy(positionMs = 0L)) {
            val expected = before.positionMs + if (before.playing) ((now - lastAt) * before.speed).toLong() else 0L
            if (kotlin.math.abs(s.positionMs - expected) < 2_000L) return
        }
        last = s
        lastAt = now
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        if (s.durationMs > 0L) actions = actions or PlaybackState.ACTION_SEEK_TO
        if (s.hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (s.hasPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val state = when {
            s.buffering -> PlaybackState.STATE_BUFFERING
            s.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(state, if (s.durationMs > 0L) s.positionMs else PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                if (s.playing && !s.buffering) s.speed else 0f)
            .build())
    }

    fun release() {
        if (released) return
        released = true
        runCatching { session.isActive = false }
        runCatching { session.release() }
    }

    companion object {
        private const val SKIP_MS = 30_000L
    }
}
