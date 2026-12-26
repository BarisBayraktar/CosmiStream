package app.cosmistream.android

import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.feed.FeedInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/*
 * YouTube through NewPipeExtractor (GPLv3): search, trending, channels, playlists, subscription feeds and stream
 * resolution for the embedded mpv player. Pure JVM (no Android APIs) so it can be exercised by JVM tests.
 * Every call does blocking network IO: run it on a background executor.
 *
 * Only publicly listed, freely playable videos are resolved. Age-restricted / members-only / paid / region-blocked
 * videos are reported as unavailable — nothing tries to get around a login, paywall or geo restriction.
 */

/** HttpURLConnection-based [Downloader] for NewPipeExtractor. */
internal class NewPipeHttpDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val conn = URL(request.url()).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = request.httpMethod()
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", YouTube.BROWSER_USER_AGENT)
            for ((name, values) in request.headers()) {
                values.forEachIndexed { i, v -> if (i == 0) conn.setRequestProperty(name, v) else conn.addRequestProperty(name, v) }
            }
            val data = request.dataToSend()
            if (data != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(data) }
            }
            val code = conn.responseCode
            if (code == 429) throw ReCaptchaException("YouTube asked for a captcha (too many requests)", request.url())
            val stream: InputStream? = if (code >= 400) conn.errorStream else conn.inputStream
            val body = stream?.use { readAll(it) }.orEmpty()
            val headers = conn.headerFields.filterKeys { it != null }.mapKeys { it.key!! }
            return Response(code, conn.responseMessage, headers, body, conn.url.toString())
        } finally {
            conn.disconnect()
        }
    }

    private fun readAll(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > 32 * 1024 * 1024) throw IOException("response too large")
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}

/** Something listed by YouTube: a video, a channel or a playlist. */
internal data class YtItem(
    val kind: Kind,
    val url: String,
    val title: String,
    val uploader: String = "",
    val uploaderUrl: String? = null,
    val thumbnail: String? = null,
    /** Seconds; <= 0 when unknown or live. */
    val durationSec: Long = -1L,
    val views: Long = -1L,
    /** "3 days ago" (as YouTube writes it). */
    val uploadedText: String? = null,
    /** Epoch ms; 0 when unknown. */
    val uploadedAt: Long = 0L,
    val verified: Boolean = false,
    val isShort: Boolean = false,
    val isLive: Boolean = false,
    /** Channels: subscribers; playlists: videos. -1 when unknown. */
    val count: Long = -1L
) {
    enum class Kind { VIDEO, CHANNEL, PLAYLIST }

    val videoId: String? get() = if (kind == Kind.VIDEO) YouTube.videoIdOf(url) else null
}

internal data class YtPage(val items: List<YtItem>, val next: Page?, /** Kiosk the page came from (trending). */ val kiosk: String? = null)

internal data class YtChannel(
    val url: String,
    val name: String,
    val avatar: String?,
    val banner: String?,
    val subscribers: Long,
    val verified: Boolean,
    val description: String,
    /** Tab name ([ChannelTabs.VIDEOS], SHORTS, LIVESTREAMS, PLAYLISTS…) -> handler. */
    val tabs: List<Pair<String, ListLinkHandler>>
)

internal data class YtPlaylist(val url: String, val title: String, val uploader: String, val thumbnail: String?, val count: Long, val page: YtPage)

/** One playable variant for the quality picker. */
internal data class YtQuality(
    val label: String,
    /** 0 = audio only. */
    val height: Int,
    /** Main URL handed to mpv (video-only, muxed, HLS or — audio only — the audio stream). */
    val url: String,
    /** Separate audio stream for DASH video-only formats (passed to mpv as an external audio file). */
    val audioUrl: String?,
    val codec: String?,
    /** HDR format (VP9 profile 2 / 10-bit AV1): plays through ExoPlayer on an HDR screen (see [Hdr]). */
    val hdr: Boolean = false
)

internal data class YtSubtitle(val url: String, val language: String, val label: String, val autoGenerated: Boolean)

internal data class YtChapter(val title: String, val startMs: Long)

internal data class YtVideo(
    val id: String,
    val url: String,
    val title: String,
    val uploader: String,
    val uploaderUrl: String?,
    val uploaderAvatar: String?,
    val uploaderVerified: Boolean,
    val subscribers: Long,
    val views: Long,
    val likes: Long,
    val uploadedText: String?,
    val uploadedAt: Long,
    /** Plain text (HTML descriptions are converted, links kept as text). */
    val description: String,
    val durationSec: Long,
    val thumbnail: String?,
    val isLive: Boolean,
    val qualities: List<YtQuality>,
    val subtitles: List<YtSubtitle>,
    val chapters: List<YtChapter>,
    val related: List<YtItem>,
    /** Original language of the video, if YouTube says. */
    val language: String?
) {
    /** Best quality whose height is <= [maxHeight] (falls back to the lowest), never audio only unless that's all there is. */
    fun defaultQuality(maxHeight: Int): YtQuality? = YouTube.pickQuality(qualities, maxHeight)
    val audioOnly: YtQuality? get() = qualities.firstOrNull { it.height == 0 }
}

/** User-facing failure from NewPipeExtractor. */
internal class YouTubeException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal object YouTube {
    /** Desktop browser UA (what NewPipe itself sends for web requests). */
    const val BROWSER_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    @Volatile private var initialised = false
    private val service: StreamingService get() = ServiceList.YouTube

    /** Initialise once with the device language / country (e.g. tr-TR). Safe to call repeatedly. */
    fun init(locale: Locale = Locale.getDefault()) {
        if (initialised) return
        synchronized(this) {
            if (initialised) return
            val lang = locale.language.ifBlank { "en" }
            val country = locale.country.ifBlank { "US" }
            NewPipe.init(NewPipeHttpDownloader(), Localization(lang, country), ContentCountry(country))
            initialised = true
        }
    }

    // region helpers

    private val ID_RE = Regex("(?:v=|youtu\\.be/|/shorts/|/live/|/embed/)([A-Za-z0-9_-]{11})")

    fun videoIdOf(url: String): String? = ID_RE.find(url)?.groupValues?.get(1)

    fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"

    fun bestImage(images: List<Image>?): String? =
        images?.filter { it.url.isNotBlank() }?.maxByOrNull { if (it.height > 0) it.height else 1 }?.url
            ?.let { if (it.startsWith("//")) "https:$it" else it }

    /** Mid-sized image (thumbnails in rows: avoid downloading 1080p art). */
    fun mediumImage(images: List<Image>?): String? {
        val list = images?.filter { it.url.isNotBlank() } ?: return null
        val sized = list.filter { it.height in 1..480 }
        val pick = sized.maxByOrNull { it.height } ?: list.firstOrNull()
        return pick?.url?.let { if (it.startsWith("//")) "https:$it" else it }
    }

    fun toItem(i: InfoItem): YtItem? = when (i) {
        is StreamInfoItem -> YtItem(
            kind = YtItem.Kind.VIDEO, url = i.url, title = i.name.orEmpty(), uploader = i.uploaderName.orEmpty(),
            uploaderUrl = i.uploaderUrl, thumbnail = mediumImage(i.thumbnails), durationSec = i.duration,
            views = i.viewCount, uploadedText = i.textualUploadDate,
            uploadedAt = runCatching { i.uploadDate?.instant?.toEpochMilli() }.getOrNull() ?: 0L,
            verified = i.isUploaderVerified, isShort = i.isShortFormContent || "/shorts/" in i.url,
            isLive = i.streamType == StreamType.LIVE_STREAM || i.streamType == StreamType.AUDIO_LIVE_STREAM
        )
        is ChannelInfoItem -> YtItem(
            kind = YtItem.Kind.CHANNEL, url = i.url, title = i.name.orEmpty(), thumbnail = mediumImage(i.thumbnails),
            verified = i.isVerified, count = i.subscriberCount
        )
        is PlaylistInfoItem -> YtItem(
            kind = YtItem.Kind.PLAYLIST, url = i.url, title = i.name.orEmpty(), uploader = i.uploaderName.orEmpty(),
            uploaderUrl = i.uploaderUrl, thumbnail = mediumImage(i.thumbnails), verified = i.isUploaderVerified, count = i.streamCount
        )
        else -> null
    }

    private fun items(list: List<InfoItem>?): List<YtItem> = list.orEmpty().mapNotNull { runCatching { toItem(it) }.getOrNull() }

    /** Maps extractor exceptions to a short message for the UI. */
    fun friendly(t: Throwable): String = when (t) {
        is YouTubeException -> t.message ?: "YouTube error"
        is AgeRestrictedContentException -> "This video is age-restricted and can't be played without signing in"
        is GeographicRestrictionException -> "This video isn't available in your country"
        is PaidContentException -> "This video is for paying members only"
        is ContentNotAvailableException -> t.message?.takeIf { it.isNotBlank() && it.length < 160 } ?: "This video isn't available"
        is ReCaptchaException -> "YouTube is rate-limiting requests from this network; try again later"
        is IOException -> "Network error: ${t.message ?: t.javaClass.simpleName}"
        else -> "YouTube changed something the extractor doesn't understand yet (${t.javaClass.simpleName}). " +
            "An app update usually fixes this."
    }

    private inline fun <T> guard(block: () -> T): T = try {
        init()
        block()
    } catch (e: YouTubeException) {
        throw e
    } catch (t: Throwable) {
        throw YouTubeException(friendly(t), t)
    }

    // endregion

    // region lists

    const val FILTER_ALL = "all"
    const val FILTER_VIDEOS = "videos"
    const val FILTER_CHANNELS = "channels"
    const val FILTER_PLAYLISTS = "playlists"

    fun search(query: String, filter: String = FILTER_VIDEOS, page: Page? = null): YtPage = guard {
        val handler = service.searchQHFactory.fromQuery(query, if (filter == FILTER_ALL) emptyList() else listOf(filter), "")
        if (page == null) {
            val info = SearchInfo.getInfo(service, handler)
            YtPage(items(info.relatedItems), info.nextPage.takeIf { info.hasNextPage() })
        } else {
            val more = SearchInfo.getMoreItems(service, handler, page)
            YtPage(items(more.items), more.nextPage.takeIf { more.hasNextPage() })
        }
    }

    /** Ids of the kiosks YouTube offers (trending lists), default first. */
    fun kiosks(): List<String> = guard {
        val list = service.kioskList
        val def = list.defaultKioskId
        listOf(def) + list.availableKiosks.filter { it != def }.sorted()
    }

    /** Trending / kiosk videos for the device region ([init]'s content country). */
    fun trending(kioskId: String? = null, page: Page? = null): YtPage {
        if (kioskId != null || page != null) return kiosk(kioskId ?: guard { service.kioskList.defaultKioskId }, page)
        // YouTube retired its general Trending page; fall back to the category charts that still work.
        var last: YouTubeException? = null
        for (id in kiosks().filter { it != "live" }) {
            try {
                val p = kiosk(id, null)
                if (p.items.isNotEmpty()) return p.copy(kiosk = id)
            } catch (e: YouTubeException) {
                last = e
            }
        }
        throw last ?: YouTubeException("YouTube didn't return any trending videos")
    }

    fun kiosk(id: String, page: Page? = null): YtPage = guard {
        val list = service.kioskList
        if (page == null) {
            val extractor = list.getExtractorById(id, null)
            // KioskInfo.getInfo(extractor) reads an already fetched page (NewPipe's own getInfo(service, url) fetches
            // first); without this every kiosk failed with "responseData is null".
            extractor.fetchPage()
            val info = KioskInfo.getInfo(extractor)
            YtPage(items(info.relatedItems), info.nextPage.takeIf { info.hasNextPage() })
        } else {
            val extractor = list.getExtractorById(id, page)
            val more = extractor.getPage(page)
            YtPage(items(more.items), more.nextPage.takeIf { more.hasNextPage() })
        }
    }

    fun channel(url: String): YtChannel = guard {
        val info = ChannelInfo.getInfo(service, url)
        YtChannel(
            url = info.url, name = info.name.orEmpty(), avatar = bestImage(info.avatars), banner = bestImage(info.banners),
            subscribers = info.subscriberCount, verified = info.isVerified, description = info.description.orEmpty(),
            tabs = info.tabs.mapNotNull { h -> h.contentFilters.firstOrNull()?.let { it to h } }
        )
    }

    fun channelTab(tab: ListLinkHandler, page: Page? = null): YtPage = guard {
        if (page == null) {
            val info = ChannelTabInfo.getInfo(service, tab)
            YtPage(items(info.relatedItems), info.nextPage.takeIf { info.hasNextPage() })
        } else {
            val more = ChannelTabInfo.getMoreItems(service, tab, page)
            YtPage(items(more.items), more.nextPage.takeIf { more.hasNextPage() })
        }
    }

    /** Videos tab of a channel (first page). */
    fun channelVideos(c: YtChannel): YtPage {
        val tab = c.tabs.firstOrNull { it.first == ChannelTabs.VIDEOS }?.second ?: return YtPage(emptyList(), null)
        return channelTab(tab)
    }

    /**
     * Latest uploads of a channel for the Subscriptions feed: the cheap RSS feed (≈15 newest, with dates). Shorts can't
     * be told apart there, so they're included.
     */
    fun feed(channelUrl: String): List<YtItem> = guard {
        val info = FeedInfo.getInfo(service, channelUrl)
        items(info.relatedItems)
    }

    fun playlist(url: String): YtPlaylist = guard {
        val info = PlaylistInfo.getInfo(service, url)
        YtPlaylist(info.url, info.name.orEmpty(), info.uploaderName.orEmpty(), bestImage(info.thumbnails), info.streamCount,
            YtPage(items(info.relatedItems), info.nextPage.takeIf { info.hasNextPage() }))
    }

    fun playlistMore(url: String, page: Page): YtPage = guard {
        val more = PlaylistInfo.getMoreItems(service, url, page)
        YtPage(items(more.items), more.nextPage.takeIf { more.hasNextPage() })
    }

    // endregion

    // region streams

    /** Full video page + playable variants. */
    fun video(url: String): YtVideo = guard {
        val info = StreamInfo.getInfo(service, url)
        val isLive = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        val qualities = qualitiesOf(info, isLive)
        if (qualities.isEmpty()) throw YouTubeException("No playable stream was found for this video")
        YtVideo(
            id = info.id, url = info.url, title = info.name.orEmpty(), uploader = info.uploaderName.orEmpty(),
            uploaderUrl = info.uploaderUrl, uploaderAvatar = mediumImage(info.uploaderAvatars), uploaderVerified = info.isUploaderVerified,
            subscribers = info.uploaderSubscriberCount, views = info.viewCount, likes = info.likeCount,
            uploadedText = info.textualUploadDate,
            uploadedAt = runCatching { info.uploadDate?.instant?.toEpochMilli() }.getOrNull() ?: 0L,
            description = descriptionText(info), durationSec = info.duration, thumbnail = bestImage(info.thumbnails), isLive = isLive,
            qualities = qualities,
            subtitles = info.subtitles.orEmpty().filter { it.isUrl && (it.extension == "vtt" || it.format?.suffix == "vtt") }
                .map { YtSubtitle(it.content, it.languageTag.orEmpty(), it.displayLanguageName ?: it.languageTag.orEmpty(), it.isAutoGenerated) }
                .distinctBy { it.language + it.autoGenerated },
            chapters = info.streamSegments.orEmpty().map { YtChapter(it.title.orEmpty(), it.startTimeSeconds * 1000L) }.sortedBy { it.startMs },
            related = items(info.relatedItems),
            language = runCatching { info.languageInfo?.language }.getOrNull()?.takeIf { it.isNotBlank() }
        )
    }

    private fun descriptionText(info: StreamInfo): String {
        val d = info.description ?: return ""
        val raw = d.content().orEmpty()
        return if (d.type() == org.schabi.newpipe.extractor.stream.Description.Type.HTML) htmlToText(raw) else raw
    }

    /** Minimal HTML -> text for descriptions (<br>, <a>, entities). */
    fun htmlToText(html: String): String = html
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("(?i)</p>"), "\n\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .trim()

    /**
     * Set from [Hdr.passthrough] when a screen opens: true picks a video's HDR formats over its SDR ones (HDR screen,
     * native output); false keeps SDR, so an SDR screen never gets a tone-mapped HDR stream.
     */
    @Volatile var preferHdr = false

    /**
     * Codec family ("avc", "hevc", "vp9", "av1") → max height the device decodes in hardware, or null when unknown
     * (JVM tests). Set by the Android side from [VideoDecoders]. Formats without a hardware decoder are skipped when a
     * hardware-decodable one exists, so a box without VP9 / AV1 decoders plays H.264 (≤ 1080p) instead of
     * software-decoding 1440p / 4K VP9.
     */
    @Volatile var hardwareDecoders: Map<String, Int>? = null

    private fun codecFamily(codec: String?): String? {
        val c = codec.orEmpty().lowercase(Locale.ROOT)
        return when {
            c.startsWith("avc") -> "avc"
            c.startsWith("vp9") || c.startsWith("vp09") -> "vp9"
            c.startsWith("av01") -> "av1"
            c.startsWith("hev") || c.startsWith("hvc") -> "hevc"
            else -> null
        }
    }

    /** [s] can be decoded in hardware at its height (true when the decoder list is unknown). */
    private fun hardwareOk(s: VideoStream): Boolean {
        val hw = hardwareDecoders?.takeIf { it.isNotEmpty() } ?: return true
        val max = hw[codecFamily(s.codec) ?: return true] ?: return false
        return s.height <= max
    }

    private fun codecRank(codec: String?): Int {
        val c = codec.orEmpty().lowercase(Locale.ROOT)
        return when {
            c.startsWith("avc") -> 3 // H.264: hardware decoding everywhere
            c.startsWith("vp9") || c.startsWith("vp09") -> 2
            c.startsWith("av01") -> 0 // AV1: many TVs / phones can't hardware-decode it
            else -> 1
        }
    }

    /**
     * Playable variants: for VOD, DASH video-only progressive streams (one per height, preferring H.264, then VP9)
     * paired with the best original-language audio; muxed progressive streams as fallback; audio only. For live
     * streams, the HLS manifest.
     */
    private fun qualitiesOf(info: StreamInfo, isLive: Boolean): List<YtQuality> {
        val out = ArrayList<YtQuality>()
        val hls = info.hlsUrl?.takeIf { it.isNotBlank() }
        if (isLive) {
            if (hls != null) out += YtQuality("Live (auto)", 9999, hls, null, null)
            return out
        }
        val audio = bestAudio(info.audioStreams.orEmpty(), info.languageInfo)
        val allVideoOnly = info.videoOnlyStreams.orEmpty().filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.height > 0 }
        // Only hardware-decodable formats, unless that leaves nothing (then software decoding is better than no video).
        val videoOnly = allVideoOnly.filter(::hardwareOk).ifEmpty { allVideoOnly }
        if (audio != null) {
            for ((height, group) in videoOnly.groupBy { it.height }.toSortedMap(compareByDescending { it })) {
                val hdrFirst = preferHdr
                val best = group.sortedWith(compareByDescending<VideoStream> { Hdr.isHdrCodec(it.codec) == hdrFirst }
                    .thenByDescending { codecRank(it.codec) }.thenByDescending { it.fps }.thenByDescending { it.bitrate }).first()
                val fps = if (best.fps > 30) best.fps.toString() else ""
                val hdr = Hdr.isHdrCodec(best.codec)
                out += YtQuality("${height}p$fps" + (if (hdr) " HDR" else ""), height, best.content, audio.content, best.codec, hdr)
            }
        }
        val muxed = info.videoStreams.orEmpty().filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.height > 0 }
        for (m in muxed.sortedByDescending { it.height }) {
            if (out.none { it.height == m.height }) out += YtQuality("${m.height}p", m.height, m.content, null, m.codec)
        }
        if (out.isEmpty() && hls != null) out += YtQuality("Auto", 9999, hls, null, null)
        if (audio != null) out += YtQuality("Audio only", 0, audio.content, null, audio.codec)
        return out.sortedByDescending { it.height }
    }

    private fun bestAudio(list: List<AudioStream>, videoLocale: Locale?): AudioStream? {
        val usable = list.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        if (usable.isEmpty()) return null
        // Prefer the original track (not an auto-dub), then the video's language, then m4a (AAC: decodes everywhere), then bitrate.
        return usable.sortedWith(
            compareByDescending<AudioStream> { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
                .thenByDescending { videoLocale != null && it.audioLocale?.language == videoLocale.language }
                .thenByDescending { it.averageBitrate.coerceAtMost(160) }
                .thenByDescending { it.codec.orEmpty().startsWith("mp4a") }
        ).first()
    }

    fun pickQuality(list: List<YtQuality>, maxHeight: Int): YtQuality? {
        val video = list.filter { it.height > 0 }
        return video.filter { it.height <= maxHeight }.maxByOrNull { it.height }
            ?: video.minByOrNull { it.height }
            ?: list.firstOrNull()
    }

    // endregion
}
