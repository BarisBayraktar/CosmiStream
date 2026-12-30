package app.cosmistream.android

/** Small decisions of the video player, apart from the views. */
internal object PlayerSession {
    /** The screen stays on this long after playback stops (paused, ended, failed); then the screensaver may come. */
    const val SCREEN_ON_GRACE_MS = 60_000L

    /**
     * A channel change can swap the media on the running engine when that engine is the one a newly opened player
     * would use: mpv or libVLC as at the start (Live TV never uses ExoPlayer). After a fallback, a full reopen.
     */
    fun canReuseForZap(released: Boolean, openedWith: String, activeNow: String): Boolean =
        !released && openedWith == activeNow && activeNow != "exoplayer"

    fun wrapIndex(index: Int, size: Int): Int = ((index % size) + size) % size

    /** Zaps in quick succession (a held CH+ key) load only the channel the viewer stops on. */
    fun zapDelayMs(sinceLastZapMs: Long): Long = if (sinceLastZapMs >= 600L) 0L else 350L
}

/** Whether to hold FLAG_KEEP_SCREEN_ON: while playing or loading, and [graceMs] after. */
internal class ScreenOnPolicy(private val graceMs: Long = PlayerSession.SCREEN_ON_GRACE_MS) {
    private var lastActiveAt = Long.MIN_VALUE

    fun keepOn(active: Boolean, now: Long): Boolean {
        if (active) lastActiveAt = now
        return lastActiveAt != Long.MIN_VALUE && now - lastActiveAt < graceMs
    }
}
