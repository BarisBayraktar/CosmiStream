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
 * Embedded libmpv (dev.jdtech.mpv) playing into a [SurfaceView], with automatic fallback to embedded
 * libVLC ([VlcBackend]) when libmpv cannot initialize or fails to open/play a stream. With `preferExo` (Dolby Vision /
 * HDR10+ streams) a Media3 ExoPlayer engine ([ExoBackend]) plays first and hands over to mpv / libVLC when it fails.
 *
 * Threading: create, control and release on the main thread. mpv's event thread only posts to the main
 * thread, and every posted callback re-checks [released], so nothing reaches the listener after [release].
 * Fast-changing values (position, cache) are read on demand by [poll] instead of being observed.
 */
class MpvPlayer(
    context: Context,
    private val listener: Listener,
    /** No video output / surface at all (music): files load immediately and video tracks (cover art) are ignored. */
    private val audioOnly: Boolean = false,
    /**
     * Play through the Media3 ExoPlayer engine ([ExoBackend]: hardware Dolby Vision / HDR10+ decoders) instead of
     * libmpv. When ExoPlayer can't start or fails on a file, this player switches to mpv (or libVLC) for good.
     */
    preferExo: Boolean = false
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
        val fps: Double?,
        /** Dolby Vision profile and level (mpv 0.38+), null when it isn't. */
        val dolbyVision: Pair<Int, Int>? = null,
        /** The codec's profile as the file gives it ("Main 10"), for video. */
        val profile: String? = null
    ) {
        /**
         * "English" / "English · SDH" / "Commentary" / "Track 2". Release groups often title tracks "en full",
         * "cz forced", "en SDH": a leading language code in the title is read as the language, and when it
         * contradicts the track's language tag both are shown ("English · Full (tagged Czech)").
         */
        fun label(): String = trackLabel(id, lang, title, forced)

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
    /** The current file carries embedded cover art (mpv draws it; it is left out of [tracks]). */
    var hasCoverArt = false; private set

    /** mpv's last error-level log line (written on mpv's thread). */
    @Volatile private var lastError: String? = null
    /** Last HTTP error status FFmpeg / mpv logged for the current file (written on mpv's thread); 0 = none. */
    @Volatile private var lastHttpStatus = 0
    @Volatile var released = false; private set

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var mpv: MPVLib? = null
    private var vlc: VlcBackend? = null
    /** True while libVLC is actively handling playback instead of libmpv. */
    var usingVlc = false; private set
    private var exo: ExoBackend? = null
    /** True while the Media3 ExoPlayer engine (Dolby Vision / HDR10+) is handling playback; never with [usingVlc]. */
    var usingExo = false; private set
    /**
     * The kind of HDR now playing (null: SDR or not known yet). [named]: what the stream's name says, used where the
     * engine can't tell: phones' hardware decoders often leave the colours out (mpv then takes the video for SDR), and
     * libVLC doesn't report them.
     */
    internal fun hdrKind(named: TorrentHealth.HdrKind?): TorrentHealth.HdrKind? {
        if (released || !fileLoaded) return null
        val video = tracks.firstOrNull { it.type == "video" && it.selected } ?: tracks.firstOrNull { it.type == "video" }
        val e = exo
        val seen = when {
            usingVlc -> null
            usingExo && e != null -> TorrentHealth.hdrKind(TorrentHealth.Picture(gamma = e.gamma), e.dolbyVision,
                named == TorrentHealth.HdrKind.HDR10_PLUS)
            else -> TorrentHealth.hdrKind(picture, video?.dolbyVision != null)
        }
        if (seen != null || named == null) return seen
        val unsure = when {
            usingVlc -> true
            usingExo -> e?.colorsUnknown == true
            else -> hwdec.startsWith("mediacodec")
        }
        return named.takeIf { unsure && TorrentHealth.mayBeHdr(if (usingExo) e?.videoMime else video?.codec, video?.profile) }
    }

    /** ExoPlayer failed once in this player: later files go to mpv / libVLC. */
    private var exoFailed = false
    /** ExoPlayer plays and libmpv hasn't been created yet; [ensureDeferredMpv] creates it on the first fallback. */
    private var mpvDeferred = false
    /** Name of the currently active playback engine ("mpv", "libvlc" or "exoplayer"). */
    val activeBackend: String get() = when {
        usingExo -> "exoplayer"
        usingVlc -> "libvlc"
        else -> "mpv"
    }
    val view: SurfaceView = SurfaceView(context)

    private var surfaceAttached = false
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    /** Extra HTTP request headers ("Name: value") for every stream this player opens; see [setHttpHeaders]. */
    private var httpHeaders: List<String> = emptyList()
    /** All of them, commas and all, for the relay (see [SignInRelay]); and the relay of the current load. */
    private var allHeaders: List<String> = emptyList()
    private var relay: SignInRelay? = null
    /** External subtitles added to every file once it is loaded; see [setExternalSubtitles]. */
    private var externalSubs: List<ExternalSub> = emptyList()
    /** Per-stream options remembered so a libVLC fallback receives the same parameters. */
    private var streamUserAgent: String = USER_AGENT
    private var streamReferrer: String? = null
    private var streamAudioFiles: List<String> = emptyList()
    private var videoEnabled = !audioOnly
    /** mpv track id -> [ExternalSub.key] of the subtitles added to the current file. */
    private val externalSubTracks = HashMap<Int, Int>()
    private var pendingUrl: String? = null
    private var pendingStartMs = 0L
    private var lastLoadedUrl: String? = null
    private var lastLoadStartMs = 0L
    private var vlcTriedForLoad = false
    /** False when the CA bundle couldn't be exported: mpv then can't verify https, so https goes to libVLC. */
    private var mpvCaReady = true
    /** Values mpv reports as they change (stored on its event thread), so [poll] never waits on mpv's core lock. */
    @Volatile private var obsTime = -1.0
    @Volatile private var obsDuration = -1.0
    @Volatile private var obsCacheTime = -1.0
    @Volatile private var obsCachePercent = 0
    @Volatile private var obsPausedForCache = false
    @Volatile private var obsSeeking = false
    @Volatile private var obsCoreIdle = false
    /** Colours of the file and of what mpv draws; empty with the other engines. */
    @Volatile internal var picture = TorrentHealth.Picture(); private set
    /** The hardware decoder mpv is using ("mediacodec"…), "" or "no" without one. */
    @Volatile private var hwdec = ""
    /** `Content-Type` the add-on says the stream really has. */
    private var streamContentType: String? = null

    private fun clearObserved() {
        obsTime = -1.0
        obsDuration = -1.0
        obsCacheTime = -1.0
        obsCachePercent = 0
        obsPausedForCache = false
        obsSeeking = false
        obsCoreIdle = false
        picture = TorrentHealth.Picture()
    }
    /** A file is between START_FILE and END_FILE. */
    private var fileActive = false
    /**
     * END_FILE bookkeeping: an END_FILE is only an error when it belongs to the latest loadfile
     * ([startsSeen] >= [loadsIssued]) and we didn't stop that file ourselves ([stoppedLoad]).
     */
    @Volatile private var loadsIssued = 0
    private var startsSeen = 0
    private var stoppedLoad = -1

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String) = onMain {
            if (usingVlc || usingExo) return@onMain
            when (property) {
                "track-list" -> readInBackground(tracks = true)
                "chapter-list" -> readInBackground(tracks = false)
            }
        }
        override fun eventProperty(property: String, value: Long) {
            if (property == "cache-buffering-state") obsCachePercent = value.toInt()
        }
        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> obsTime = value
                "duration" -> obsDuration = value
                "demuxer-cache-time" -> obsCacheTime = value
                "video-params/max-luma" -> picture = picture.copy(nits = value)
                "video-params/scene-avg" -> picture = picture.copy(sceneNits = value)
                "video-target-params/max-luma" -> picture = picture.copy(outNits = value)
            }
        }
        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "paused-for-cache" -> obsPausedForCache = value
                "seeking" -> obsSeeking = value
                "core-idle" -> obsCoreIdle = value
                "pause", "eof-reached" -> onMain {
                    if (usingVlc || usingExo) return@onMain
                    if (property == "pause") paused = value else eofReached = value
                    listener.onStateChanged()
                }
            }
        }
        override fun eventProperty(property: String, value: String) {
            when (property) {
                "hwdec-current" -> hwdec = value
                "video-params/gamma" -> picture = picture.copy(gamma = value)
                "video-params/primaries" -> picture = picture.copy(primaries = value)
                "video-target-params/gamma" -> picture = picture.copy(outGamma = value)
            }
        }
        override fun event(eventId: Int) {
            // Capture the file's last error here, in mpv's callback order (log lines are delivered from the same event
            // loop), rather than on the main thread where a late post could clear or overwrite it.
            if (eventId == MPVLib.MpvEvent.MPV_EVENT_START_FILE) {
                lastError = null
                lastHttpStatus = 0
                clearObserved()
            }
            val errorAtEnd = if (eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE) lastError else null
            val statusAtEnd = if (eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE) lastHttpStatus else 0
            onMain { onEvent(eventId, errorAtEnd, statusAtEnd) }
        }
    }

    private fun onEvent(eventId: Int, errorAtEnd: String?, statusAtEnd: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                if (usingVlc || usingExo) return
                startsSeen++
                fileActive = true
                fileLoaded = false
            }
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                if (usingVlc || usingExo) return
                fileLoaded = true
                loadSerial++
                // (`start` is a global option; every load sets it, so it needs no reset here.)
                externalSubTracks.clear()
                openFileInBackground()
                listener.onStateChanged()
            }
            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
                if (usingVlc || usingExo) return
                val wasLoaded = fileLoaded
                val resumeAt = if (wasLoaded && positionMs > 1_000L) positionMs else lastLoadStartMs
                fileActive = false
                fileLoaded = false
                // A file replaced before mpv started it gives no START_FILE; an idle mpv means the latest one ended.
                if (startsSeen < loadsIssued && mpv?.getPropertyBoolean("idle-active") == true) startsSeen = loadsIssued
                if (startsSeen >= loadsIssued && stoppedLoad != loadsIssued) {
                    // keep-open=yes: a normal EOF pauses on the last frame, so an END_FILE we didn't ask for is a failure.
                    val reason = errorAtEnd ?: if (wasLoaded) "Playback stopped unexpectedly" else "Couldn't open the stream"
                    val url = lastLoadedUrl
                    // Don't intercept 4xx HTTP errors (e.g. Jellyfin 401 auth retry) or fdclose:// descriptors (loopback fallback).
                    val canTryVlc = url != null &&
                        !vlcTriedForLoad &&
                        !url.startsWith("fdclose://") &&
                        statusAtEnd !in 400..499
                    if (canTryVlc && switchToVlc(url!!, resumeAt, reason)) {
                        return
                    }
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
                Log.w(TAG, "[$prefix] ${LogRedact.text(text.trim())}")
            }
        }
    }

    /** Adds [url] for the subtitle [key]; its track id when mpv got a new subtitle track (sub-add waits for the download). */
    private fun addSubtitle(m: MPVLib, sub: ExternalSub, url: String): Int? {
        val before = m.getPropertyInt("track-list/count") ?: 0
        val cmd = arrayListOf("sub-add", url, "auto")
        if (sub.title != null || sub.lang != null) cmd += sub.title.orEmpty()
        if (sub.lang != null) cmd += sub.lang
        runCatching { m.command(cmd.toTypedArray()) }
        val after = m.getPropertyInt("track-list/count") ?: 0
        return if (after > before) m.getPropertyInt("track-list/${after - 1}/id") else null
    }

    /**
     * Questions to mpv wait until it is between two steps, and it is busiest while a file opens: asked on the main
     * thread (some forty of them, and each subtitle's download) they froze the app for seconds.
     */
    private val background = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "cosmistream-mpv-reads").apply { isDaemon = true }
    }
    /** The [loadSerial] of the file whose subtitles are being added: its tracks are reported once, with them. */
    private var openingSerial = -1
    private val tracksQueued = java.util.concurrent.atomic.AtomicBoolean()
    private val chaptersQueued = java.util.concurrent.atomic.AtomicBoolean()

    /** The file is loaded: adds its subtitles (not selected: mpv's slang decides), then reports tracks and chapters. */
    private fun openFileInBackground() {
        val m = mpv ?: return
        val serial = loadSerial
        val load = loadsIssued
        openingSerial = serial
        val subs = externalSubs.map { Triple(it, through(it.url), it.fallbackUrl?.let(::through)) }
        background.execute {
            val added = HashMap<Int, Int>()
            for ((sub, url, fallback) in subs) {
                if (released || load != loadsIssued) return@execute
                (addSubtitle(m, sub, url) ?: fallback?.let { addSubtitle(m, sub, it) })?.let { added[it] = sub.key }
            }
            if (released || load != loadsIssued) return@execute
            val list = fetchTracks(m)
            val marks = fetchChapters(m)
            onMain {
                if (serial != loadSerial || load != loadsIssued || usingVlc || usingExo) return@onMain
                openingSerial = -1
                externalSubTracks.putAll(added)
                applyTracks(list)
                chapters = marks
                listener.onTracksChanged()
                listener.onChaptersChanged()
                listener.onStateChanged()
            }
        }
    }

    /** mpv says its tracks (or chapters) changed. Several changes in a row are read once. */
    private fun readInBackground(tracks: Boolean) {
        val m = mpv ?: return
        val load = loadsIssued
        if (openingSerial == loadSerial) return // read when its subtitles are in
        val queued = if (tracks) tracksQueued else chaptersQueued
        if (!queued.compareAndSet(false, true)) return
        background.execute {
            queued.set(false)
            if (released || load != loadsIssued) return@execute
            val list = if (tracks) fetchTracks(m) else null
            val marks = if (tracks) null else fetchChapters(m)
            onMain {
                if (load != loadsIssued || usingVlc || usingExo || openingSerial == loadSerial) return@onMain
                list?.let { applyTracks(it); listener.onTracksChanged() }
                marks?.let { chapters = it; listener.onChaptersChanged() }
            }
        }
    }

    /**
     * Adds and selects a subtitle file the user picked ([url]: a path or `fdclose://<fd>`) for the current file only.
     * True when the active backend got a new subtitle track.
     */
    fun addSubtitleFile(url: String, title: String): Boolean {
        if (released || !fileLoaded) return false
        if (usingExo) return exo?.addSubtitleFile(url, title, null, select = true) != null
        if (usingVlc) return vlc?.addSubtitleFile(url, select = true) != null
        val m = mpv ?: return false
        val before = m.getPropertyInt("track-list/count") ?: 0
        runCatching { m.command(arrayOf("sub-add", url, "select", title)) }
        val after = m.getPropertyInt("track-list/count") ?: 0
        readTracks()
        listener.onTracksChanged()
        return after > before
    }

    /**
     * Adds a downloaded online subtitle ([path]) to the current file, selecting it when [select]. Returns the new
     * track id, or null when it couldn't be loaded.
     */
    fun addOnlineSubtitle(path: String, title: String, lang: String?, select: Boolean): Int? {
        if (released || !fileLoaded) return null
        if (usingExo) return exo?.addSubtitleFile(path, title, lang, select)
        if (usingVlc) return vlc?.addSubtitleFile(path, select = select)
        val m = mpv ?: return null
        val before = m.getPropertyInt("track-list/count") ?: 0
        val cmd = arrayListOf("sub-add", path, if (select) "select" else "auto", title)
        if (lang != null) cmd += lang
        runCatching { m.command(cmd.toTypedArray()) }
        val after = m.getPropertyInt("track-list/count") ?: 0
        val id = if (after > before) m.getPropertyInt("track-list/${after - 1}/id") else null
        readTracks()
        listener.onTracksChanged()
        return id
    }

    /** The [ExternalSub.key] of subtitle track [trackId] when it is one of ours, else null. */
    fun externalSubKey(trackId: Int): Int? = when {
        usingExo -> exo?.externalSubKey(trackId)
        usingVlc -> vlc?.externalSubKey(trackId)
        else -> externalSubTracks[trackId]
    }

    /** Subtitle track id of the external subtitle with [key], or null. */
    fun externalSubTrack(key: Int): Int? = when {
        usingExo -> exo?.externalSubTrack(key)
        usingVlc -> vlc?.externalSubTrack(key)
        else -> externalSubTracks.entries.firstOrNull { it.value == key }?.key
    }

    private fun ensureVlc(): VlcBackend {
        vlc?.let { return it }
        return VlcBackend(appContext, view, audioOnly, object : VlcBackend.Callbacks {
            override fun onFileLoaded() {
                if (released || !usingVlc) return
                syncFromVlc()
                loadSerial++
                listener.onStateChanged()
            }
            override fun onStateChanged() {
                if (released || !usingVlc) return
                syncFromVlc()
                listener.onStateChanged()
            }
            override fun onTracksChanged() {
                if (released || !usingVlc) return
                tracks = vlc?.tracks.orEmpty()
                listener.onTracksChanged()
            }
            override fun onChaptersChanged() {
                if (released || !usingVlc) return
                chapters = vlc?.chapters.orEmpty()
                listener.onChaptersChanged()
            }
            override fun onError(message: String) {
                if (released || !usingVlc) return
                syncFromVlc()
                listener.onError(message, 0)
            }
        }).also { vlc = it }
    }

    private fun syncFromVlc() {
        val v = vlc ?: return
        positionMs = v.positionMs
        durationMs = v.durationMs
        bufferedToMs = 0L
        cachePercent = v.cachePercent
        paused = v.paused
        buffering = v.buffering
        eofReached = v.eofReached
        fileLoaded = v.fileLoaded
        tracks = v.tracks
        chapters = v.chapters
    }

    private fun ensureExo(): ExoBackend {
        exo?.let { return it }
        return ExoBackend(view.context, view, object : ExoBackend.Callbacks {
            override fun onFileLoaded() {
                if (released || !usingExo) return
                syncFromExo()
                loadSerial++
                listener.onStateChanged()
            }
            override fun onStateChanged() {
                if (released || !usingExo) return
                syncFromExo()
                listener.onStateChanged()
            }
            override fun onTracksChanged() {
                if (released || !usingExo) return
                tracks = exo?.tracks.orEmpty()
                listener.onTracksChanged()
            }
            override fun onError(message: String, httpStatus: Int, otherEngine: Boolean) {
                if (released || !usingExo) return
                // Not from inside ExoPlayer's own listener dispatch: the fallback releases that player.
                onMain {
                    if (!usingExo) return@onMain
                    if (otherEngine) {
                        fallbackFromExo(message)
                    } else {
                        // Network / server trouble: mpv would fare no better, and the next load stays on ExoPlayer.
                        syncFromExo()
                        listener.onError(message, httpStatus)
                        listener.onStateChanged()
                    }
                }
            }
        }).also { exo = it }
    }

    private fun syncFromExo() {
        val e = exo ?: return
        positionMs = e.positionMs
        durationMs = e.durationMs
        bufferedToMs = e.bufferedToMs
        cachePercent = e.cachePercent
        paused = e.paused
        buffering = e.buffering
        eofReached = e.eofReached
        fileLoaded = e.fileLoaded
        tracks = e.tracks
        chapters = emptyList()
    }

    /** Drops the ExoPlayer engine for the rest of this player's life and hands the surface to mpv when it exists. */
    private fun leaveExo() {
        exoFailed = true
        usingExo = false
        exo?.release()
        exo = null
        fileLoaded = false
        tracks = emptyList()
        ensureDeferredMpv()
        if (mpv != null && surfaceAttached && !audioOnly) attachMpvSurface()
    }

    /**
     * The HDR setting changed while playing: [native] plays through ExoPlayer, which can send HDR to the screen, else
     * mpv shows it as SDR. The file goes on where it was when that takes another engine. False when it can't.
     */
    fun changeHdr(native: Boolean, toneMap: Boolean): Boolean {
        if (released || usingVlc || audioOnly) return false
        runCatching { mpv?.setPropertyString("tone-mapping", if (toneMap) "bt.2446a" else "auto") }
        if (native == usingExo) return true
        val url = lastLoadedUrl ?: return false
        val at = if (positionMs > 0L) positionMs else lastLoadStartMs
        if (!native) {
            leaveExo()
            loadNow(url, at)
            listener.onStateChanged()
            return true
        }
        try {
            ensureExo()
        } catch (t: Throwable) {
            Log.w(TAG, "ExoPlayer initialization failed; staying on mpv: ${LogRedact.err(t)}")
            exo = null
            return false
        }
        exoFailed = false
        // From here on mpv's own events (it stops) are not the player's.
        usingExo = true
        mpv?.let { m ->
            runCatching { m.command(arrayOf("stop")) }
            if (surfaceAttached) {
                runCatching { m.setPropertyString("vo", "null") }
                runCatching { m.setOptionString("force-window", "no") }
                runCatching { m.detachSurface() }
            }
        }
        stopRelay()
        loadNow(url, at)
        listener.onStateChanged()
        return true
    }

    /** ExoPlayer couldn't play the file (or one of its track types): continue it with mpv / libVLC from where it was. */
    private fun fallbackFromExo(reason: String) {
        val e = exo ?: return
        // positionMs starts at the load's start position and keeps the last polled one after an error.
        val resumeAt = if (e.positionMs > 1_000L) e.positionMs else lastLoadStartMs
        val url = lastLoadedUrl
        Log.w(TAG, "ExoPlayer failed (${LogRedact.text(reason)}); falling back to ${if (mpv != null) "mpv" else "libVLC"}")
        leaveExo()
        if (url != null) {
            try {
                loadNow(url, resumeAt)
            } catch (t: Throwable) {
                Log.w(TAG, "Fallback after ExoPlayer failed: ${LogRedact.err(t)}")
                listener.onError(reason, 0)
            }
        }
        listener.onStateChanged()
    }

    private fun switchToVlc(url: String, startMs: Long, mpvReason: String): Boolean {
        vlcTriedForLoad = true
        return try {
            Log.w(TAG, "mpv failed (${LogRedact.text(mpvReason)}); falling back to libVLC")
            // Detach mpv from the SurfaceView first: an Android Surface only supports one producer at a time.
            mpv?.let { m ->
                runCatching { m.command(arrayOf("stop")) }
                if (surfaceAttached && !audioOnly) {
                    runCatching { m.setPropertyString("vo", "null") }
                    runCatching { m.setOptionString("force-window", "no") }
                    runCatching { m.detachSurface() }
                }
            }
            val backend = ensureVlc()
            usingVlc = true
            relayFor(url, vlcEngine = true)
            backend.setExternalSubtitles(externalSubs.map { it.copy(url = through(it.url)) })
            backend.setVideoEnabled(videoEnabled)
            backend.fit = fit
            if (surfaceAttached && !audioOnly) {
                backend.attachSurface(surfaceWidth, surfaceHeight)
            }
            backend.load(through(url), startMs, streamUserAgent, streamReferrer, streamAudioFiles.map(::through))
            syncFromVlc()
            listener.onStateChanged()
            true
        } catch (t: Throwable) {
            Log.w(TAG, "libVLC fallback failed to start: ${LogRedact.err(t)}")
            usingVlc = false
            false
        }
    }

    private fun switchBackToMpv() {
        if (!usingVlc || mpv == null) return
        vlc?.stop()
        vlc?.detachSurface()
        usingVlc = false
        if (surfaceAttached && !audioOnly) attachMpvSurface()
    }

    private fun attachMpvSurface() {
        val holder = view.holder
        mpv?.let { m ->
            runCatching { m.attachSurface(holder.surface) }
            runCatching { m.setOptionString("force-window", "yes") }
            if (surfaceWidth > 0 && surfaceHeight > 0) {
                runCatching { m.setPropertyString("android-surface-size", "${surfaceWidth}x$surfaceHeight") }
            }
            runCatching { m.setPropertyString("vo", VO) }
        }
    }

    init {
        val ctx = appContext
        val preferVlc = ctx.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)
            .getString("player_engine", "mpv").equals("vlc", ignoreCase = true)
        if (preferVlc) {
            try {
                ensureVlc()
                usingVlc = true
            } catch (vlcErr: Throwable) {
                released = true
                throw vlcErr
            }
        } else {
            // ExoPlayer first when it is preferred: mpv is only created if a file has to fall back to it, so opening
            // and leaving the player on a TV box doesn't pay for an idle libmpv every time.
            val exoStarted = preferExo && !audioOnly && runCatching { ensureExo() }
                .onFailure { t ->
                    Log.w(TAG, "ExoPlayer initialization failed; using mpv / libVLC: ${LogRedact.err(t)}")
                    exo = null
                    exoFailed = true
                }.isSuccess
            if (exoStarted) {
                usingExo = true
                mpvDeferred = true
            } else {
                val createdMpv = runCatching { createMpv() }
                if (createdMpv.isSuccess) mpv = createdMpv.getOrThrow() else mpvFailed(createdMpv.exceptionOrNull())
            }
        }
        if (preferExo && !audioOnly && usingVlc && !exoFailed) {
            // libVLC preferred in settings: it stays ready (unattached) as the fallback.
            try {
                ensureExo()
                usingExo = true
                usingVlc = false
            } catch (t: Throwable) {
                Log.w(TAG, "ExoPlayer initialization failed; using libVLC: ${LogRedact.err(t)}")
                exo = null
                exoFailed = true
            }
        }
        if (!audioOnly) view.holder.addCallback(this)
    }

    /** Creates and configures libmpv (heavy: native threads, CA bundle, shaders, fonts). Throws when it can't. */
    private fun createMpv(): MPVLib {
        val ctx = appContext
        val m = MPVLib.create(ctx) ?: throw IllegalStateException("libmpv couldn't be created")
        try {
            val sp = ctx.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)
            val hwdecOn = sp.getBoolean("player_hwdec", true)
            val transcode = sp.getString("streaming_transcode_profile", "Disabled") ?: "Disabled"
            val surround = AudioOutput.surround(sp)
            val hdrPolicy = sp.getString("hdr_policy", "AUTO") ?: "AUTO"
            val cacheLbl = sp.getString("streaming_cache_size", "10 GiB") ?: "10 GiB"
            val constrainedTv = DeviceProfile.constrainedTv(ctx)
            if (audioOnly) {
                m.setOptionString("vo", "null")
                m.setOptionString("vid", "no")
            } else {
                m.setOptionString("vo", VO)
                m.setOptionString("gpu-context", "android")
                m.setOptionString("opengl-es", "yes")
                val hw = when {
                    !hwdecOn || transcode.equals("Software (CPU)", ignoreCase = true) -> "no"
                    transcode.equals("Hardware (MediaCodec)", ignoreCase = true) -> "mediacodec-copy"
                    else -> "mediacodec,mediacodec-copy"
                }
                m.setOptionString("hwdec", hw)
                m.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
                if (hdrPolicy.equals("FORCE_SDR", ignoreCase = true) || hdrPolicy.equals("TONE_MAP", ignoreCase = true)) {
                    runCatching { m.setOptionString("tone-mapping", "bt.2446a") }
                }
                MpvShaders.applyToMpv(ctx, m, sp.getString("player_shader_preset", "off"))
            }
            m.setOptionString("audio-channels", if (surround) "auto-safe" else "stereo")
            spdif = if (AudioOutput.passthrough(ctx, sp)) AudioOutput.deviceSpdif(ctx) else ""
            if (spdif.isNotEmpty()) m.setOptionString("audio-spdif", spdif)
            m.setOptionString("ao", "audiotrack,opensles")
            // 24-bit sources (FLAC, ALAC, PCM) keep their depth: without this mpv hands AudioTrack 16-bit for any
            // integer format. Only PCM is affected; a bitstream (audio-spdif) passes as it is.
            m.setOptionString("audio-format", "float")
            // Never disable certificate checks. Without a CA bundle https loads are handed to libVLC (see loadNow).
            val caFile = caBundle(ctx)
            m.setOptionString("tls-verify", "yes")
            if (caFile != null) {
                m.setOptionString("tls-ca-file", caFile.path)
            } else {
                mpvCaReady = false
            }
            m.setOptionString("user-agent", USER_AGENT)
            m.setOptionString("network-timeout", "120")
            m.setOptionString("cache", "yes")
            val demuxBytes = when {
                constrainedTv && cacheLbl.contains("No cach", ignoreCase = true) -> 16L * 1024 * 1024
                constrainedTv -> 48L * 1024 * 1024
                cacheLbl.contains("No cach", ignoreCase = true) -> 32L * 1024 * 1024
                cacheLbl.startsWith("20") || cacheLbl.contains("Unlimited", ignoreCase = true) -> 160L * 1024 * 1024
                else -> 96L * 1024 * 1024
            }
            m.setOptionString("demuxer-max-bytes", "$demuxBytes")
            m.setOptionString("demuxer-max-back-bytes", "$demuxBytes")
            m.setOptionString("demuxer-readahead-secs", if (constrainedTv) "15" else "30")
            m.setOptionString("force-seekable", "yes")
            m.setOptionString("force-window", "no")
            m.setOptionString("idle", "yes")
            m.setOptionString("keep-open", "yes")
            m.setOptionString("osd-level", "0")
            m.setOptionString("input-default-bindings", "no")
            m.setOptionString("input-vo-keyboard", "no")
            m.setOptionString("ytdl", "no")
            // mpv's own Lua scripts (statistics, console, menus): each would start a thread and an interpreter every time
            // a player opens, and none is reachable here.
            for (script in listOf("scripts", "stats-overlay", "console", "auto-profiles", "select", "commands", "context-menu", "positioning"))
                runCatching { m.setOptionString("load-$script", "no") }
            m.setOptionString("save-position-on-quit", "no")
            val language = Locale.getDefault().isO3LanguageOrNull()
            val prefs = listOfNotNull(Locale.getDefault().language.takeIf { it.isNotBlank() }, language, "en", "eng").distinct().joinToString(",")
            // Settings → Subtitles → Preferred Audio Languages; empty keeps the default (device language, then English).
            val audio = AudioLanguages.withTwoLetter(AudioLanguages.preferred(ctx))
            m.setOptionString("alang", if (audio.isNotEmpty()) audio.joinToString(",") else prefs)
            // Settings → Subtitles → Preferred Languages; none set keeps the default (device language, then English).
            val subs = OnlineSubtitles.trackLanguages(ctx)
            m.setOptionString("slang", if (subs.isNotEmpty()) subs.joinToString(",") else prefs)
            subtitleFont(ctx)?.let { (dir, family) ->
                m.setOptionString("sub-fonts-dir", dir.path)
                m.setOptionString("sub-font", family)
            }
            // Settings → Audio & Subtitles → Appearance (size, colour, outline / box, position, bold).
            for ((k, v) in SubtitleStyle.mpvOptions(ctx)) m.setOptionString(k, v)
            m.init()
            m.addObserver(observer)
            m.addLogObserver(logObserver)
            m.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            m.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            m.observeProperty("track-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
            m.observeProperty("chapter-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
            for (p in listOf("time-pos", "duration", "demuxer-cache-time")) m.observeProperty(p, MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            m.observeProperty("cache-buffering-state", MPVLib.MpvFormat.MPV_FORMAT_INT64)
            for (p in listOf("video-params/gamma", "video-params/primaries", "video-target-params/gamma", "hwdec-current"))
                m.observeProperty(p, MPVLib.MpvFormat.MPV_FORMAT_STRING)
            for (p in listOf("video-params/max-luma", "video-params/scene-avg", "video-target-params/max-luma")) m.observeProperty(p, MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            for (p in listOf("paused-for-cache", "seeking", "core-idle")) m.observeProperty(p, MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            return m
        } catch (t: Throwable) {
            runCatching { m.destroy() }
            throw t
        }
    }

    /** Falls back from libmpv to libVLC for good (libmpv couldn't initialize). */
    private fun mpvFailed(mpvErr: Throwable?) {
        Log.w(TAG, "libmpv initialization failed; falling back to libVLC: ${LogRedact.err(mpvErr)}")
        try {
            ensureVlc()
            usingVlc = true
        } catch (vlcErr: Throwable) {
            released = true
            if (mpvErr != null) vlcErr.addSuppressed(mpvErr)
            throw vlcErr
        }
    }

    /**
     * mpv wasn't created because ExoPlayer plays (CosmiStream TV): create it now that a file has to fall back to it.
     * When libmpv can't start, later loads go to libVLC (loadNow's `mpv == null` branch).
     */
    private fun ensureDeferredMpv() {
        if (!mpvDeferred || mpv != null || released) return
        mpvDeferred = false
        mpv = runCatching { createMpv() }.onFailure { Log.w(TAG, "libmpv fallback failed to start: ${LogRedact.err(it)}") }.getOrNull()
        // What was set while there was no mpv yet.
        mpv?.let { m ->
            runCatching { m.setPropertyString("user-agent", streamUserAgent) }
            runCatching { m.setPropertyString("referrer", streamReferrer.orEmpty()) }
            applyHttpHeaders()
        }
    }

    // region control

    /** Opens [url] (replacing the current file), starting at [startMs]. Deferred until the surface exists. */
    /** The URL last given to [load] (its file name tells the subtitle search which release plays). */
    @Volatile
    var lastUrl: String? = null
        private set

    fun load(url: String, startMs: Long = 0L) {
        if (released) return
        lastUrl = url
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
        // ExoPlayer reads them (with the stream options) at its next load.
        allHeaders = headers.filter { it.isNotBlank() && '\n' !in it && '\r' !in it }
        applyHttpHeaders()
    }

    /** A sign-in is never given to mpv itself, which would send it to every host: [loadNow] relays such streams. */
    private fun applyHttpHeaders() {
        val signIn = allHeaders.any { isSignInHeader(it.substringBefore(':')) }
        runCatching { mpv?.setPropertyString("http-header-fields", if (signIn) "" else httpHeaders.joinToString(",")) }
    }

    /** [url] as mpv / libVLC should open it. */
    private fun through(url: String): String = relay?.wrap(url) ?: url

    /** Sends [url] through the relay when its headers need it; [vlcEngine] sends no extra headers of its own. */
    private fun relayFor(url: String, vlcEngine: Boolean) {
        if (relay != null) return
        // mpv's header list can't hold a value with a comma.
        val lost = if (vlcEngine) allHeaders.isNotEmpty() else httpHeaders.size < allHeaders.size
        if (SignInRelay.needed(url, allHeaders, anyHeader = lost)) relay = SignInRelay.start(url, allHeaders)
    }

    private fun stopRelay() {
        relay?.stop()
        relay = null
    }

    /** External subtitles added each time a file finishes loading. */
    fun setExternalSubtitles(subs: List<ExternalSub>) {
        externalSubs = subs
        vlc?.setExternalSubtitles(subs.map { it.copy(url = through(it.url)) })
        exo?.setExternalSubtitles(subs)
    }

    // region per-stream options (official sources: YouTube DASH audio, IPTV User-Agent / Referer)

    /**
     * Options for the files loaded from now on: [userAgent] / [referrer] (null = the app defaults) and external audio
     * files played alongside the video (YouTube's separate DASH audio). Commas in values are fine here (unlike
     * [setHttpHeaders]): each value is set as a single list item.
     */
    fun setStreamOptions(userAgent: String?, referrer: String?, audioFiles: List<String>, contentType: String? = null) {
        if (released) return
        streamContentType = contentType
        streamUserAgent = userAgent ?: USER_AGENT
        streamReferrer = referrer
        streamAudioFiles = audioFiles
        mpv?.let { m ->
            runCatching { m.setPropertyString("user-agent", streamUserAgent) }
            runCatching { m.setPropertyString("referrer", referrer.orEmpty()) }
            runCatching { m.command(arrayOf("change-list", "audio-files", "clr", "")) }
            for (a in audioFiles) runCatching { m.command(arrayOf("change-list", "audio-files", "append", a)) }
        }
    }

    /**
     * Before another stream goes to this running player (a Live TV channel change): what belonged to the previous one
     * goes (headers, side files, chosen tracks, delays, speed); how the viewer likes the picture stays.
     */
    fun resetForNewStream() {
        if (released) return
        pendingUrl = null
        setExternalSubtitles(emptyList())
        setStreamOptions(null, null, emptyList())
        setHttpHeaders(emptyList())
        speed = 1.0
        subDelayMs = 0L
        audioDelayMs = 0L
        if (!usingVlc && !usingExo) mpv?.let { m ->
            runCatching { m.setPropertyString("aid", "auto") }
            runCatching { m.setPropertyString("sid", "auto") }
            runCatching { m.setPropertyString("vid", if (videoEnabled) "auto" else "no") }
        }
    }

    /** Video decoding on / off for the current and later files (audio-only / background playback). */
    fun setVideoEnabled(enabled: Boolean) {
        if (released || audioOnly) return
        videoEnabled = enabled
        if (usingExo) {
            exo?.setVideoEnabled(enabled)
        } else if (usingVlc) {
            vlc?.setVideoEnabled(enabled)
        } else {
            runCatching { mpv?.setPropertyString("vid", if (enabled) "auto" else "no") }
        }
    }

    // endregion

    private fun loadNow(url: String, startMs: Long) {
        if (url != lastLoadedUrl && !usingVlc && !usingExo) {
            // Another file: nothing of the previous one is reported while it opens.
            positionMs = startMs.coerceAtLeast(0L)
            durationMs = 0L
            bufferedToMs = 0L
            cachePercent = 0
            tracks = emptyList()
            chapters = emptyList()
            hasCoverArt = false
        }
        lastLoadedUrl = url
        lastLoadStartMs = startMs
        vlcTriedForLoad = false
        if (usingExo) {
            val e = exo
            // fdclose:// descriptors (local documents) are mpv's own scheme: those files go to mpv.
            if (e != null && !url.startsWith("fdclose://")) {
                e.setExternalSubtitles(externalSubs)
                e.setVideoEnabled(videoEnabled)
                e.fit = fit
                if (surfaceAttached) e.attachSurface()
                // All of them: ExoPlayer has no trouble with commas.
                e.load(url, startMs, streamUserAgent, streamReferrer, allHeaders, streamAudioFiles, streamContentType)
                syncFromExo()
                return
            }
            leaveExo()
        }
        val relayed = relay != null
        stopRelay()
        relayFor(url, vlcEngine = usingVlc || mpv == null)
        val address = through(url)
        val audio = streamAudioFiles.map(::through)
        if (relayed || relay != null || audio.isNotEmpty()) mpv?.let { m ->
            runCatching { m.command(arrayOf("change-list", "audio-files", "clr", "")) }
            for (a in audio) runCatching { m.command(arrayOf("change-list", "audio-files", "append", a)) }
        }
        if (mpv != null && !mpvCaReady && address.startsWith("https://", ignoreCase = true)) {
            // mpv has no CA bundle (it would fail verification): play https through libVLC instead.
            val v = vlc
            if (usingVlc && v != null) {
                vlcTriedForLoad = true
                v.load(address, startMs, streamUserAgent, streamReferrer, audio)
                syncFromVlc()
                return
            }
            if (switchToVlc(url, startMs, "no CA bundle for TLS verification")) return
        }
        if (mpv != null) {
            if (usingVlc) switchBackToMpv()
            val m = mpv!!
            loadsIssued++
            eofReached = false
            fileLoaded = false
            fileActive = true
            clearObserved()
            m.setPropertyString("start", if (startMs > 0L) String.format(Locale.US, "%.3f", startMs / 1000.0) else "none")
            m.setPropertyBoolean("pause", false)
            m.command(arrayOf("loadfile", address, "replace"))
        } else {
            val backend = ensureVlc()
            usingVlc = true
            vlcTriedForLoad = true
            backend.setExternalSubtitles(externalSubs.map { it.copy(url = through(it.url)) })
            backend.setVideoEnabled(videoEnabled)
            backend.fit = fit
            if (surfaceAttached && !audioOnly) backend.attachSurface(surfaceWidth, surfaceHeight)
            backend.load(address, startMs, streamUserAgent, streamReferrer, audio)
            syncFromVlc()
        }
    }

    /** Stops the current file (shows black); not an error. */
    fun stop() {
        if (released) return
        pendingUrl = null
        lastLoadedUrl = null
        stoppedLoad = loadsIssued
        stopRelay()
        if (usingExo) {
            exo?.stop()
        } else if (usingVlc) {
            vlc?.stop()
        } else {
            mpv?.command(arrayOf("stop"))
        }
        fileLoaded = false
        positionMs = 0L
        durationMs = 0L
        bufferedToMs = 0L
        tracks = emptyList()
        chapters = emptyList()
    }

    fun play() {
        if (released) return
        if (usingExo) {
            exo?.play()
            syncFromExo()
            return
        }
        if (usingVlc) {
            vlc?.play()
            syncFromVlc()
            return
        }
        // At the end (keep-open) "play" means start over.
        if (eofReached) seekTo(0L)
        mpv?.setPropertyBoolean("pause", false)
    }

    fun pause() {
        if (released) return
        if (usingExo) {
            exo?.pause()
            syncFromExo()
            return
        }
        if (usingVlc) {
            vlc?.pause()
            syncFromVlc()
            return
        }
        mpv?.setPropertyBoolean("pause", true)
    }

    fun togglePause() = if (paused || eofReached) play() else pause()

    fun seekTo(ms: Long) {
        if (released || !fileLoaded) return
        if (usingExo) {
            exo?.seekTo(ms)
            syncFromExo()
            return
        }
        if (usingVlc) {
            vlc?.seekTo(ms)
            syncFromVlc()
            return
        }
        val target = if (durationMs > 0L) ms.coerceIn(0L, durationMs) else ms.coerceAtLeast(0L)
        positionMs = target
        obsTime = target / 1000.0
        mpv?.command(arrayOf("seek", String.format(Locale.US, "%.3f", target / 1000.0), "absolute"))
    }

    fun seekBy(deltaMs: Long) {
        if (released || !fileLoaded) return
        if (usingExo) {
            exo?.seekTo((positionMs + deltaMs).coerceAtLeast(0L))
            syncFromExo()
            return
        }
        if (usingVlc) {
            vlc?.seekTo((positionMs + deltaMs).coerceAtLeast(0L))
            syncFromVlc()
            return
        }
        if (durationMs <= 0L) {
            // Live TV timeshift: seek relatively inside mpv's demuxer cache buffer.
            mpv?.command(arrayOf("seek", String.format(Locale.US, "%.3f", deltaMs / 1000.0), "relative"))
            return
        }
        seekTo(positionMs + deltaMs)
    }

    /** Jumps back to the live edge of a timeshifted live stream and resumes playback. */
    fun jumpToLive() {
        if (released || !fileLoaded) return
        if (usingExo) {
            exo?.jumpToLive()
            syncFromExo()
            return
        }
        if (usingVlc) {
            vlc?.play()
            syncFromVlc()
            return
        }
        val behindMs = (bufferedToMs - positionMs).coerceAtLeast(0L)
        if (behindMs > 1_000L) {
            mpv?.command(arrayOf("seek", String.format(Locale.US, "%.3f", (behindMs - 500L) / 1000.0), "relative"))
        } else {
            mpv?.command(arrayOf("seek", "100", "absolute-percent"))
        }
        mpv?.setPropertyBoolean("pause", false)
    }

    /** [type] "video" / "audio" / "sub"; null id turns the track type off. */
    fun selectTrack(type: String, id: Int?) {
        if (released) return
        if (usingExo) {
            // ExoPlayer applies it asynchronously; onTracksChanged reports the new selection.
            exo?.selectTrack(type, id)
            return
        }
        if (usingVlc) {
            vlc?.selectTrack(type, id)
            return
        }
        val prop = when (type) {
            "video" -> "vid"
            "audio" -> "aid"
            else -> "sid"
        }
        mpv?.setPropertyString(prop, id?.toString() ?: "no")
        readTracks()
        listener.onTracksChanged()
    }

    var speed: Double
        get() = when {
            released -> 1.0
            usingExo -> exo?.speed ?: 1.0
            usingVlc -> vlc?.speed ?: 1.0
            else -> mpv?.getPropertyDouble("speed") ?: 1.0
        }
        set(value) {
            if (released) return
            if (usingExo) {
                exo?.speed = value
                return
            }
            if (usingVlc) {
                vlc?.speed = value
            } else {
                applySpdif(value)
                mpv?.setPropertyDouble("speed", value)
            }
        }

    /** What mpv may bitstream on this output ([AudioOutput.deviceSpdif]); empty when passthrough is off. */
    private var spdif = ""

    /** A bitstream can't be sped up: decode to PCM while the speed isn't 1×. */
    private fun applySpdif(speed: Double) {
        val m = mpv ?: return
        if (spdif.isEmpty()) return
        val want = if (speed == 1.0) spdif else ""
        if (m.getPropertyString("audio-spdif").orEmpty() == want) return
        m.setPropertyString("audio-spdif", want)
        // The decoder is chosen when a track is selected: select it again.
        val aid = m.getPropertyString("aid")
        if (fileLoaded && aid != null && aid != "no") {
            m.setPropertyString("aid", "no")
            m.setPropertyString("aid", aid)
        }
    }

    /** The lift last asked for, set again when another engine takes over. */
    private var subtitleLift = 0f

    /**
     * Subtitles above the player controls while they show: [fraction] is how much of the video's height the
     * controls cover at the bottom (0 when hidden). mpv: its bottom margin (22 of 720 lines by default); ExoPlayer:
     * its subtitle view's bottom padding. libVLC can't move subtitles while playing.
     */
    fun setSubtitleLift(fraction: Float) {
        if (released) return
        subtitleLift = fraction.coerceIn(0f, 0.4f)
        when {
            usingExo -> exo?.setSubtitleLift(subtitleLift)
            usingVlc -> {}
            else -> runCatching { mpv?.setPropertyString("sub-margin-y", (22 + subtitleLift * 720).toInt().toString()) }
        }
    }

    var subDelayMs: Long
        get() = when {
            released -> 0L
            usingExo -> 0L // ExoPlayer has no subtitle delay
            usingVlc -> vlc?.subDelayMs ?: 0L
            else -> ((mpv?.getPropertyDouble("sub-delay") ?: 0.0) * 1000).toLong()
        }
        set(value) {
            if (released) return
            if (usingExo) return
            if (usingVlc) vlc?.subDelayMs = value else mpv?.setPropertyDouble("sub-delay", value / 1000.0)
        }

    var audioDelayMs: Long
        get() = when {
            released -> 0L
            usingExo -> 0L // ExoPlayer has no audio delay
            usingVlc -> vlc?.audioDelayMs ?: 0L
            else -> ((mpv?.getPropertyDouble("audio-delay") ?: 0.0) * 1000).toLong()
        }
        set(value) {
            if (released) return
            if (usingExo) return
            if (usingVlc) vlc?.audioDelayMs = value else mpv?.setPropertyDouble("audio-delay", value / 1000.0)
        }

    enum class Fit(val label: String) { FIT("Fit"), ZOOM("Zoom / crop"), STRETCH("Stretch") }

    var fit: Fit = Fit.FIT
        set(value) {
            field = value
            if (released) return
            if (usingExo) {
                exo?.fit = value
                return
            }
            if (usingVlc) {
                vlc?.fit = value
                return
            }
            val m = mpv ?: return
            when (value) {
                Fit.FIT -> {
                    m.setPropertyDouble("panscan", 0.0)
                    resetAspect()
                }
                Fit.ZOOM -> {
                    resetAspect()
                    m.setPropertyDouble("panscan", 1.0)
                }
                Fit.STRETCH -> {
                    m.setPropertyDouble("panscan", 0.0)
                    val w = view.width
                    val h = view.height
                    if (w > 0 && h > 0) m.setPropertyString("video-aspect-override", String.format(Locale.US, "%.4f", w.toDouble() / h))
                }
            }
        }

    private fun resetAspect() {
        val m = mpv ?: return
        // "no" on current mpv, "-1" on older builds; the unsupported spelling is rejected without effect.
        m.setPropertyString("video-aspect-override", "-1")
        m.setPropertyString("video-aspect-override", "no")
    }

    /** Refreshes position / duration / cache / buffering. Cheap enough for a 2–4 Hz UI tick. */
    fun poll() {
        if (released) {
            buffering = false
            return
        }
        if (usingExo) {
            exo?.poll()
            syncFromExo()
            return
        }
        if (usingVlc) {
            vlc?.poll()
            syncFromVlc()
            return
        }
        if (!fileLoaded) {
            buffering = fileActive
            return
        }
        val m = mpv ?: return
        val time = obsTime
        if (time >= 0.0) positionMs = (time * 1000).toLong()
        durationMs = if (obsDuration > 0.0) (obsDuration * 1000).toLong() else 0L
        bufferedToMs = if (obsCacheTime >= 0.0) (obsCacheTime * 1000).toLong() else 0L
        cachePercent = obsCachePercent
        buffering = obsPausedForCache || obsSeeking || (obsCoreIdle && !paused && !eofReached)
    }

    // endregion

    // region tracks & chapters

    /** At once, on the main thread: after a choice the user made. */
    private fun readTracks() {
        if (released || usingVlc || usingExo) return
        applyTracks(fetchTracks(mpv ?: return))
    }

    private fun applyTracks(read: Pair<List<Track>, Boolean>) {
        tracks = read.first
        hasCoverArt = read.second
    }

    /** The tracks, and whether the file has cover art. */
    private fun fetchTracks(m: MPVLib): Pair<List<Track>, Boolean> {
        val count = m.getPropertyInt("track-list/count") ?: 0
        val list = ArrayList<Track>(count)
        var cover = false
        for (i in 0 until count) {
            val p = "track-list/$i/"
            val type = m.getPropertyString(p + "type") ?: continue
            val id = m.getPropertyInt(p + "id") ?: continue
            // Embedded cover art shows up as a video track; it isn't something to pick.
            if (type == "video" && m.getPropertyBoolean(p + "albumart") == true) { cover = true; continue }
            list += Track(
                type = type,
                id = id,
                lang = m.getPropertyString(p + "lang")?.takeIf { it.isNotBlank() },
                title = m.getPropertyString(p + "title")?.takeIf { it.isNotBlank() },
                codec = m.getPropertyString(p + "codec").let { codec ->
                    if (type != "audio") codec
                    else AudioOutput.codecName(codec, m.getPropertyString(p + "codec-profile"), m.getPropertyString(p + "title"))
                },
                selected = m.getPropertyBoolean(p + "selected") ?: false,
                isDefault = m.getPropertyBoolean(p + "default") ?: false,
                forced = m.getPropertyBoolean(p + "forced") ?: false,
                external = m.getPropertyBoolean(p + "external") ?: false,
                width = if (type == "video") m.getPropertyInt(p + "demux-w") else null,
                height = if (type == "video") m.getPropertyInt(p + "demux-h") else null,
                channels = if (type == "audio") m.getPropertyInt(p + "demux-channel-count") else null,
                sampleRate = if (type == "audio") m.getPropertyInt(p + "demux-samplerate") else null,
                fps = if (type == "video") m.getPropertyDouble(p + "demux-fps") else null,
                dolbyVision = if (type != "video") null
                    else m.getPropertyInt(p + "dolby-vision-profile")?.let { it to (m.getPropertyInt(p + "dolby-vision-level") ?: 0) },
                profile = if (type == "video") m.getPropertyString(p + "codec-profile")?.takeIf { it.isNotBlank() } else null
            )
        }
        return list to cover
    }

    private fun fetchChapters(m: MPVLib): List<MediaChapter> {
        val count = m.getPropertyInt("chapter-list/count") ?: 0
        val dur = ((m.getPropertyDouble("duration") ?: 0.0) * 1000).toLong()
        val starts = (0 until count).map { i ->
            Triple(i, m.getPropertyString("chapter-list/$i/title").orEmpty(),
                ((m.getPropertyDouble("chapter-list/$i/time") ?: 0.0) * 1000).toLong())
        }.sortedBy { it.third }
        return starts.mapIndexedNotNull { idx, (_, title, start) ->
            val end = starts.getOrNull(idx + 1)?.third ?: dur
            if (end > start) MediaChapter(title, start, end) else null
        }
    }

    // endregion

    // region surface

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (released) return
        surfaceAttached = true
        if (usingExo) {
            exo?.attachSurface()
        } else if (usingVlc) {
            vlc?.attachSurface(surfaceWidth, surfaceHeight)
        } else {
            mpv?.let { m ->
                m.attachSurface(holder.surface)
                m.setOptionString("force-window", "yes")
            }
        }
        val url = pendingUrl
        if (url != null) {
            pendingUrl = null
            loadNow(url, pendingStartMs)
        } else if (!usingVlc && !usingExo) {
            mpv?.setPropertyString("vo", VO)
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (released) return
        surfaceWidth = width
        surfaceHeight = height
        if (usingExo) {
            exo?.updateSurfaceSize()
        } else if (usingVlc) {
            vlc?.updateSurfaceSize(width, height)
        } else {
            mpv?.setPropertyString("android-surface-size", "${width}x$height")
            if (fit == Fit.STRETCH) fit = Fit.STRETCH
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (released || !surfaceAttached) return
        if (usingExo) {
            exo?.detachSurface()
        } else if (usingVlc) {
            vlc?.detachSurface()
        } else {
            // Must finish before returning: the Surface is invalid afterwards.
            mpv?.let { m ->
                m.setPropertyString("vo", "null")
                m.setOptionString("force-window", "no")
                m.detachSurface()
            }
        }
        surfaceAttached = false
    }

    // endregion

    /**
     * Destroys the active player backends. Idempotent. The surface is detached right away; mpv's own (blocking)
     * teardown runs on [reaper], so leaving the player or the app doesn't freeze the UI.
     */
    fun release() {
        if (released) return
        released = true
        stopRelay()
        main.removeCallbacksAndMessages(null)
        view.holder.removeCallback(this)
        exo?.release()
        exo = null
        vlc?.release()
        vlc = null
        mpv?.let { m ->
            runCatching { m.removeObserver(observer) }
            runCatching { m.removeLogObserver(logObserver) }
            runCatching {
                if (surfaceAttached && !usingVlc && !usingExo) {
                    m.setPropertyString("vo", "null")
                    m.detachSurface()
                }
            }
            // mpv_terminate_destroy waits for the demuxer / network / decoder threads (seconds on a slow box with a
            // stalled HTTP read): the surface is already detached, so let it finish off the main thread.
            // After a read still going on in the background; "stop" ends a subtitle download it may be waiting for.
            if (openingSerial == loadSerial) runCatching { m.command(arrayOf("stop")) }
            background.execute { destroyMpvAsync(m) }
        }
        background.shutdown()
        mpv = null
        surfaceAttached = false
    }

    private inline fun onMain(crossinline block: () -> Unit) {
        main.post { if (!released) block() }
    }

    companion object {
        private const val TAG = "CosmiStreamMpv"

        /** One thread, so instances are torn down in order and never pile up native threads in parallel. */
        private val reaper = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "cosmistream-mpv-reaper").apply { isDaemon = true }
        }

        private fun destroyMpvAsync(m: MPVLib) {
            try {
                reaper.execute { runCatching { m.destroy() } }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                runCatching { m.destroy() }
            }
        }
        private const val VO = "gpu"
        private val USER_AGENT: String get() = "CosmiStream-Android/" + BuildConfig.VERSION_NAME
        private const val CA_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        private val HTTP_STATUS = Regex("""(?:HTTP error|Server returned|HTTP/\d(?:\.\d)?)\s+([45])(\d\d|XX)""", RegexOption.IGNORE_CASE)

        /** "HTTP error 401 Unauthorized" -> 401; "Server returned 5XX Server Error reply" -> 500; else null. */
        fun httpStatusIn(text: String): Int? {
            val m = HTTP_STATUS.find(text) ?: return null
            val tail = m.groupValues[2]
            return m.groupValues[1].toInt() * 100 + (if (tail.equals("XX", ignoreCase = true)) 0 else tail.toInt())
        }

        private fun Locale.isO3LanguageOrNull(): String? = runCatching { isO3Language }.getOrNull()?.takeIf { it.isNotBlank() }

        /** Country codes release groups use for languages. */
        private val TITLE_LANG_ALIASES = mapOf("cz" to "cs", "gr" to "el", "jp" to "ja", "kr" to "ko", "cn" to "zh",
            "dk" to "da", "se" to "sv", "br" to "pt", "ua" to "uk", "il" to "he")
        private val iso3Languages: Set<String> by lazy {
            Locale.getAvailableLocales().mapNotNull { runCatching { it.isO3Language }.getOrNull()?.takeIf { l -> l.isNotEmpty() } }.toSet()
        }

        /** A title's leading language code ("en", "cz", "eng") as an ISO code, or null. */
        internal fun titleLanguage(token: String): String? {
            val t = token.lowercase(Locale.ROOT)
            if (!t.all { it in 'a'..'z' }) return null
            val code = TITLE_LANG_ALIASES[t] ?: t
            if (code.length == 2) {
                @Suppress("DEPRECATION")
                val name = runCatching { Locale(code).getDisplayLanguage(Locale.ENGLISH) }.getOrNull()
                return code.takeIf { !name.isNullOrBlank() && !name.equals(code, ignoreCase = true) }
            }
            return code.takeIf { it.length == 3 && it in iso3Languages }
        }

        /** ISO 639-2 bibliographic codes (MKV tags) -> terminology codes (Locale.isO3Language). */
        private val BIBLIOGRAPHIC = mapOf("cze" to "ces", "ger" to "deu", "fre" to "fra", "dut" to "nld", "chi" to "zho",
            "gre" to "ell", "rum" to "ron", "slo" to "slk", "per" to "fas", "arm" to "hye", "baq" to "eus", "ice" to "isl",
            "mac" to "mkd", "may" to "msa", "wel" to "cym", "alb" to "sqi", "bur" to "mya", "geo" to "kat", "tib" to "bod")

        private fun iso3(code: String): String {
            val c = code.lowercase(Locale.ROOT)
            BIBLIOGRAPHIC[c]?.let { return it }
            @Suppress("DEPRECATION")
            return if (c.length == 2) runCatching { Locale(c).isO3Language }.getOrDefault(c) else c
        }

        internal fun trackLabel(id: Int, lang: String?, title: String?, forced: Boolean): String {
            val tag = lang?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) }
            val t = title?.trim()?.takeIf { it.isNotEmpty() }
            val tokens = t?.split(Regex("[\\s._\\-]+"))?.filter { it.isNotEmpty() }.orEmpty()
            val fromTitle = tokens.firstOrNull()?.let { titleLanguage(it) }
            if (fromTitle == null) {
                val language = tag?.let { displayLanguage(it) }
                return when {
                    language != null && t != null && !t.equals(language, ignoreCase = true) -> "$language · $t"
                    language != null -> language
                    t != null -> t
                    else -> "Track $id"
                }
            }
            val rest = tokens.drop(1).filterNot { forced && it.equals("forced", ignoreCase = true) }
                .joinToString(" ") { w -> if (w.any { it.isUpperCase() }) w else w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
            val base = displayLanguage(fromTitle) + (if (rest.isNotEmpty()) " · $rest" else "")
            return if (tag != null && iso3(tag) != iso3(fromTitle)) "$base (tagged ${displayLanguage(tag)})" else base
        }

        /** One spelling per language ("en", "eng" and a title's "EN …" alike), or null when a track names none. */
        internal fun languageKey(lang: String?, title: String?): String? {
            val tag = lang?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) }
            val named = title?.trim()?.split(Regex("[\\s._\\-\\[\\]()]+"))?.firstOrNull { it.isNotEmpty() }?.let { titleLanguage(it) }
            val code = named ?: tag?.substringBefore('-') ?: return null
            return iso3(code)
        }

        fun displayLanguage(code: String): String {
            val c = code.trim()
            if (c.isEmpty() || c.equals("und", ignoreCase = true)) return "Unknown"
            @Suppress("DEPRECATION") // Locale(String) keeps ISO 639-2 codes ("eng") that forLanguageTag may not
            val name = runCatching { Locale(c).getDisplayLanguage(Locale.getDefault()) }.getOrNull()
            return if (name.isNullOrBlank() || name.equals(c, ignoreCase = true)) c.uppercase(Locale.ROOT)
            else name.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }

        /**
         * mpv's TLS stack doesn't read Android's certificate store, so export the system CAs (aliases
         * "system:…"; user-installed CAs are left out) to a PEM bundle once a week. Returns null when nothing
         * could be exported.
         */
        private val caLock = Any()

        @Volatile private var warmed = false

        /**
         * What the first player of a run would otherwise do on the main thread (0.5 to 1.3 s on a TV box): loading
         * libmpv, exporting the system's certificates and asking Android for its decoders. Called where a video is
         * likely to be opened next; does nothing after the first time.
         */
        fun warmUp(ctx: Context) {
            if (warmed) return
            warmed = true
            val app = ctx.applicationContext
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                for (mime in listOf("video/avc", "video/hevc", "video/x-vnd.on2.vp9", "video/av01", "audio/mp4a-latm", "audio/ac3", "audio/eac3")) {
                    runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.warmDecoderInfoCache(mime, false, false) }
                }
                caBundle(app)
                // Loads the native libraries; a device that can't falls back when the player opens.
                runCatching { Class.forName(MPVLib::class.java.name) }
            }, "player-warmup").start()
        }

        private fun caBundle(ctx: Context): File? = try {
            synchronized(caLock) { exportCaBundle(ctx) }
        } catch (t: Throwable) {
            Log.w(TAG, "CA bundle export failed", t)
            null
        }

        private fun exportCaBundle(ctx: Context): File? {
            // New file name: older builds also exported user-added CAs into mpv/cacert.pem.
            File(ctx.filesDir, "mpv/cacert.pem").takeIf { it.exists() }?.delete()
            val out = File(ctx.filesDir, "mpv/cacert-system.pem")
            if (out.isFile && out.length() > 0 && System.currentTimeMillis() - out.lastModified() < CA_MAX_AGE_MS) return out
            val ks = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            val sb = StringBuilder()
            for (alias in ks.aliases()) {
                if (!alias.startsWith("system:")) continue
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
