package app.cosmistream.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A locally stored channel subscription (no Google account involved). */
internal data class YtSubscription(val url: String, val name: String, val avatar: String? = null)

/** A watched video with its resume position. */
internal data class YtHistoryEntry(val item: YtItem, val watchedAt: Long, val positionMs: Long, val durationMs: Long) {
    /** The video's id, read from the address once. */
    val videoId: String? by lazy { YouTube.videoIdOf(item.url) }
}

/** Pure (JVM-testable) JSON / CSV conversions for the local YouTube library and subscription imports. */
internal object YtLibraryCodec {

    fun itemToJson(i: YtItem): JSONObject = JSONObject()
        .put("kind", i.kind.name).put("url", i.url).put("title", i.title).put("uploader", i.uploader)
        .put("uploaderUrl", i.uploaderUrl ?: JSONObject.NULL).put("thumbnail", i.thumbnail ?: JSONObject.NULL)
        .put("durationSec", i.durationSec).put("views", i.views).put("uploadedAt", i.uploadedAt)
        .put("verified", i.verified).put("isShort", i.isShort).put("isLive", i.isLive).put("count", i.count)

    fun itemFromJson(o: JSONObject): YtItem? {
        val url = o.optString("url").takeIf { it.startsWith("http") } ?: return null
        fun s(k: String) = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotEmpty() }
        return YtItem(
            kind = runCatching { YtItem.Kind.valueOf(o.optString("kind")) }.getOrDefault(YtItem.Kind.VIDEO),
            url = url, title = o.optString("title"), uploader = o.optString("uploader"), uploaderUrl = s("uploaderUrl"),
            thumbnail = s("thumbnail"), durationSec = o.optLong("durationSec", -1), views = o.optLong("views", -1),
            uploadedAt = o.optLong("uploadedAt", 0), verified = o.optBoolean("verified"), isShort = o.optBoolean("isShort"),
            isLive = o.optBoolean("isLive"), count = o.optLong("count", -1)
        )
    }

    fun encodeSubs(list: List<YtSubscription>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("url", it.url).put("name", it.name).put("avatar", it.avatar ?: JSONObject.NULL)) }
    }.toString()

    fun decodeSubs(raw: String?): List<YtSubscription> = runCatching {
        val arr = JSONArray(raw ?: return emptyList())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            YtSubscription(url, o.optString("name"), if (o.isNull("avatar")) null else o.optString("avatar").takeIf { it.isNotEmpty() })
        }
    }.getOrDefault(emptyList())

    fun encodeHistory(list: List<YtHistoryEntry>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("item", itemToJson(it.item)).put("at", it.watchedAt).put("pos", it.positionMs).put("dur", it.durationMs)) }
    }.toString()

    fun decodeHistory(raw: String?): List<YtHistoryEntry> = runCatching {
        val arr = JSONArray(raw ?: return emptyList())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val item = itemFromJson(o.optJSONObject("item") ?: return@mapNotNull null) ?: return@mapNotNull null
            YtHistoryEntry(item, o.optLong("at"), o.optLong("pos"), o.optLong("dur"))
        }
    }.getOrDefault(emptyList())

    fun encodeItems(list: List<YtItem>): String = JSONArray().apply { list.forEach { put(itemToJson(it)) } }.toString()

    fun decodeItems(raw: String?): List<YtItem> = runCatching {
        val arr = JSONArray(raw ?: return emptyList())
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::itemFromJson) }
    }.getOrDefault(emptyList())

    private val CHANNEL_ID = Regex("^UC[A-Za-z0-9_-]{22}$")
    private val CHANNEL_URL = Regex("youtube\\.com/channel/(UC[A-Za-z0-9_-]{22})")

    /** History by video id (the newest entry wins), for a page to look its cards up in. */
    fun historyById(history: List<YtHistoryEntry>): HashMap<String, YtHistoryEntry> {
        val out = HashMap<String, YtHistoryEntry>(history.size * 2)
        for (e in history) e.videoId?.let { if (it !in out) out[it] = e }
        return out
    }

    fun channelUrl(id: String) = "https://www.youtube.com/channel/$id"

    /**
     * Subscriptions from an export file: NewPipe (`subscriptions[{url,name}]`), LibreTube / Piped
     * (`subscriptions` or `localSubscriptions[{channelId}]`) JSON, or a Google Takeout `subscriptions.csv`
     * (Channel Id, Channel Url, Channel Title). Only YouTube channels are kept.
     */
    fun parseImport(text: String): List<YtSubscription> {
        val t = text.trimStart('﻿', ' ', '\n', '\r', '\t')
        val out = if (t.startsWith("{") || t.startsWith("[")) parseJsonImport(t) else parseTakeoutCsv(t)
        return out.distinctBy { it.url }
    }

    private fun parseJsonImport(t: String): List<YtSubscription> {
        val arrays = ArrayList<JSONArray>()
        if (t.startsWith("[")) arrays += JSONArray(t) else {
            val o = JSONObject(t)
            for (k in listOf("subscriptions", "localSubscriptions", "channels")) o.optJSONArray(k)?.let { arrays += it }
        }
        val out = ArrayList<YtSubscription>()
        for (arr in arrays) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.has("service_id") && o.optInt("service_id") != 0) continue // NewPipe: 0 = YouTube
            val id = o.optString("channelId").ifEmpty { o.optString("channel_id") }.ifEmpty { o.optString("id") }
            val rawUrl = o.optString("url").ifEmpty { if (CHANNEL_ID.matches(id)) channelUrl(id) else "" }
            val url = normalizeChannelUrl(rawUrl) ?: continue
            out += YtSubscription(url, o.optString("name").ifEmpty { o.optString("title") }, o.optString("avatar").takeIf { it.startsWith("http") })
        }
        return out
    }

    private fun parseTakeoutCsv(t: String): List<YtSubscription> {
        val out = ArrayList<YtSubscription>()
        for (line in t.lineSequence()) {
            val cols = splitCsv(line)
            val id = cols.getOrNull(0)?.trim().orEmpty()
            if (!CHANNEL_ID.matches(id)) continue // header / blank lines
            out += YtSubscription(channelUrl(id), cols.getOrNull(2)?.trim().orEmpty().ifEmpty { id })
        }
        return out
    }

    private fun splitCsv(line: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString()
        return out
    }

    /** youtube.com/channel/UC… URLs (http, m., music. variants), or null for anything else. */
    fun normalizeChannelUrl(url: String): String? {
        val m = CHANNEL_URL.find(url) ?: return null
        return channelUrl(m.groupValues[1])
    }

    /** NewPipe-compatible export (importable back into NewPipe / LibreTube). */
    fun exportNewPipe(list: List<YtSubscription>): String = JSONObject()
        .put("app_version", "CosmiStream").put("app_version_int", 1)
        .put("subscriptions", JSONArray().apply { list.forEach { put(JSONObject().put("service_id", 0).put("url", it.url).put("name", it.name)) } })
        .toString(2)
}

/**
 * Local YouTube library: subscriptions, watch history (with resume positions) and Watch later, stored as JSON files
 * in the app's private storage. Main-thread friendly (small files, written on a background thread).
 */
internal class YtLibrary private constructor(private val dir: File) {
    var subscriptions: List<YtSubscription> = YtLibraryCodec.decodeSubs(read(SUBS)); private set
    var history: List<YtHistoryEntry> = YtLibraryCodec.decodeHistory(read(HISTORY)); private set(value) { field = value; byId = null }
    private var byId: HashMap<String, YtHistoryEntry>? = null

    /** The history entry of video [id]: a map lookup, not a scan of up to 500 addresses per card. */
    fun watched(id: String): YtHistoryEntry? = (byId ?: YtLibraryCodec.historyById(history).also { byId = it })[id]
    var watchLater: List<YtItem> = YtLibraryCodec.decodeItems(read(LATER)); private set

    fun isSubscribed(url: String): Boolean = subscriptions.any { sameChannel(it.url, url) }

    fun subscribe(s: YtSubscription) {
        if (isSubscribed(s.url)) return
        subscriptions = (subscriptions + s).sortedBy { it.name.lowercase() }
        save(SUBS, subscriptions, YtLibraryCodec::encodeSubs)
    }

    fun unsubscribe(url: String) {
        subscriptions = subscriptions.filterNot { sameChannel(it.url, url) }
        save(SUBS, subscriptions, YtLibraryCodec::encodeSubs)
    }

    /** Adds [list] (import); returns how many were new. */
    fun importSubscriptions(list: List<YtSubscription>): Int {
        val fresh = list.filter { s -> !isSubscribed(s.url) }
        if (fresh.isEmpty()) return 0
        subscriptions = (subscriptions + fresh).sortedBy { it.name.lowercase() }
        save(SUBS, subscriptions, YtLibraryCodec::encodeSubs)
        return fresh.size
    }

    fun resumeMs(url: String): Long {
        val id = YouTube.videoIdOf(url) ?: return 0L
        val e = watched(id) ?: return 0L
        // Finished (or nearly) videos start over.
        return if (e.durationMs > 0 && e.positionMs > e.durationMs - 15_000) 0L else e.positionMs
    }

    fun recordWatch(item: YtItem, positionMs: Long, durationMs: Long) {
        if (!historyEnabled) return
        val id = YouTube.videoIdOf(item.url)
        val rest = history.filterNot { it.videoId == id }
        history = (listOf(YtHistoryEntry(item, System.currentTimeMillis(), positionMs, durationMs)) + rest).take(MAX_HISTORY)
        save(HISTORY, history, YtLibraryCodec::encodeHistory)
    }

    fun clearHistory() {
        history = emptyList()
        save(HISTORY, history, YtLibraryCodec::encodeHistory)
    }

    fun isWatchLater(url: String): Boolean = watchLater.any { YouTube.videoIdOf(it.url) == YouTube.videoIdOf(url) }

    fun toggleWatchLater(item: YtItem): Boolean {
        val on = !isWatchLater(item.url)
        watchLater = if (on) listOf(item) + watchLater else watchLater.filterNot { YouTube.videoIdOf(it.url) == YouTube.videoIdOf(item.url) }
        save(LATER, watchLater, YtLibraryCodec::encodeItems)
        return on
    }

    /** Set from the YouTube settings (pause history). */
    var historyEnabled = true

    private fun read(name: String): String? = runCatching { File(dir, name).takeIf { it.isFile }?.readText() }.getOrNull()

    /** [value] is an immutable list: turned into JSON and written on the io thread, not the caller's. */
    private fun <T> save(name: String, value: T, encode: (T) -> String) {
        io.execute {
            runCatching {
                val text = encode(value)
                val tmp = File(dir, "$name.tmp")
                tmp.writeText(text)
                val f = File(dir, name)
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
        }
    }

    companion object {
        private const val SUBS = "yt_subscriptions.json"
        private const val HISTORY = "yt_history.json"
        private const val LATER = "yt_watch_later.json"
        private const val MAX_HISTORY = 500
        private val io = java.util.concurrent.Executors.newSingleThreadExecutor(BgThreads.factory("cosmistream-yt-library"))
        @Volatile private var instance: YtLibrary? = null

        fun get(ctx: Context): YtLibrary = instance ?: synchronized(this) {
            instance ?: YtLibrary(ctx.applicationContext.filesDir).also { instance = it }
        }

        fun sameChannel(a: String, b: String): Boolean =
            a == b || (YtLibraryCodec.normalizeChannelUrl(a) ?: a) == (YtLibraryCodec.normalizeChannelUrl(b) ?: b)
    }
}
