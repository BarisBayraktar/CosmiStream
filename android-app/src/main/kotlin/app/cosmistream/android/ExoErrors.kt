package app.cosmistream.android

import androidx.media3.common.PlaybackException

/** What to do about an ExoPlayer error: a network blip is not a reason to leave the engine. */
internal object ExoErrors {
    enum class Action {
        /** Live stream fell behind its window: back to the live edge. */
        LIVE_EDGE,
        /** Prepare again where it stopped. */
        RETRY,
        /** Report it; another engine would fare no better. */
        FAIL,
        /** This engine can't play the file: hand it to mpv / libVLC. */
        FALLBACK
    }

    const val MAX_RETRIES = 3

    fun delayMs(attempt: Int): Long = 1_000L shl attempt.coerceIn(0, 3)

    /** [attempt] counts the retries already made since playback last ran steadily. */
    fun classify(code: Int, httpStatus: Int, everLoaded: Boolean, attempt: Int): Action {
        val again = attempt < MAX_RETRIES
        return when (code) {
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> if (again) Action.LIVE_EDGE else Action.FAIL
            PlaybackException.ERROR_CODE_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> if (again) Action.RETRY else Action.FAIL
            // Also what an address ExoPlayer can't read at all ends in: never loaded, another engine gets a try.
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
                if (again) Action.RETRY else if (everLoaded) Action.FAIL else Action.FALLBACK
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                if (again && (httpStatus == 408 || httpStatus == 429 || httpStatus >= 500)) Action.RETRY else Action.FAIL
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> Action.FAIL
            // Containers, codecs, audio output, DRM, cleartext, wrong content type.
            else -> Action.FALLBACK
        }
    }
}
