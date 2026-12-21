package app.cosmistream.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import app.cosmistream.playback.MediaChapter
import dev.jdtech.mpv.MPVLib
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Locale

/**
 * Embedded libmpv (dev.jdtech.mpv) playing into a [SurfaceView].
 *
 * Threading: create, control and release on the main thread. mpv's event thread only posts to the main
 * thread, and every posted callback re-checks [released], so nothing reaches the listener after [release].
 * Fast-changing values (position, cache) are read on demand by [poll] instead of being observed.
 */
class MpvPlayer(
    context: Context,
    private val listener: Listener,
    /** No video output / surface at all (music): files load immediately and video tracks (cover art) are ignored. */
    private val audioOnly: Boolean = false
) : SurfaceHolder.Callback {

    interface Listener {
        /** pause / file state changed (main thread). */
        fun onStateChanged()
        fun onTracksChanged()
        fun onChaptersChanged()
        /**
         * The file couldn't be opened or playback ended abnormally (main thread). [httpStatus] is the last HTTP error
         * status FFmpeg logged for this file (401, 403, 404, 5xx…), or 0 when none was seen.
         */
        fun onError(message: String, httpStatus: Int)
    }

    /**
     * An external subtitle added to every file once it is loaded. [fallbackUrl] is tried when [url] can't be loaded
     * (e.g. the server ignores auth headers). [key] is the caller's id for it (see [externalSubKey]).
     */
    data class ExternalSub(val url: String, val title: String?, val lang: String?, val fallbackUrl: String? = null, val key: Int = -1)

    data class Track(
        /** "video", "audio" or "sub". */
        val type: String,
        val id: Int,
        val lang: String?,
        val title: String?,
        val codec: String?,
        val selected: Boolean,
        val isDefault: Boolean,
        val forced: Boolean,
        val external: Boolean,
        val width: Int?,
        val height: Int?,
        val channels: Int?,
        val sampleRate: Int?,
        val fps: Double?
    ) {
        /** "English" / "Commentary" / "Track 2". */
        fun label(): String {
            val language = lang?.let { displayLanguage(it) }
            val t = title?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                language != null && t != null && !t.equals(language, ignoreCase = true) -> "$language · $t"
                language != null -> language
                t != null -> t
                else -> "Track $id"
            }
        }

        /** "HEVC · 1920×1080 · 23.976 fps" / "EAC3 · 5.1 · 48 kHz" / "SUBRIP · Forced". */
        fun detail(): String {
            val parts = ArrayList<String>()
            codec?.takeIf { it.isNotBlank() }?.let { parts += it.uppercase(Locale.ROOT) }
            if (width != null && height != null && width > 0 && height > 0) parts += "${width}×$height"
            fps?.takeIf { it > 0.0 }?.let { parts += String.format(Locale.US, "%.3g fps", it) }
            channels?.takeIf { it > 0 }?.let {
                parts += when (it) {
                    1 -> "Mono"
                    2 -> "Stereo"
                    6 -> "5.1"
                    8 -> "7.1"
                    else -> "$it ch"
                }
            }
            sampleRate?.takeIf { it > 0 }?.let { parts += "${it / 1000} kHz" }
            if (forced) parts += "Forced"
            if (isDefault) parts += "Default"
            if (external) parts += "External"
            return parts.joinToString(" · ")
        }
    }

    /** Values read by [poll]. */
    var positionMs = 0L; private set
    /** <= 0 when unknown (live streams, not loaded yet). */
    var durationMs = 0L; private set
    /** End of the demuxer cache (how far ahead is buffered), ms; 0 when unknown. */
    var bufferedToMs = 0L; private set
    var cachePercent = 0; private set
    var paused = false; private set
    var buffering = false; private set
    var eofReached = false; private set
    var fileLoaded = false; private set
    /** Counts FILE_LOADED events (a reload / stream switch starts a new file without this player's subtitles). */
    var loadSerial = 0; private set

    var tracks: List<Track> = emptyList(); private set
    var chapters: List<MediaChapter> = emptyList(); private set

    /** mpv's last error-level log line (written on mpv's thread). */
    @Volatile private var lastError: String? = null
    /** Last HTTP error status FFmpeg / mpv logged for the current file (written on mpv's thread); 0 = none. */
    @Volatile private var lastHttpStatus = 0
    @Volatile var released = false; private set

    private val main = Handler(Looper.getMainLooper())
    private val mpv: MPVLib
    val view: SurfaceView = SurfaceView(context)

    private var surfaceAttached = false
    /** Extra HTTP request headers ("Name: value") for every stream this player opens; see [setHttpHeaders]. */
    private var httpHeaders: List<String> = emptyList()
    /** External subtitles added to every file once it is loaded; see [setExternalSubtitles]. */
    private var externalSubs: List<ExternalSub> = emptyList()
    /** mpv track id -> [ExternalSub.key] of the subtitles added to the current file. */
    private val externalSubTracks = HashMap<Int, Int>()
    private var pendingUrl: String? = null
    private var pendingStartMs = 0L
    /** A file is between START_FILE and END_FILE. */
    private var fileActive = false
    /**
     * END_FILE bookkeeping: an END_FILE is only an error when it belongs to the latest loadfile
     * ([startsSeen] >= [loadsIssued]) and we didn't stop that file ourselves ([stoppedLoad]).
     */
    private var loadsIssued = 0
    private var startsSeen = 0
    private var stoppedLoad = -1

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String) = onMain {
            when (property) {
                "track-list" -> { readTracks(); listener.onTracksChanged() }
                "chapter-list" -> { readChapters(); listener.onChaptersChanged() }
            }
        }
        override fun eventProperty(property: String, value: Long) {}
        override fun eventProperty(property: String, value: Double) {}
        override fun eventProperty(property: String, value: Boolean) = onMain {
            when (property) {
                "pause" -> { paused = value; listener.onStateChanged() }
                "eof-reached" -> { eofReached = value; listener.onStateChanged() }
            }
        }
        override fun eventProperty(property: String, value: String) {}
        override fun event(eventId: Int) {
            // Capture the file's last error here, in mpv's callback order (log lines are delivered from the same event
            // loop), rather than on the main thread where a late post could clear or overwrite it.
            if (eventId == MPVLib.MpvEvent.MPV_EVENT_START_FILE) {
                lastError = null
                lastHttpStatus = 0
            }
            val errorAtEnd = if (eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE) lastError else null
            val statusAtEnd = if (eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE) lastHttpStatus else 0
            onMain { onEvent(eventId, errorAtEnd, statusAtEnd) }
        }
    }

    private fun onEvent(eventId: Int, errorAtEnd: String?, statusAtEnd: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                startsSeen++
                fileActive = true
                fileLoaded = false
            }
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                fileLoaded = true
                loadSerial++
                // `start` is a global option: don't let it apply to a later reload.
                runCatching { mpv.setPropertyString("start", "none") }
                // "auto": add without selecting, so mpv's slang/default selection still decides; the track picker lists them.
                externalSubTracks.clear()
                for (sub in externalSubs) {
                    if (!addSubtitle(sub, sub.url) && sub.fallbackUrl != null) addSubtitle(sub, sub.fallbackUrl)
                }
                readTracks()
                readChapters()
                listener.onTracksChanged()
                listener.onChaptersChanged()
                listener.onStateChanged()
            }
            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
                val wasLoaded = fileLoaded
                fileActive = false
                fileLoaded = false
                if (startsSeen >= loadsIssued && stoppedLoad != loadsIssued) {
                    // keep-open=yes: a normal EOF pauses on the last frame, so an END_FILE we didn't ask for is a failure.
                    val reason = errorAtEnd ?: if (wasLoaded) "Playback stopped unexpectedly" else "Couldn't open the stream"
                    listener.onError(reason, statusAtEnd)
                }
                listener.onStateChanged()
            }
        }
    }

    private val logObserver = object : MPVLib.LogObserver {
        override fun logMessage(prefix: String, level: Int, text: String) {
            if (level <= MPVLib.MpvLogLevel.MPV_LOG_LEVEL_WARN) {
                // FFmpeg: "HTTP error 401 Unauthorized" (warning) / "Server returned 403 Forbidden (access denied)";
                // mpv's own stream_lavf / curl: "HTTP error 401".
                httpStatusIn(text)?.let { lastHttpStatus = it }
            }
            if (level <= MPVLib.MpvLogLevel.MPV_LOG_LEVEL_ERROR) {
                lastError = "$prefix: ${text.trim()}"
                Log.w(TAG, "[$prefix] ${text.trim()}")
            }
        }
    }

    /** Adds [url] for [sub]; true when mpv got a new subtitle track (sub-add runs synchronously). */
    private fun addSubtitle(sub: ExternalSub, url: String): Boolean {
        val before = mpv.getPropertyInt("track-list/count") ?: 0
        val cmd = arrayListOf("sub-add", url, "auto")
        if (sub.title != null || sub.lang != null) cmd += sub.title.orEmpty()
        if (sub.lang != null) cmd += sub.lang
        runCatching { mpv.command(cmd.toTypedArray()) }
        val after = mpv.getPropertyInt("track-list/count") ?: 0
        if (after <= before) return false
        mpv.getPropertyInt("track-list/${after - 1}/id")?.let { externalSubTracks[it] = sub.key }
        return true
    }

    /**
     * Adds and selects a subtitle file the user picked ([url]: a path or `fdclose://<fd>`) for the current file only.
     * True when mpv got a new subtitle track.
     */
    fun addSubtitleFile(url: String, title: String): Boolean {
        if (released || !fileLoaded) return false
        val before = mpv.getPropertyInt("track-list/count") ?: 0
        runCatching { mpv.command(arrayOf("sub-add", url, "select", title)) }
        val after = mpv.getPropertyInt("track-list/count") ?: 0
        readTracks()
        listener.onTracksChanged()
        return after > before
    }

    /**
     * Adds a downloaded online subtitle ([path]) to the current file, selecting it when [select]. Returns the new mpv
     * track id, or null when mpv couldn't load it.
     */
    fun addOnlineSubtitle(path: String, title: String, lang: String?, select: Boolean): Int? {
        if (released || !fileLoaded) return null
        val before = mpv.getPropertyInt("track-list/count") ?: 0
        val cmd = arrayListOf("sub-add", path, if (select) "select" else "auto", title)
        if (lang != null) cmd += lang
        runCatching { mpv.command(cmd.toTypedArray()) }
        val after = mpv.getPropertyInt("track-list/count") ?: 0
        val id = if (after > before) mpv.getPropertyInt("track-list/${after - 1}/id") else null
        readTracks()
        listener.onTracksChanged()
        return id
    }

    /** The [ExternalSub.key] of subtitle track [trackId] when it is one of ours, else null. */
    fun externalSubKey(trackId: Int): Int? = externalSubTracks[trackId]

    /** mpv subtitle track id of the external subtitle with [key], or null. */
    fun externalSubTrack(key: Int): Int? = externalSubTracks.entries.firstOrNull { it.value == key }?.key

    init {
        val ctx = context.applicationContext
        mpv = MPVLib.create(ctx) ?: throw IllegalStateException("libmpv couldn't be created")
        try {
            if (audioOnly) {
                mpv.setOptionString("vo", "null")
                mpv.setOptionString("vid", "no")
            } else {
                mpv.setOptionString("vo", VO)
                mpv.setOptionString("gpu-context", "android")
                mpv.setOptionString("opengl-es", "yes")
                mpv.setOptionString("hwdec", "mediacodec,mediacodec-copy")
                mpv.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
            }
            mpv.setOptionString("ao", "audiotrack,opensles")
            val caFile = caBundle(ctx)
            mpv.setOptionString("tls-verify", if (caFile != null) "yes" else "no")
            caFile?.let { mpv.setOptionString("tls-ca-file", it.path) }
            mpv.setOptionString("user-agent", USER_AGENT)
            mpv.setOptionString("network-timeout", "120")
            mpv.setOptionString("cache", "yes")
            mpv.setOptionString("demuxer-max-bytes", "${64 * 1024 * 1024}")
            mpv.setOptionString("demuxer-max-back-bytes", "${32 * 1024 * 1024}")
            mpv.setOptionString("demuxer-readahead-secs", "30")
            mpv.setOptionString("force-window", "no")
            mpv.setOptionString("idle", "yes")
            mpv.setOptionString("keep-open", "yes")
            mpv.setOptionString("osd-level", "0")
            mpv.setOptionString("input-default-bindings", "no")
            mpv.setOptionString("input-vo-keyboard", "no")
            mpv.setOptionString("ytdl", "no")
            mpv.setOptionString("save-position-on-quit", "no")
            val language = Locale.getDefault().isO3LanguageOrNull()
            val prefs = listOfNotNull(Locale.getDefault().language.takeIf { it.isNotBlank() }, language, "en", "eng").distinct().joinToString(",")
            mpv.setOptionString("alang", prefs)
            mpv.setOptionString("slang", prefs)
            subtitleFont(ctx)?.let { (dir, family) ->
                mpv.setOptionString("sub-fonts-dir", dir.path)
                mpv.setOptionString("sub-font", family)
            }
            mpv.init()
            mpv.addObserver(observer)
            mpv.addLogObserver(logObserver)
            mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("track-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
            mpv.observeProperty("chapter-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
        } catch (t: Throwable) {
            runCatching { mpv.destroy() }
            released = true
            throw t
        }
        if (!audioOnly) view.holder.addCallback(this)
    }

    // region control

    /** Opens [url] (replacing the current file), starting at [startMs]. Deferred until the surface exists. */
    fun load(url: String, startMs: Long = 0L) {
        if (released) return
        if (!surfaceAttached && !audioOnly) {
            pendingUrl = url
            pendingStartMs = startMs
            return
        }
        loadNow(url, startMs)
    }

    /**
     * Sets HTTP headers sent with every stream request from now on (main file and added subtitles), e.g. an
     * auth token, so credentials never have to go into the URL. Header lines must not contain commas
     * (mpv's list separator). Empty clears them.
     */
    fun setHttpHeaders(headers: List<String>) {
        if (released) return
        httpHeaders = headers.filter { it.isNotBlank() && ',' !in it && '\n' !in it && '\r' !in it }
        runCatching { mpv.setPropertyString("http-header-fields", httpHeaders.joinToString(",")) }
    }

    /** External subtitles added each time a file finishes loading. */
    fun setExternalSubtitles(subs: List<ExternalSub>) {
        externalSubs = subs
    }

    // region per-stream options (official sources: YouTube DASH audio, IPTV User-Agent / Referer)

    /**
     * Options for the files loaded from now on: [userAgent] / [referrer] (null = the app defaults) and external audio
     * files played alongside the video (YouTube's separate DASH audio). Commas in values are fine here (unlike
     * [setHttpHeaders]): each value is set as a single list item.
     */
    fun setStreamOptions(userAgent: String?, referrer: String?, audioFiles: List<String>) {
        if (released) return
        runCatching { mpv.setPropertyString("user-agent", userAgent ?: USER_AGENT) }
        runCatching { mpv.setPropertyString("referrer", referrer.orEmpty()) }
        runCatching { mpv.command(arrayOf("change-list", "audio-files", "clr", "")) }
        for (a in audioFiles) runCatching { mpv.command(arrayOf("change-list", "audio-files", "append", a)) }
    }

    /** Video decoding on / off for the current and later files (audio-only / background playback). */
    fun setVideoEnabled(enabled: Boolean) {
        if (released || audioOnly) return
        runCatching { mpv.setPropertyString("vid", if (enabled) "auto" else "no") }
    }

    // endregion

    private fun loadNow(url: String, startMs: Long) {
        loadsIssued++
        eofReached = false
        mpv.setPropertyString("start", if (startMs > 0L) String.format(Locale.US, "%.3f", startMs / 1000.0) else "none")
        mpv.setPropertyBoolean("pause", false)
        mpv.command(arrayOf("loadfile", url, "replace"))
    }

    /** Stops the current file (shows black); not an error. */
    fun stop() {
        if (released) return
        pendingUrl = null
        stoppedLoad = loadsIssued
        mpv.command(arrayOf("stop"))
        fileLoaded = false
        positionMs = 0L
        durationMs = 0L
        bufferedToMs = 0L
        tracks = emptyList()
        chapters = emptyList()
    }

    fun play() {
        if (released) return
        // At the end (keep-open) "play" means start over.
        if (eofReached) seekTo(0L)
        mpv.setPropertyBoolean("pause", false)
    }

    fun pause() {
        if (released) return
        mpv.setPropertyBoolean("pause", true)
    }

    fun togglePause() = if (paused || eofReached) play() else pause()

    fun seekTo(ms: Long) {
        if (released || !fileLoaded) return
        val target = if (durationMs > 0L) ms.coerceIn(0L, durationMs) else ms.coerceAtLeast(0L)
        positionMs = target
        mpv.command(arrayOf("seek", String.format(Locale.US, "%.3f", target / 1000.0), "absolute"))
    }

    fun seekBy(deltaMs: Long) = seekTo(positionMs + deltaMs)

    /** [type] "video" / "audio" / "sub"; null id turns the track type off. */
    fun selectTrack(type: String, id: Int?) {
        if (released) return
        val prop = when (type) {
            "video" -> "vid"
            "audio" -> "aid"
            else -> "sid"
        }
        mpv.setPropertyString(prop, id?.toString() ?: "no")
        readTracks()
        listener.onTracksChanged()
    }

    var speed: Double
        get() = if (released) 1.0 else mpv.getPropertyDouble("speed") ?: 1.0
        set(value) { if (!released) mpv.setPropertyDouble("speed", value) }

    var subDelayMs: Long
        get() = if (released) 0L else ((mpv.getPropertyDouble("sub-delay") ?: 0.0) * 1000).toLong()
        set(value) { if (!released) mpv.setPropertyDouble("sub-delay", value / 1000.0) }

    var audioDelayMs: Long
        get() = if (released) 0L else ((mpv.getPropertyDouble("audio-delay") ?: 0.0) * 1000).toLong()
        set(value) { if (!released) mpv.setPropertyDouble("audio-delay", value / 1000.0) }

    enum class Fit(val label: String) { FIT("Fit"), ZOOM("Zoom / crop"), STRETCH("Stretch") }

    var fit: Fit = Fit.FIT
        set(value) {
            field = value
            if (released) return
            when (value) {
                Fit.FIT -> {
                    mpv.setPropertyDouble("panscan", 0.0)
                    resetAspect()
                }
                Fit.ZOOM -> {
                    resetAspect()
                    mpv.setPropertyDouble("panscan", 1.0)
                }
                Fit.STRETCH -> {
                    mpv.setPropertyDouble("panscan", 0.0)
                    val w = view.width
                    val h = view.height
                    if (w > 0 && h > 0) mpv.setPropertyString("video-aspect-override", String.format(Locale.US, "%.4f", w.toDouble() / h))
                }
            }
        }

    private fun resetAspect() {
        // "no" on current mpv, "-1" on older builds; the unsupported spelling is rejected without effect.
        mpv.setPropertyString("video-aspect-override", "-1")
        mpv.setPropertyString("video-aspect-override", "no")
    }

    /** Refreshes position / duration / cache / buffering. Cheap enough for a 2–4 Hz UI tick. */
    fun poll() {
        if (released || !fileLoaded) {
            buffering = fileActive && !released
            return
        }
        positionMs = ((mpv.getPropertyDouble("time-pos") ?: 0.0) * 1000).toLong().coerceAtLeast(0L)
        durationMs = ((mpv.getPropertyDouble("duration") ?: 0.0) * 1000).toLong()
        val cacheTime = mpv.getPropertyDouble("demuxer-cache-time")
        bufferedToMs = if (cacheTime != null) (cacheTime * 1000).toLong() else 0L
        cachePercent = mpv.getPropertyInt("cache-buffering-state") ?: 0
        val forCache = mpv.getPropertyBoolean("paused-for-cache") ?: false
        val seeking = mpv.getPropertyBoolean("seeking") ?: false
        val idle = mpv.getPropertyBoolean("core-idle") ?: false
        paused = mpv.getPropertyBoolean("pause") ?: paused
        eofReached = mpv.getPropertyBoolean("eof-reached") ?: eofReached
        buffering = forCache || seeking || (idle && !paused && !eofReached)
    }

    // endregion

    // region tracks & chapters

    private fun readTracks() {
        if (released) return
        val count = mpv.getPropertyInt("track-list/count") ?: 0
        val list = ArrayList<Track>(count)
        for (i in 0 until count) {
            val p = "track-list/$i/"
            val type = mpv.getPropertyString(p + "type") ?: continue
            val id = mpv.getPropertyInt(p + "id") ?: continue
            // Embedded cover art shows up as a video track; it isn't something to pick.
            if (type == "video" && mpv.getPropertyBoolean(p + "albumart") == true) continue
            list += Track(
                type = type,
                id = id,
                lang = mpv.getPropertyString(p + "lang")?.takeIf { it.isNotBlank() },
                title = mpv.getPropertyString(p + "title")?.takeIf { it.isNotBlank() },
                codec = mpv.getPropertyString(p + "codec"),
                selected = mpv.getPropertyBoolean(p + "selected") ?: false,
                isDefault = mpv.getPropertyBoolean(p + "default") ?: false,
                forced = mpv.getPropertyBoolean(p + "forced") ?: false,
                external = mpv.getPropertyBoolean(p + "external") ?: false,
                width = if (type == "video") mpv.getPropertyInt(p + "demux-w") else null,
                height = if (type == "video") mpv.getPropertyInt(p + "demux-h") else null,
                channels = if (type == "audio") mpv.getPropertyInt(p + "demux-channel-count") else null,
                sampleRate = if (type == "audio") mpv.getPropertyInt(p + "demux-samplerate") else null,
                fps = if (type == "video") mpv.getPropertyDouble(p + "demux-fps") else null
            )
        }
        tracks = list
    }

    private fun readChapters() {
        if (released) return
        val count = mpv.getPropertyInt("chapter-list/count") ?: 0
        val dur = ((mpv.getPropertyDouble("duration") ?: 0.0) * 1000).toLong()
        val starts = (0 until count).map { i ->
            Triple(i, mpv.getPropertyString("chapter-list/$i/title").orEmpty(),
                ((mpv.getPropertyDouble("chapter-list/$i/time") ?: 0.0) * 1000).toLong())
        }.sortedBy { it.third }
        chapters = starts.mapIndexedNotNull { idx, (_, title, start) ->
            val end = starts.getOrNull(idx + 1)?.third ?: dur
            if (end > start) MediaChapter(title, start, end) else null
        }
    }

    // endregion

    // region surface

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (released) return
        mpv.attachSurface(holder.surface)
        mpv.setOptionString("force-window", "yes")
        surfaceAttached = true
        val url = pendingUrl
        if (url != null) {
            pendingUrl = null
            loadNow(url, pendingStartMs)
        } else {
            mpv.setPropertyString("vo", VO)
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (released) return
        mpv.setPropertyString("android-surface-size", "${width}x$height")
        if (fit == Fit.STRETCH) fit = Fit.STRETCH
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (released || !surfaceAttached) return
        // Must finish before returning: the Surface is invalid afterwards.
        mpv.setPropertyString("vo", "null")
        mpv.setOptionString("force-window", "no")
        mpv.detachSurface()
        surfaceAttached = false
    }

    // endregion

    /** Destroys the mpv instance (blocks until mpv's threads are gone). Idempotent. */
    fun release() {
        if (released) return
        released = true
        main.removeCallbacksAndMessages(null)
        view.holder.removeCallback(this)
        runCatching { mpv.removeObserver(observer) }
        runCatching { mpv.removeLogObserver(logObserver) }
        runCatching {
            if (surfaceAttached) {
                mpv.setPropertyString("vo", "null")
                mpv.detachSurface()
            }
        }
        surfaceAttached = false
        runCatching { mpv.destroy() }
    }

    private inline fun onMain(crossinline block: () -> Unit) {
        main.post { if (!released) block() }
    }

    companion object {
        private const val TAG = "CosmiStreamMpv"
        private const val VO = "gpu"
        private const val USER_AGENT = "CosmiStream-Android/0.1.0-alpha.1"
        private const val CA_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        private val HTTP_STATUS = Regex("""(?:HTTP error|Server returned|HTTP/\d(?:\.\d)?)\s+([45])(\d\d|XX)""", RegexOption.IGNORE_CASE)

        /** "HTTP error 401 Unauthorized" -> 401; "Server returned 5XX Server Error reply" -> 500; else null. */
        fun httpStatusIn(text: String): Int? {
            val m = HTTP_STATUS.find(text) ?: return null
            val tail = m.groupValues[2]
            return m.groupValues[1].toInt() * 100 + (if (tail.equals("XX", ignoreCase = true)) 0 else tail.toInt())
        }

        private fun Locale.isO3LanguageOrNull(): String? = runCatching { isO3Language }.getOrNull()?.takeIf { it.isNotBlank() }

        fun displayLanguage(code: String): String {
            val c = code.trim()
            if (c.isEmpty() || c.equals("und", ignoreCase = true)) return "Unknown"
            @Suppress("DEPRECATION") // Locale(String) keeps ISO 639-2 codes ("eng") that forLanguageTag may not
            val name = runCatching { Locale(c).getDisplayLanguage(Locale.getDefault()) }.getOrNull()
            return if (name.isNullOrBlank() || name.equals(c, ignoreCase = true)) c.uppercase(Locale.ROOT)
            else name.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }

        /**
         * mpv's TLS stack doesn't read Android's certificate store, so export the system (and user-added)
         * CAs to a PEM bundle once a week. Returns null when nothing could be exported.
         */
        private fun caBundle(ctx: Context): File? = try {
            exportCaBundle(ctx)
        } catch (t: Throwable) {
            Log.w(TAG, "CA bundle export failed", t)
            null
        }

        private fun exportCaBundle(ctx: Context): File? {
            val out = File(ctx.filesDir, "mpv/cacert.pem")
            if (out.isFile && out.length() > 0 && System.currentTimeMillis() - out.lastModified() < CA_MAX_AGE_MS) return out
            val ks = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            val sb = StringBuilder()
            for (alias in ks.aliases()) {
                val cert = ks.getCertificate(alias) as? X509Certificate ?: continue
                sb.append("-----BEGIN CERTIFICATE-----\n")
                    .append(Base64.encodeToString(cert.encoded, Base64.DEFAULT))
                    .append("-----END CERTIFICATE-----\n")
            }
            if (sb.isEmpty()) return null
            out.parentFile?.mkdirs()
            val tmp = File(out.path + ".tmp")
            tmp.writeText(sb.toString())
            if (!tmp.renameTo(out)) { tmp.delete(); return null }
            return out
        }

        /**
         * libass in this build has no system font provider; give it one system font in a private directory
         * (copying /system/fonts wholesale would load every font into memory). Returns (dir, family).
         */
        private fun subtitleFont(ctx: Context): Pair<File, String>? = try {
            findSubtitleFont(ctx)
        } catch (t: Throwable) {
            Log.w(TAG, "Subtitle font setup failed", t)
            null
        }

        private fun findSubtitleFont(ctx: Context): Pair<File, String>? {
            val dir = File(ctx.filesDir, "mpv/fonts")
            val candidates = listOf(
                "/system/fonts/Roboto-Regular.ttf" to "Roboto",
                "/system/fonts/NotoSans-Regular.ttf" to "Noto Sans",
                "/system/fonts/DroidSans.ttf" to "Droid Sans"
            )
            for ((path, family) in candidates) {
                val src = File(path)
                if (!src.isFile) continue
                val dst = File(dir, src.name)
                if (!dst.isFile || dst.length() != src.length()) {
                    dir.mkdirs()
                    dir.listFiles()?.forEach { it.delete() }
                    src.copyTo(dst, overwrite = true)
                }
                return dir to family
            }
            return null
        }
    }
}
