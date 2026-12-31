package app.cosmistream.android

import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.SurfaceView
import app.cosmistream.playback.MediaChapter
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import java.io.File
import java.util.Locale

/**
 * Embedded libVLC playback backend used by [MpvPlayer] as an automatic fallback when libmpv fails to
 * initialize or cannot open/play a stream.
 *
 * Threading: created, controlled and released on the main thread. LibVLC delivers [MediaPlayer.Event]
 * callbacks on the main looper.
 */
internal class VlcBackend(
    context: Context,
    private val view: SurfaceView,
    private val audioOnly: Boolean,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onFileLoaded()
        fun onStateChanged()
        fun onTracksChanged()
        fun onChaptersChanged()
        fun onError(message: String)
    }

    var positionMs = 0L; private set
    var durationMs = 0L; private set
    var cachePercent = 0; private set
    var paused = false; private set
    var buffering = false; private set
    var eofReached = false; private set
    var fileLoaded = false; private set
    var tracks: List<MpvPlayer.Track> = emptyList(); private set
    var chapters: List<MediaChapter> = emptyList(); private set

    private val externalSubTracks = HashMap<Int, Int>()
    private var externalSubs: List<MpvPlayer.ExternalSub> = emptyList()
    private var externalSubsApplied = false
    private var videoEnabled = !audioOnly
    private var lastVideoTrackId = -1
    private var currentSpeed = 1.0
    private var currentFit = MpvPlayer.Fit.FIT
    private var released = false
    private var activeLoad = false
    private var stoppedManually = false

    private val appContext = context.applicationContext
    private val libVLC: LibVLC
    private val mediaPlayer: MediaPlayer

    init {
        val constrained = DeviceProfile.constrainedTv(context)
        val opts = arrayListOf(
            "--network-caching=" + if (constrained) "1800" else "2500",
            "--file-caching=1000",
            "--http-reconnect",
            "--avcodec-fast",
        )
        // Weak TV boxes should prefer A/V sync and smoothness over rendering every late frame.
        // Stronger devices retain the previous quality-first behavior.
        if (!constrained) {
            opts += "--no-drop-late-frames"
            opts += "--no-skip-frames"
        }
        if (audioOnly) opts += "--no-video"
        // Settings → Subtitles → Preferred Audio Languages; empty keeps the default (device language, then English).
        val audioLangs = AudioLanguages.withTwoLetter(AudioLanguages.preferred(context).ifEmpty {
            listOfNotNull(AudioLanguages.deviceLanguage(), "eng")
        })
        opts += "--audio-language=" + audioLangs.joinToString(",")
        PackedTools.loadVlc(context.applicationContext)
        libVLC = LibVLC(context.applicationContext, opts)
        mediaPlayer = MediaPlayer(libVLC)
        // Surround off: OpenSL ES takes stereo only, so libVLC mixes down to it.
        if (!AudioOutput.surround(SplitPrefs.open(context))) mediaPlayer.setAudioOutput("opensles")
        mediaPlayer.setEventListener { event ->
            if (released) return@setEventListener
            when (event.type) {
                MediaPlayer.Event.Opening -> {
                    buffering = true
                    eofReached = false
                    callbacks.onStateChanged()
                }
                MediaPlayer.Event.Buffering -> {
                    cachePercent = event.buffering.toInt().coerceIn(0, 100)
                    buffering = event.buffering < 100f
                    callbacks.onStateChanged()
                }
                MediaPlayer.Event.Playing -> {
                    val firstLoad = !fileLoaded
                    fileLoaded = true
                    paused = false
                    buffering = false
                    eofReached = false
                    if (!videoEnabled && !audioOnly) {
                        val cur = mediaPlayer.videoTrack
                        if (cur >= 0) lastVideoTrackId = cur
                        runCatching { mediaPlayer.videoTrack = -1 }
                    }
                    if (!externalSubsApplied) {
                        externalSubsApplied = true
                        applyExternalSubtitles()
                    }
                    readTracks()
                    readChapters()
                    if (firstLoad) callbacks.onFileLoaded()
                    callbacks.onTracksChanged()
                    callbacks.onChaptersChanged()
                    callbacks.onStateChanged()
                }
                MediaPlayer.Event.Paused -> {
                    paused = true
                    buffering = false
                    callbacks.onStateChanged()
                }
                MediaPlayer.Event.ESAdded,
                MediaPlayer.Event.ESDeleted,
                MediaPlayer.Event.ESSelected -> {
                    readTracks()
                    callbacks.onTracksChanged()
                }
                MediaPlayer.Event.EndReached -> {
                    eofReached = true
                    paused = true
                    buffering = false
                    callbacks.onStateChanged()
                }
                MediaPlayer.Event.EncounteredError -> {
                    val wasActive = activeLoad
                    activeLoad = false
                    fileLoaded = false
                    buffering = false
                    if (wasActive && !stoppedManually) {
                        Log.w(TAG, "libVLC playback error")
                        callbacks.onError("libVLC couldn't play the stream")
                    }
                    callbacks.onStateChanged()
                }
            }
        }
    }

    fun attachSurface(width: Int, height: Int) {
        if (released || audioOnly) return
        val vout = mediaPlayer.vlcVout
        if (!vout.areViewsAttached()) {
            vout.setVideoView(view)
            vout.attachViews()
        }
        if (width > 0 && height > 0) vout.setWindowSize(width, height)
        applyFit()
    }

    fun updateSurfaceSize(width: Int, height: Int) {
        if (released || audioOnly) return
        if (width > 0 && height > 0) mediaPlayer.vlcVout.setWindowSize(width, height)
        applyFit()
    }

    fun detachSurface() {
        if (released || audioOnly) return
        val vout = mediaPlayer.vlcVout
        if (vout.areViewsAttached()) runCatching { vout.detachViews() }
    }

    fun setExternalSubtitles(subs: List<MpvPlayer.ExternalSub>) {
        externalSubs = subs
    }

    fun load(
        url: String,
        startMs: Long,
        userAgent: String,
        referrer: String?,
        audioFiles: List<String>,
    ) {
        if (released) return
        stoppedManually = false
        activeLoad = true
        fileLoaded = false
        eofReached = false
        paused = false
        buffering = true
        positionMs = startMs.coerceAtLeast(0L)
        durationMs = 0L
        cachePercent = 0
        tracks = emptyList()
        chapters = emptyList()
        externalSubTracks.clear()
        externalSubsApplied = false

        val media = if (url.startsWith("/")) Media(libVLC, url) else Media(libVLC, Uri.parse(url))
        try {
            val hwdecOn = appContext.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)
                .getBoolean("player_hwdec", true)
            media.setHWDecoderEnabled(hwdecOn, false)
            val safeUa = userAgent.replace("\r", "").replace("\n", "").trim()
            if (safeUa.isNotEmpty()) media.addOption(":http-user-agent=$safeUa")
            val safeRef = referrer?.replace("\r", "")?.replace("\n", "")?.trim()
            if (!safeRef.isNullOrEmpty()) media.addOption(":http-referrer=$safeRef")
            if (startMs > 0L) media.addOption(String.format(Locale.US, ":start-time=%.3f", startMs / 1000.0))
            if (audioOnly || !videoEnabled) media.addOption(":no-video")
            for (audioUrl in audioFiles) {
                if (audioUrl.isNotBlank()) {
                    media.addSlave(IMedia.Slave(IMedia.Slave.Type.Audio, 4, audioUrl))
                }
            }
            mediaPlayer.media = media
        } finally {
            media.release()
        }
        mediaPlayer.rate = currentSpeed.toFloat()
        mediaPlayer.play()
    }

    fun stop() {
        if (released) return
        stoppedManually = true
        activeLoad = false
        runCatching { mediaPlayer.stop() }
        fileLoaded = false
        buffering = false
        positionMs = 0L
        durationMs = 0L
        tracks = emptyList()
        chapters = emptyList()
        externalSubTracks.clear()
    }

    fun play() {
        if (released) return
        if (eofReached) {
            eofReached = false
            mediaPlayer.time = 0L
        }
        mediaPlayer.play()
        paused = false
    }

    fun pause() {
        if (released) return
        mediaPlayer.pause()
        paused = true
    }

    fun seekTo(ms: Long) {
        if (released || !fileLoaded) return
        val target = if (durationMs > 0L) ms.coerceIn(0L, durationMs) else ms.coerceAtLeast(0L)
        positionMs = target
        mediaPlayer.time = target
    }

    fun selectTrack(type: String, id: Int?) {
        if (released) return
        val vlcId = id ?: -1
        when (type) {
            "video" -> mediaPlayer.videoTrack = vlcId
            "audio" -> mediaPlayer.audioTrack = vlcId
            else -> mediaPlayer.spuTrack = vlcId
        }
        readTracks()
        callbacks.onTracksChanged()
    }

    fun setVideoEnabled(enabled: Boolean) {
        if (released || audioOnly) return
        videoEnabled = enabled
        if (!fileLoaded) return
        if (!enabled) {
            val cur = mediaPlayer.videoTrack
            if (cur >= 0) lastVideoTrackId = cur
            mediaPlayer.videoTrack = -1
        } else {
            val target = if (lastVideoTrackId >= 0) lastVideoTrackId
            else mediaPlayer.videoTracks?.firstOrNull { it.id >= 0 }?.id ?: -1
            if (target >= 0) mediaPlayer.videoTrack = target
        }
    }

    var speed: Double
        get() = if (released) 1.0 else mediaPlayer.rate.toDouble().takeIf { it > 0.0 } ?: currentSpeed
        set(value) {
            currentSpeed = value
            if (!released) mediaPlayer.rate = value.toFloat()
        }

    var subDelayMs: Long
        get() = if (released) 0L else mediaPlayer.spuDelay / 1000L
        set(value) { if (!released) mediaPlayer.spuDelay = value * 1000L }

    var audioDelayMs: Long
        get() = if (released) 0L else mediaPlayer.audioDelay / 1000L
        set(value) { if (!released) mediaPlayer.audioDelay = value * 1000L }

    var fit: MpvPlayer.Fit
        get() = currentFit
        set(value) {
            currentFit = value
            applyFit()
        }

    private fun applyFit() {
        if (released || audioOnly) return
        mediaPlayer.videoScale = when (currentFit) {
            MpvPlayer.Fit.FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
            MpvPlayer.Fit.ZOOM -> MediaPlayer.ScaleType.SURFACE_FILL
            MpvPlayer.Fit.STRETCH -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
        }
    }

    fun addSubtitleFile(url: String, select: Boolean): Int? {
        if (released || !fileLoaded) return null
        val beforeIds = mediaPlayer.spuTracks?.map { it.id }?.toSet() ?: emptySet()
        val ok = runCatching {
            if (url.startsWith("/") || File(url).isFile) {
                mediaPlayer.addSlave(IMedia.Slave.Type.Subtitle, url, select)
            } else {
                mediaPlayer.addSlave(IMedia.Slave.Type.Subtitle, Uri.parse(url), select)
            }
        }.getOrDefault(false)
        readTracks()
        callbacks.onTracksChanged()
        if (!ok) return null
        return mediaPlayer.spuTracks?.firstOrNull { it.id >= 0 && it.id !in beforeIds }?.id
    }

    fun externalSubKey(trackId: Int): Int? = externalSubTracks[trackId]

    fun externalSubTrack(key: Int): Int? = externalSubTracks.entries.firstOrNull { it.value == key }?.key

    private fun applyExternalSubtitles() {
        externalSubTracks.clear()
        for (sub in externalSubs) {
            val id = addSubtitleFile(sub.url, select = false)
                ?: sub.fallbackUrl?.let { addSubtitleFile(it, select = false) }
            if (id != null) externalSubTracks[id] = sub.key
        }
    }

    fun poll() {
        if (released || !fileLoaded) return
        val t = mediaPlayer.time
        if (t >= 0L) positionMs = t
        val len = mediaPlayer.length
        if (len > 0L) durationMs = len
        if (!eofReached) paused = !mediaPlayer.isPlaying && !buffering
    }

    private fun readTracks() {
        if (released) return
        val list = ArrayList<MpvPlayer.Track>()
        val curVid = mediaPlayer.videoTrack
        val curAud = mediaPlayer.audioTrack
        val curSub = mediaPlayer.spuTrack
        mediaPlayer.videoTracks?.forEach { td ->
            if (td.id >= 0) {
                list += MpvPlayer.Track(
                    type = "video", id = td.id, lang = null, title = td.name,
                    codec = if (fileLoaded && td.id == curVid) runCatching { mediaPlayer.currentVideoTrack?.let { fourccName(it.fourcc) } }.getOrNull() else null,
                    selected = td.id == curVid, isDefault = false, forced = false, external = false,
                    width = null, height = null, channels = null, sampleRate = null, fps = null,
                )
            }
        }
        // libVLC keeps the first answer: ask only once its tracks are there.
        val info = if (fileLoaded && curAud >= 0) audioInfo() else emptyMap()
        mediaPlayer.audioTracks?.forEach { td ->
            if (td.id >= 0) {
                val a = info[td.id]
                list += MpvPlayer.Track(
                    type = "audio", id = td.id, lang = a?.language?.takeIf { it.isNotBlank() }, title = td.name,
                    codec = AudioOutput.codecName(a?.let { fourccName(it.fourcc) }, null, td.name),
                    selected = td.id == curAud, isDefault = false, forced = false, external = false,
                    width = null, height = null, channels = a?.channels?.takeIf { it > 0 },
                    sampleRate = a?.rate?.takeIf { it > 0 }, fps = null,
                )
            }
        }
        mediaPlayer.spuTracks?.forEach { td ->
            if (td.id >= 0) {
                list += MpvPlayer.Track(
                    type = "sub", id = td.id, lang = null, title = td.name, codec = null,
                    selected = td.id == curSub, isDefault = false, forced = false,
                    external = td.id in externalSubTracks,
                    width = null, height = null, channels = null, sampleRate = null, fps = null,
                )
            }
        }
        tracks = list
    }

    /** Codec and channels of the media's audio tracks, by track id. */
    private fun audioInfo(): Map<Int, IMedia.AudioTrack> = runCatching {
        val media = mediaPlayer.media ?: return emptyMap()
        try {
            (0 until media.trackCount).mapNotNull { media.getTrack(it) as? IMedia.AudioTrack }.associateBy { it.id }
        } finally {
            media.release()
        }
    }.getOrDefault(emptyMap())

    /** libVLC's four-character codec code (first character in the low byte). */
    private fun fourccName(fourcc: Int): String? {
        val s = String(CharArray(4) { ((fourcc ushr (8 * it)) and 0xff).toChar() }).trim().lowercase()
        return when (s) {
            "" -> null
            "a52" -> "ac3"
            "trhd", "mlp" -> "truehd"
            "mp4a" -> "aac"
            "mpga" -> "mp3"
            else -> s.takeIf { c -> c.all { it.isLetterOrDigit() } }
        }
    }

    private fun readChapters() {
        if (released) return
        val raw = runCatching { mediaPlayer.getChapters(-1) }.getOrNull() ?: emptyArray()
        chapters = raw.mapNotNull { ch ->
            val start = ch.timeOffset.coerceAtLeast(0L)
            val end = start + ch.duration
            if (end > start) MediaChapter(ch.name.orEmpty(), start, end) else null
        }
    }

    fun release() {
        if (released) return
        released = true
        activeLoad = false
        stoppedManually = true
        runCatching { mediaPlayer.setEventListener(null) }
        runCatching { mediaPlayer.stop() }
        detachSurface()
        runCatching { mediaPlayer.release() }
        runCatching { libVLC.release() }
    }

    companion object {
        private const val TAG = "CosmiStreamVlc"
    }
}
