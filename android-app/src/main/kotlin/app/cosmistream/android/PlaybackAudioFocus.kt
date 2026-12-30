package app.cosmistream.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

/**
 * Audio focus and unplugged headphones for video and Jellyfin audio (the radio's ExoPlayer handles its own): a call
 * pauses and playback resumes after it, another player taking over or headphones coming out pauses for good.
 * Ducking is left to the system: a notification sound never pauses the video.
 */
internal class PlaybackAudioFocus(private val context: Context, private val current: () -> MpvPlayer?) {
    private val audio by lazy { context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var request: android.media.AudioFocusRequest? = null
    private var noisy: BroadcastReceiver? = null
    private var playing = false
    private var resumeOnGain = false

    /** After every state change of the open player. */
    fun onState(p: MpvPlayer) {
        if (p.eofReached) {
            release()
            return
        }
        val now = p.fileLoaded && !p.paused
        // Only on a change to playing: a pause asked for on losing focus may not have applied yet.
        if (now && !playing) {
            resumeOnGain = false
            acquire()
        }
        playing = now
    }

    private fun acquire() {
        if (noisy == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    resumeOnGain = false
                    current()?.pause()
                }
            }
            androidx.core.content.ContextCompat.registerReceiver(context, r,
                IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            noisy = r
        }
        if (request != null) return
        val wanted = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, main)
            .build()
        if (audio.requestAudioFocus(wanted) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) request = wanted
    }

    private fun onFocusChange(change: Int) {
        val p = current() ?: return
        when (change) {
            android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (!p.paused) {
                resumeOnGain = true
                p.pause()
            }
            android.media.AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnGain = false
                p.pause()
                abandon()
            }
            android.media.AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) {
                resumeOnGain = false
                if (p.paused && !p.eofReached) p.play()
            }
        }
    }

    private fun abandon() {
        request?.let { audio.abandonAudioFocusRequest(it) }
        request = null
    }

    /** Playback ended or the player closed. */
    fun release() {
        playing = false
        resumeOnGain = false
        abandon()
        noisy?.let { runCatching { context.unregisterReceiver(it) } }
        noisy = null
    }
}
