package app.cosmistream.android

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.SubtitleView
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * AndroidX Media3 ExoPlayer backend used by [MpvPlayer] for Dolby Vision / HDR10+ streams (the engine Just Player
 * uses). Video goes straight from the device's MediaCodec decoders to the [SurfaceView]: a `video/dolby-vision`
 * decoder when the device has one, otherwise the HEVC / AVC / AV1 base layer (HDR10) — ExoPlayer picks that itself.
 *
 * Unlike mpv / libVLC, MediaCodec scales the picture to the whole surface, so fit / zoom is done by resizing the
 * SurfaceView inside its parent; subtitles are drawn by a Media3 [SubtitleView] placed right above it.
 *
 * Threading: created, controlled and released on the main thread (ExoPlayer's application looper is the main
 * looper, so every [Player.Listener] callback arrives there too).
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class ExoBackend(
    context: Context,
    private val view: SurfaceView,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onFileLoaded()
        fun onStateChanged()
        fun onTracksChanged()
        /**
         * Playback failed for good here, [httpStatus] 0 when not an HTTP error. [otherEngine]: the file (or a track of
         * it) is something ExoPlayer can't play; false for network and server trouble that outlasted the retries.
         */
        fun onError(message: String, httpStatus: Int, otherEngine: Boolean)
    }

    var positionMs = 0L; private set
    var durationMs = 0L; private set
    var bufferedToMs = 0L; private set
    var cachePercent = 0; private set
    var paused = false; private set
    var buffering = false; private set
    var eofReached = false; private set
    var fileLoaded = false; private set
    var tracks: List<MpvPlayer.Track> = emptyList(); private set

    /** A side-loaded subtitle: the file's external subtitles plus ones added later (online / picked files). */
    private class SideSub(val url: String, val title: String?, val lang: String?, val key: Int?)

    private class TrackRef(val group: Tracks.Group, val index: Int)

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val trackSelector = DefaultTrackSelector(appContext)
    private val renderers = SplitPrefs.open(appContext).let {
        CosmiRenderersFactory(appContext, AudioOutput.passthrough(appContext, it), stereo = !AudioOutput.surround(it))
    }
    private val httpFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(30_000)
        .setReadTimeoutMs(60_000)
    /** Set while the loaded stream's headers carry a sign-in (see [SignedInDataSource]). */
    @Volatile private var signedIn: DataSource.Factory? = null
    private val mediaSourceFactory = DefaultMediaSourceFactory(
        DefaultDataSource.Factory(appContext, DataSource.Factory { (signedIn ?: httpFactory).createDataSource() }),
        // Only a bitstream cares which DTS it is; decoding handles both.
        DefaultExtractorsFactory().let { if (renderers.passthrough) DtsHd.Factory(it) else it })
    private val player: ExoPlayer
    private val subtitleView = SubtitleView(view.context)

    private var externalSubs: List<MpvPlayer.ExternalSub> = emptyList()
    private val sideSubs = ArrayList<SideSub>()
    /** "type:id" -> the Media3 track behind a facade track id. */
    private val refs = HashMap<String, TrackRef>()
    /** Selections asked for before their track exists (side-loaded subtitles added during a re-prepare). */
    private val pendingSelections = HashMap<String, Int>()
    private var currentUrl: String? = null
    private var currentAudioFiles: List<String> = emptyList()
    /** HLS / DASH when the add-on says so and the address doesn't. */
    private var currentMime: String? = null
    private var videoEnabled = true
    private var currentFit = MpvPlayer.Fit.FIT
    private var videoWidth = 0
    private var videoHeight = 0
    private var videoPixelRatio = 1f
    private var released = false
    private var activeLoad = false
    private var reprepareScheduled = false
    private var parentWithListener: View? = null
    private var everLoaded = false
    private var retries = 0
    private var lastErrorAt = 0L
    private val retry = Runnable { if (!released && activeLoad) player.prepare() }

    private val parentLayoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) view.post { applyFit() }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (released) return
            when (playbackState) {
                Player.STATE_BUFFERING -> buffering = true
                Player.STATE_READY -> {
                    buffering = false
                    eofReached = false
                    if (!fileLoaded && activeLoad) {
                        fileLoaded = true
                        everLoaded = true
                        refreshTimes()
                        readTracks(player.currentTracks)
                        callbacks.onFileLoaded()
                        callbacks.onTracksChanged()
                    }
                }
                Player.STATE_ENDED -> {
                    buffering = false
                    eofReached = true
                }
                else -> buffering = false
            }
            paused = !player.playWhenReady || eofReached
            refreshTimes()
            callbacks.onStateChanged()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (released) return
            paused = !playWhenReady || eofReached
            callbacks.onStateChanged()
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (released) return
            readTracks(tracks)
            applyPendingSelections()
            // A new file of the same size doesn't report a size change: its frame rate is checked here too.
            matchFrameRate()
            if (checkDecodable(tracks)) callbacks.onTracksChanged()
        }

        override fun onCues(cueGroup: CueGroup) {
            if (!released) subtitleView.setCues(cueGroup.cues)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (released) return
            videoWidth = videoSize.width
            videoHeight = videoSize.height
            videoPixelRatio = if (videoSize.pixelWidthHeightRatio > 0f) videoSize.pixelWidthHeightRatio else 1f
            applyFit()
            matchFrameRate()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (released || !activeLoad) return
            val status = httpStatusOf(error)
            val message = "ExoPlayer: ${error.errorCodeName}" + (error.message?.let { " ($it)" } ?: "")
            Log.w(TAG, LogRedact.text(message))
            // Errors a minute apart are separate blips, each with its own retries.
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastErrorAt > 60_000L) retries = 0
            lastErrorAt = now
            val action = ExoErrors.classify(error.errorCode, status, everLoaded, retries)
            when (action) {
                ExoErrors.Action.LIVE_EDGE -> {
                    retries++
                    buffering = true
                    player.seekToDefaultPosition()
                    player.prepare()
                    callbacks.onStateChanged()
                }
                ExoErrors.Action.RETRY -> {
                    buffering = true
                    main.removeCallbacks(retry)
                    main.postDelayed(retry, ExoErrors.delayMs(retries++))
                    callbacks.onStateChanged()
                }
                ExoErrors.Action.FAIL, ExoErrors.Action.FALLBACK -> {
                    activeLoad = false
                    fileLoaded = false
                    buffering = false
                    callbacks.onError(message, status, action == ExoErrors.Action.FALLBACK)
                }
            }
        }
    }

    init {
        val langs = preferredLanguages()
        val params = trackSelector.buildUponParameters()
        params.setTunnelingEnabled(false)
        // Settings → Subtitles → Preferred Audio Languages; empty keeps the default (device language, then English).
        val audioLangs = AudioLanguages.withTwoLetter(AudioLanguages.preferred(appContext))
        params.setPreferredAudioLanguages(*(if (audioLangs.isNotEmpty()) audioLangs.toTypedArray() else langs))
        // Settings → Subtitles → Preferred Languages; none set keeps the default (device language, then English).
        val subLangs = OnlineSubtitles.trackLanguages(appContext)
        params.setPreferredTextLanguages(*(if (subLangs.isNotEmpty()) subLangs.toTypedArray() else langs))
        trackSelector.setParameters(params)
        player = ExoPlayer.Builder(appContext, renderers)
            .setLoadControl(loadControl(appContext))
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLooper(Looper.getMainLooper())
            .build()
        player.addListener(listener)
        applySubtitleStyle()
    }

    /**
     * Settings → Audio & Subtitles → Appearance, like mpv's look; untouched settings keep the system caption style
     * (Accessibility → Captions).
     */
    /** How much of the video's height the player controls cover at the bottom (0 when hidden). */
    private var subtitleLift = 0f
    private var subtitleBasePadding = SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION

    /** Subtitles above the player controls while they show (a fraction of the video's height). */
    fun setSubtitleLift(fraction: Float) {
        subtitleLift = fraction.coerceIn(0f, 0.4f)
        subtitleView.setBottomPaddingFraction(subtitleBasePadding + subtitleLift)
    }

    private fun applySubtitleStyle() {
        val p = SplitPrefs.open(appContext)
        if (SubtitleStyle.isDefault(p)) {
            subtitleView.setUserDefaultStyle()
            subtitleView.setUserDefaultTextSize()
            subtitleBasePadding = SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
            subtitleView.setBottomPaddingFraction(subtitleBasePadding + subtitleLift)
            return
        }
        val box = SubtitleStyle.box(p)
        subtitleView.setStyle(androidx.media3.ui.CaptionStyleCompat(
            SubtitleStyle.color(p),
            if (box) android.graphics.Color.argb(0xA0, 0, 0, 0) else android.graphics.Color.TRANSPARENT,
            android.graphics.Color.TRANSPARENT,
            if (box) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            android.graphics.Color.BLACK,
            if (SubtitleStyle.bold(p)) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT,
        ))
        subtitleView.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * SubtitleStyle.scale(p))
        subtitleBasePadding = if (SubtitleStyle.raised(p)) 0.15f else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
        subtitleView.setBottomPaddingFraction(subtitleBasePadding + subtitleLift)
        // Styled cues (ASS / WebVTT classes) would otherwise override the chosen colour and size.
        subtitleView.setApplyEmbeddedStyles(false)
        subtitleView.setApplyEmbeddedFontSizes(false)
    }

    /** The decoded video is Dolby Vision. */
    val dolbyVision: Boolean get() = !released && player.videoFormat?.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION

    val videoMime: String? get() = if (released) null else player.videoFormat?.sampleMimeType

    /** The video is there, but neither the file nor the decoder says which colours it has. */
    val colorsUnknown: Boolean get() = !released && player.videoFormat?.let {
        val t = it.colorInfo?.colorTransfer
        t == null || t == androidx.media3.common.Format.NO_VALUE
    } == true

    /** "pq", "hlg" or "" (SDR / not known yet), as mpv names them. */
    val gamma: String get() = when (if (released) null else player.videoFormat?.colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "pq"
        C.COLOR_TRANSFER_HLG -> "hlg"
        else -> ""
    }

    /**
     * Settings → Video & HDR Pipeline → Match frame rate: the panel follows the selected video track (TvPicture).
     * Format.NO_VALUE (-1) and unknown rates leave the display as it is; the same rate again changes nothing.
     */
    private fun matchFrameRate() {
        val fps = player.videoFormat?.frameRate?.takeIf { it > 0f }
            ?: player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.let { g ->
                (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).frameRate }
            }?.takeIf { it > 0f }
            ?: return
        TvPicture.applyFrameRate(view.context, fps)
    }

    // region surface

    fun attachSurface() {
        if (released) return
        val parent = view.parent as? ViewGroup
        if (parent != null) {
            if (subtitleView.parent == null) {
                parent.addView(subtitleView, parent.indexOfChild(view) + 1,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            if (parentWithListener !== parent) {
                parentWithListener?.removeOnLayoutChangeListener(parentLayoutListener)
                parent.addOnLayoutChangeListener(parentLayoutListener)
                parentWithListener = parent
            }
        }
        val surface = view.holder.surface
        if (surface != null && surface.isValid) player.setVideoSurface(surface)
        applyFit()
    }

    fun updateSurfaceSize() {
        if (!released) applyFit()
    }

    /** Blocks until the decoders have let go of the surface (it is invalid once surfaceDestroyed returns). */
    fun detachSurface() {
        if (released) return
        runCatching { player.clearVideoSurface() }
    }

    // endregion

    fun setExternalSubtitles(subs: List<MpvPlayer.ExternalSub>) {
        externalSubs = subs
    }

    fun load(
        url: String,
        startMs: Long,
        userAgent: String,
        referrer: String?,
        headers: List<String>,
        audioFiles: List<String>,
        contentType: String? = null,
    ) {
        if (released) return
        main.removeCallbacks(retry)
        everLoaded = false
        retries = 0
        currentMime = contentType?.lowercase(Locale.ROOT)?.let {
            when {
                "mpegurl" in it -> MimeTypes.APPLICATION_M3U8
                "dash+xml" in it -> MimeTypes.APPLICATION_MPD
                else -> null
            }
        }
        activeLoad = true
        fileLoaded = false
        eofReached = false
        paused = false
        buffering = true
        positionMs = startMs.coerceAtLeast(0L)
        durationMs = 0L
        bufferedToMs = 0L
        cachePercent = 0
        tracks = emptyList()
        refs.clear()
        pendingSelections.clear()
        subtitleView.setCues(emptyList())
        sideSubs.clear()
        for (s in externalSubs) sideSubs += SideSub(s.url, s.title, s.lang, s.key)

        // A new file: forget the previous file's manual track choices.
        val params = trackSelector.buildUponParameters()
        params.clearOverrides()
        params.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        params.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !videoEnabled)
        trackSelector.setParameters(params)

        val props = HashMap<String, String>()
        for (line in headers) {
            val i = line.indexOf(':')
            if (i <= 0) continue
            val name = line.substring(0, i).trim()
            val value = line.substring(i + 1).trim()
            if (name.isNotEmpty() && '\n' !in value && '\r' !in value) props[name] = value
        }
        referrer?.replace("\r", "")?.replace("\n", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { props["Referer"] = it }
        val agent = userAgent.replace("\r", "").replace("\n", "").trim().ifEmpty { null }
        httpFactory.setDefaultRequestProperties(props)
        httpFactory.setUserAgent(agent)
        signedIn = if (props.keys.none(::isSignInHeader)) null else {
            val client = SignedInDataSource.client(url)
            DataSource.Factory { SignedInDataSource(client, props, agent) }
        }

        currentUrl = url
        currentAudioFiles = audioFiles.filter { it.isNotBlank() }
        player.setMediaSource(buildSource(), startMs.coerceAtLeast(0L))
        player.playWhenReady = true
        player.prepare()
    }

    private fun buildSource(): MediaSource {
        val subs = sideSubs.mapIndexed { i, s ->
            MediaItem.SubtitleConfiguration.Builder(toUri(s.url))
                .setMimeType(subtitleMime(s.url))
                .setLanguage(s.lang)
                .setLabel(s.title)
                .setId(SIDE_ID_PREFIX + i)
                .build()
        }
        val item = MediaItem.Builder()
            .setUri(toUri(currentUrl.orEmpty()))
            .setSubtitleConfigurations(subs)
            .setMimeType(currentMime)
            .build()
        val mainSource = mediaSourceFactory.createMediaSource(item)
        if (currentAudioFiles.isEmpty()) return mainSource
        // YouTube-style separate audio: played alongside the video.
        val sources = ArrayList<MediaSource>()
        sources += mainSource
        for (a in currentAudioFiles) sources += mediaSourceFactory.createMediaSource(MediaItem.fromUri(toUri(a)))
        return MergingMediaSource(*sources.toTypedArray())
    }

    fun stop() {
        if (released) return
        activeLoad = false
        reprepareScheduled = false
        main.removeCallbacks(retry)
        runCatching { player.stop() }
        fileLoaded = false
        buffering = false
        eofReached = false
        positionMs = 0L
        durationMs = 0L
        bufferedToMs = 0L
        tracks = emptyList()
        refs.clear()
        pendingSelections.clear()
        subtitleView.setCues(emptyList())
        currentUrl = null
    }

    fun play() {
        if (released) return
        if (eofReached || player.playbackState == Player.STATE_ENDED) {
            eofReached = false
            player.seekTo(0L)
        }
        player.playWhenReady = true
        paused = false
    }

    fun pause() {
        if (released) return
        player.playWhenReady = false
        paused = true
    }

    fun seekTo(ms: Long) {
        if (released || !fileLoaded) return
        val target = if (durationMs > 0L) ms.coerceIn(0L, durationMs) else ms.coerceAtLeast(0L)
        positionMs = target
        eofReached = false
        player.seekTo(target)
    }

    /** Live streams: back to the live edge. */
    fun jumpToLive() {
        if (released || !fileLoaded) return
        eofReached = false
        player.seekToDefaultPosition()
        player.playWhenReady = true
        paused = false
    }

    // region tracks

    /** [type] "video" / "audio" / "sub"; null turns that track type off. */
    fun selectTrack(type: String, id: Int?) {
        if (released) return
        val trackType = trackTypeOf(type)
        val params = trackSelector.buildUponParameters()
        if (id == null) {
            pendingSelections.remove(type)
            params.setTrackTypeDisabled(trackType, true)
        } else {
            params.setTrackTypeDisabled(trackType, trackType == C.TRACK_TYPE_VIDEO && !videoEnabled)
            val ref = refs["$type:$id"]
            if (ref != null) {
                pendingSelections.remove(type)
                params.setOverrideForType(TrackSelectionOverride(ref.group.mediaTrackGroup, ref.index))
            } else {
                pendingSelections[type] = id
            }
        }
        trackSelector.setParameters(params)
    }

    fun setVideoEnabled(enabled: Boolean) {
        if (released) return
        videoEnabled = enabled
        val params = trackSelector.buildUponParameters()
        params.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
        trackSelector.setParameters(params)
    }

    private fun applyPendingSelections() {
        if (pendingSelections.isEmpty()) return
        val ready = pendingSelections.entries.filter { refs.containsKey("${it.key}:${it.value}") }
        if (ready.isEmpty()) return
        val params = trackSelector.buildUponParameters()
        for ((type, id) in ready) {
            val ref = refs["$type:$id"] ?: continue
            params.setTrackTypeDisabled(trackTypeOf(type), false)
            params.setOverrideForType(TrackSelectionOverride(ref.group.mediaTrackGroup, ref.index))
            pendingSelections.remove(type)
        }
        trackSelector.setParameters(params)
    }

    /**
     * False (and reports an error, so the facade falls back to mpv) when the file has video or audio that no decoder
     * on this device can play, e.g. Dolby Vision profile 7 without a DV decoder, or TrueHD / DTS on most phones.
     */
    private fun checkDecodable(t: Tracks): Boolean {
        if (!activeLoad || t.isEmpty) return true
        val badVideo = videoEnabled && t.containsType(C.TRACK_TYPE_VIDEO) &&
            !t.isTypeSupported(C.TRACK_TYPE_VIDEO, /* allowExceedsCapabilities= */ true)
        val badAudio = t.containsType(C.TRACK_TYPE_AUDIO) &&
            !t.isTypeSupported(C.TRACK_TYPE_AUDIO, /* allowExceedsCapabilities= */ true)
        if (!badVideo && !badAudio) return true
        activeLoad = false
        val what = if (badVideo) "video" else "audio"
        Log.w(TAG, "No decoder on this device for the $what track")
        callbacks.onError("ExoPlayer: no decoder for this $what format", 0, true)
        return false
    }

    private fun readTracks(t: Tracks) {
        val list = ArrayList<MpvPlayer.Track>()
        refs.clear()
        val counters = HashMap<String, Int>()
        for (g in t.groups) {
            val type = when (g.type) {
                C.TRACK_TYPE_VIDEO -> "video"
                C.TRACK_TYPE_AUDIO -> "audio"
                C.TRACK_TYPE_TEXT -> "sub"
                else -> null
            } ?: continue
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val side = sideIndexOf(f.id)
                val id = if (side != null) SIDE_ID_BASE + side else {
                    val n = (counters[type] ?: 0) + 1
                    counters[type] = n
                    n
                }
                refs["$type:$id"] = TrackRef(g, i)
                list += MpvPlayer.Track(
                    type = type,
                    id = id,
                    lang = f.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED },
                    title = f.label?.takeIf { it.isNotBlank() },
                    codec = if (type == "audio") AudioOutput.codecName(codecName(f), f.codecs, f.label) else codecName(f),
                    selected = g.isTrackSelected(i),
                    isDefault = (f.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
                    forced = (f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0,
                    external = side != null,
                    width = if (type == "video" && f.width > 0) f.width else null,
                    height = if (type == "video" && f.height > 0) f.height else null,
                    channels = if (type == "audio" && f.channelCount > 0) f.channelCount else null,
                    sampleRate = if (type == "audio" && f.sampleRate > 0) f.sampleRate else null,
                    fps = if (type == "video" && f.frameRate > 0f) f.frameRate.toDouble() else null,
                )
            }
        }
        tracks = list
    }

    /** Side-loaded subtitle index from a (merged) format id such as "1:csext0" / "0:1:csext2". */
    private fun sideIndexOf(formatId: String?): Int? =
        formatId?.let { SIDE_ID_REGEX.find(it) }?.groupValues?.get(1)?.toIntOrNull()

    fun externalSubKey(trackId: Int): Int? =
        if (trackId >= SIDE_ID_BASE) sideSubs.getOrNull(trackId - SIDE_ID_BASE)?.key else null

    fun externalSubTrack(key: Int): Int? {
        val i = sideSubs.indexOfFirst { it.key == key }
        return if (i >= 0) SIDE_ID_BASE + i else null
    }

    /**
     * Adds a subtitle file ([url]: path / http(s)) to the current file; returns its track id (the track appears once
     * the player has re-prepared at the current position), or null when it can't be added. `fdclose://` descriptors
     * can't be read by ExoPlayer: they are closed and null is returned so the caller copies the file instead.
     */
    fun addSubtitleFile(url: String, title: String?, lang: String?, select: Boolean): Int? {
        if (released || !fileLoaded) return null
        if (url.startsWith("fdclose://")) {
            url.removePrefix("fdclose://").toIntOrNull()?.let { fd -> runCatching { ParcelFileDescriptor.adoptFd(fd).close() } }
            return null
        }
        val existing = sideSubs.indexOfFirst { it.url == url }
        val index = if (existing >= 0) existing else {
            sideSubs += SideSub(url, title, lang, null)
            scheduleReprepare()
            sideSubs.lastIndex
        }
        val id = SIDE_ID_BASE + index
        if (select) selectTrack("sub", id)
        return id
    }

    /** Side-loaded subtitles are part of the media source: rebuild it once (several adds coalesce) where we are. */
    private fun scheduleReprepare() {
        if (reprepareScheduled) return
        reprepareScheduled = true
        main.post {
            if (!reprepareScheduled) return@post
            reprepareScheduled = false
            if (released || !fileLoaded || currentUrl == null) return@post
            val pos = player.currentPosition.coerceAtLeast(0L)
            player.setMediaSource(buildSource(), pos)
            player.prepare()
        }
    }

    // endregion

    var speed: Double
        get() = if (released) 1.0 else player.playbackParameters.speed.toDouble()
        set(value) {
            if (released || value <= 0.0) return
            player.setPlaybackSpeed(value.toFloat())
            val sink = renderers.bitstream ?: return
            val pcmOnly = value != 1.0
            if (sink.pcmOnly == pcmOnly) return
            sink.pcmOnly = pcmOnly
            // Renderers ask the sink again only when they are set up anew: restart where we are, if it matters.
            if (activeLoad && player.audioFormat?.sampleMimeType in BITSTREAM_MIMES) {
                player.stop()
                player.prepare()
            }
        }

    var fit: MpvPlayer.Fit
        get() = currentFit
        set(value) {
            currentFit = value
            applyFit()
        }

    /** Sizes the SurfaceView inside its parent for [currentFit] (MediaCodec stretches to the surface otherwise). */
    private fun applyFit() {
        if (released) return
        val lp = view.layoutParams ?: return
        val parent = view.parent as? View
        val pw = parent?.width ?: 0
        val ph = parent?.height ?: 0
        var w = ViewGroup.LayoutParams.MATCH_PARENT
        var h = ViewGroup.LayoutParams.MATCH_PARENT
        if (pw > 0 && ph > 0 && videoWidth > 0 && videoHeight > 0 && currentFit != MpvPlayer.Fit.STRETCH) {
            val videoAspect = videoWidth * videoPixelRatio / videoHeight
            val parentAspect = pw.toFloat() / ph
            // FIT: the video's wider side touches the parent; ZOOM: the other side does (the rest is cropped).
            val matchWidth = (currentFit == MpvPlayer.Fit.FIT) == (videoAspect > parentAspect)
            if (matchWidth) {
                w = pw
                h = (pw / videoAspect).roundToInt().coerceAtLeast(1)
            } else {
                h = ph
                w = (ph * videoAspect).roundToInt().coerceAtLeast(1)
            }
        }
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            view.layoutParams = lp
        }
    }

    fun poll() {
        if (released) return
        if (!fileLoaded) {
            buffering = activeLoad
            return
        }
        refreshTimes()
        val state = player.playbackState
        // Idle while loaded: waiting to retry after a network error.
        buffering = state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && activeLoad)
        eofReached = state == Player.STATE_ENDED
        paused = !player.playWhenReady || eofReached
        cachePercent = if (buffering) ((bufferedToMs - positionMs).coerceAtLeast(0L) * 100 / 2_500L).toInt().coerceIn(0, 100) else 100
    }

    private fun refreshTimes() {
        positionMs = player.currentPosition.coerceAtLeast(0L)
        val d = player.duration
        durationMs = if (d == C.TIME_UNSET || d < 0L || player.isCurrentMediaItemLive) 0L else d
        bufferedToMs = player.bufferedPosition.coerceAtLeast(0L)
    }

    fun release() {
        if (released) return
        released = true
        activeLoad = false
        main.removeCallbacksAndMessages(null)
        runCatching { player.removeListener(listener) }
        runCatching { player.stop() }
        runCatching { player.clearVideoSurface() }
        runCatching { player.release() }
        TvPicture.restoreFrameRate(view.context)
        parentWithListener?.removeOnLayoutChangeListener(parentLayoutListener)
        parentWithListener = null
        (subtitleView.parent as? ViewGroup)?.removeView(subtitleView)
        // Give the SurfaceView back its full size for mpv / libVLC (they letterbox themselves).
        view.layoutParams?.let { lp ->
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                view.layoutParams = lp
            }
        }
    }

    companion object {
        private const val TAG = "CosmiStreamExo"
        /** Track ids of side-loaded subtitles: [SIDE_ID_BASE] + their index (stable across re-prepares). */
        private const val SIDE_ID_BASE = 10_000
        private val BITSTREAM_MIMES = setOf(
            MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_AC4, MimeTypes.AUDIO_DTS,
            MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_TRUEHD,
        )
        private const val SIDE_ID_PREFIX = "csext"
        private val SIDE_ID_REGEX = Regex("""(?:^|:)csext(\d+)$""")

        private fun trackTypeOf(type: String): Int = when (type) {
            "video" -> C.TRACK_TYPE_VIDEO
            "audio" -> C.TRACK_TYPE_AUDIO
            else -> C.TRACK_TYPE_TEXT
        }

        private fun toUri(s: String): Uri = if (s.startsWith("/")) Uri.fromFile(File(s)) else Uri.parse(s)

        private fun subtitleMime(url: String): String {
            val lower = url.lowercase(Locale.ROOT)
            val path = runCatching { Uri.parse(url).path }.getOrNull()?.lowercase(Locale.ROOT) ?: lower
            return when {
                path.endsWith(".vtt") || path.endsWith(".webvtt") || "fmt=vtt" in lower -> MimeTypes.TEXT_VTT
                path.endsWith(".ass") || path.endsWith(".ssa") -> MimeTypes.TEXT_SSA
                path.endsWith(".ttml") || path.endsWith(".dfxp") || path.endsWith(".xml") || "fmt=ttml" in lower -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.APPLICATION_SUBRIP
            }
        }

        private fun codecName(f: Format): String? {
            val mime = (if (f.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) f.codecs else f.sampleMimeType)
                ?: f.codecs ?: return null
            return when (mime) {
                MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
                MimeTypes.VIDEO_H265 -> "hevc"
                MimeTypes.VIDEO_H264 -> "h264"
                MimeTypes.VIDEO_AV1 -> "av1"
                MimeTypes.VIDEO_VP9 -> "vp9"
                MimeTypes.AUDIO_E_AC3_JOC -> "eac3 atmos"
                MimeTypes.AUDIO_E_AC3 -> "eac3"
                MimeTypes.AUDIO_AC3 -> "ac3"
                MimeTypes.AUDIO_TRUEHD -> "truehd"
                MimeTypes.AUDIO_DTS -> "dts"
                MimeTypes.AUDIO_DTS_HD -> "dts-hd"
                MimeTypes.AUDIO_DTS_EXPRESS -> "dts express"
                MimeTypes.AUDIO_DTS_X -> "dts:x"
                MimeTypes.AUDIO_AAC -> "aac"
                MimeTypes.AUDIO_OPUS -> "opus"
                MimeTypes.AUDIO_FLAC -> "flac"
                MimeTypes.APPLICATION_SUBRIP -> "subrip"
                MimeTypes.TEXT_SSA -> "ass"
                MimeTypes.TEXT_VTT -> "webvtt"
                MimeTypes.APPLICATION_PGS -> "pgs"
                MimeTypes.APPLICATION_TTML -> "ttml"
                else -> mime.substringAfter('/')
            }
        }

        /** HTTP status of a bad-response error (401, 403, 404, 5xx…), else 0. */
        private fun httpStatusOf(error: PlaybackException): Int {
            var c: Throwable? = error.cause
            var depth = 0
            while (c != null && depth < 6) {
                if (c is HttpDataSource.InvalidResponseCodeException) return c.responseCode
                c = c.cause
                depth++
            }
            return 0
        }

        /** Same audio / subtitle language preference as mpv's alang / slang. */
        private fun preferredLanguages(): Array<String> {
            val loc = Locale.getDefault()
            val iso3 = runCatching { loc.isO3Language }.getOrNull()?.takeIf { it.isNotBlank() }
            return listOfNotNull(loc.language.takeIf { it.isNotBlank() }, iso3, "en", "eng").distinct().toTypedArray()
        }
    }
}

/**
 * Buffer sized to the device's RAM. Media3's default lets video alone fill ~128 MB; on a 2 GB TV (Sony XH81, Allwinner
 * boxes) that pushes the launcher and other apps out of memory, so leaving the player or the app is slow. Like
 * SmartTube: 30 s ahead, playback starts after 2.5 s, and the byte budget is RAM / 18 (RAM / 24 up to 3 GB), 32–128 MB.
 */
private fun loadControl(ctx: android.content.Context): DefaultLoadControl {
    val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
    val totalRam = runCatching {
        android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }.totalMem
    }.getOrDefault(0L)
    // RAM / 18 like SmartTube, but RAM / 24 on 3 GB and less: a 2 GB TV (Sony XH81: MT5893, 2 GB) keeps ~75 MB, so the
    // launcher and the TV's own services stay in memory and going back stays quick.
    val divisor = if (totalRam in 1L..(3L shl 30)) 24 else 18
    // A slow box, or a 32-bit process (small address space, shared with decoders and images): 56 MB at most.
    val most = if (DeviceProfile.constrainedTv(ctx) || !android.os.Process.is64Bit()) 56L shl 20 else 128L shl 20
    val budget = (if (totalRam > 0L) (totalRam / divisor).coerceIn(32L shl 20, most) else minOf(64L shl 20, most)).toInt()
    return DefaultLoadControl.Builder()
        .setBufferDurationsMs(15_000, 30_000, 2_500, 5_000)
        .setTargetBufferBytes(budget)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
}
