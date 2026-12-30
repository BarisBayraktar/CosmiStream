package app.cosmistream.android

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Streaming XMLTV Electronic Program Guide (EPG) parser and query engine for Android Live TV.
 * Supports plain `.xml` and gzipped `.xml.gz` XMLTV feeds with bounded decompression and
 * XXE-hardened SAX parsing (works on both Android devices and JVM unit tests).
 */
object XmltvEpg {
    /** Cap on a downloaded or uploaded guide file (plain or gzipped); it is streamed, never fully buffered. */
    const val MAX_FILE_BYTES = 512L * 1024 * 1024
    /**
     * Cap on uncompressed XML streamed through the parser. Only programmes in a rolling window are kept, so memory
     * stays bounded; this only stops a gzip bomb from burning CPU forever.
     */
    const val MAX_XML_BYTES = 2L * 1024 * 1024 * 1024
    private const val MAX_PROGRAMMES = 200_000
    /** A description is read in a dialog: more than this is rarely shown and fills a small box's memory. */
    private const val MAX_DESC = 500
    /** Kept around now: the past for catch-up (only titles beyond a few hours back), the future for the guide. */
    private const val KEEP_PAST_MS = 12L * 3600_000L
    private const val DETAIL_PAST_MS = 3L * 3600_000L
    private const val KEEP_FUTURE_MS = 48L * 3600_000L

    private val M3U_TVG_URL_RE = Regex("""(?i)(?:url-tvg|x-tvg-url|tvg-url)\s*=\s*"([^"]+)"""")
    private val PREFIX_RE = Regex("""(?i)^(?:[a-z]{2,3}\s*[:|\-/]\s*|\[[^\]]+\]\s*)""")
    private val SUFFIX_RE = Regex("""(?i)(?:\s*(?:\([^)]*\)|\[[^\]]*\]|\b(?:hd|fhd|uhd|sd|4k|hevc|raw|backup|vip)\b))+$""")

    data class EpgChannel(
        val id: String,
        val displayNames: List<String>,
        val iconUrl: String?
    )

    data class Programme(
        val channelId: String,
        val startMs: Long,
        val stopMs: Long,
        val title: String,
        val subTitle: String = "",
        val desc: String = "",
        val category: String = ""
    ) {
        fun isAiringAt(nowMs: Long): Boolean =
            startMs <= nowMs && (stopMs > nowMs || (stopMs <= startMs && nowMs - startMs < 4 * 3600_000L))

        fun progressPercent(nowMs: Long): Int {
            if (stopMs <= startMs) return 0
            val elapsed = (nowMs - startMs).coerceIn(0L, stopMs - startMs)
            return ((elapsed * 100.0) / (stopMs - startMs)).toInt().coerceIn(0, 100)
        }
    }

    data class NowNext(
        val now: Programme?,
        val next: Programme?,
        val progressPercent: Int,
        val channelIcon: String?
    )

    class Guide(
        private val byId: Map<String, EpgChannel>,
        private val nameToId: Map<String, String>,
        private val programmesByChannel: Map<String, List<Programme>>,
        val programmeCount: Int
    ) {
        val isEmpty: Boolean get() = programmesByChannel.isEmpty()
        val channelCount: Int get() = maxOf(byId.size, programmesByChannel.size)

        /** Matched guide ids ("" = none): a search asks for every channel again, and matching runs several regexes. */
        private val resolved = java.util.concurrent.ConcurrentHashMap<Triple<String?, String?, String?>, String>()

        fun resolveChannelId(tvgId: String?, tvgName: String?, channelName: String?): String? =
            resolved.getOrPut(Triple(tvgId, tvgName, channelName)) { matchChannelId(tvgId, tvgName, channelName).orEmpty() }
                .takeIf { it.isNotEmpty() }

        private fun matchChannelId(tvgId: String?, tvgName: String?, channelName: String?): String? {
            if (!tvgId.isNullOrBlank()) {
                val k = tvgId.trim().lowercase(Locale.ROOT)
                if (programmesByChannel.containsKey(k) || byId.containsKey(k)) return k
                nameToId[normalizeChannelKey(k)]?.let { return it }
            }
            if (!tvgName.isNullOrBlank()) {
                matchName(tvgName)?.let { return it }
            }
            if (!channelName.isNullOrBlank()) {
                return matchName(channelName)
            }
            return null
        }

        private fun matchName(raw: String): String? {
            val exact = normalizeChannelKey(raw)
            if (exact.isNotEmpty()) nameToId[exact]?.let { return it }
            val stripped = normalizeChannelKey(stripDecorators(raw))
            if (stripped.isNotEmpty()) nameToId[stripped]?.let { return it }
            return null
        }

        fun iconFor(tvgId: String?, tvgName: String?, channelName: String?): String? {
            val id = resolveChannelId(tvgId, tvgName, channelName) ?: return null
            return byId[id]?.iconUrl
        }

        fun nowNext(tvgId: String?, tvgName: String?, channelName: String?, nowMs: Long = System.currentTimeMillis()): NowNext? {
            val id = resolveChannelId(tvgId, tvgName, channelName) ?: return null
            val list = programmesByChannel[id] ?: return null
            if (list.isEmpty()) return null
            val icon = byId[id]?.iconUrl
            var now: Programme? = null
            var next: Programme? = null
            val idx = binarySearchStart(list, nowMs)
            for (i in maxOf(0, idx - 2) until list.size) {
                val p = list[i]
                if (p.isAiringAt(nowMs)) {
                    now = p
                    if (i + 1 < list.size) next = list[i + 1]
                    break
                }
                if (p.startMs > nowMs) {
                    next = p
                    break
                }
            }
            if (now == null && next == null) return null
            return NowNext(now, next, now?.progressPercent(nowMs) ?: 0, icon)
        }

        fun upcoming(
            tvgId: String?,
            tvgName: String?,
            channelName: String?,
            nowMs: Long = System.currentTimeMillis(),
            limit: Int = 12
        ): List<Programme> {
            val id = resolveChannelId(tvgId, tvgName, channelName) ?: return emptyList()
            val list = programmesByChannel[id] ?: return emptyList()
            val out = ArrayList<Programme>(minOf(limit, 16))
            val idx = binarySearchStart(list, nowMs)
            for (i in maxOf(0, idx - 2) until list.size) {
                if (out.size >= limit) break
                val p = list[i]
                if (p.stopMs > nowMs || p.isAiringAt(nowMs)) out += p
            }
            return out
        }

        /** Programmes that started in [fromMs, toMs) (catch-up), oldest first. */
        fun between(tvgId: String?, tvgName: String?, channelName: String?, fromMs: Long, toMs: Long): List<Programme> {
            val id = resolveChannelId(tvgId, tvgName, channelName) ?: return emptyList()
            val list = programmesByChannel[id] ?: return emptyList()
            val out = ArrayList<Programme>()
            for (i in maxOf(0, binarySearchStart(list, fromMs) - 1) until list.size) {
                val p = list[i]
                if (p.startMs >= toMs) break
                if (p.startMs >= fromMs) out += p
            }
            return out
        }

        private fun binarySearchStart(list: List<Programme>, targetMs: Long): Int {
            var lo = 0
            var hi = list.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val s = list[mid].startMs
                when {
                    s < targetMs -> lo = mid + 1
                    s > targetMs -> hi = mid - 1
                    else -> return mid
                }
            }
            return lo
        }

        companion object {
            val EMPTY = Guide(emptyMap(), emptyMap(), emptyMap(), 0)
        }
    }

    fun extractM3uEpgUrls(m3uText: String): List<String> {
        if (m3uText.isBlank()) return emptyList()
        val head = m3uText.take(4096)
        val out = LinkedHashSet<String>()
        for (m in M3U_TVG_URL_RE.findAll(head)) {
            for (part in m.groupValues[1].split(',', ' ', '\t')) {
                val u = part.trim()
                if (u.startsWith("https://") || u.startsWith("http://")) out += u
            }
        }
        return out.toList()
    }

    /** [copy] receives the whole download as it arrives (still zipped, if it is). */
    fun fetchUrl(url: String, userAgent: String = "CosmiStream-Android", copy: java.io.OutputStream? = null): Guide {
        require(url.startsWith("https://") || url.startsWith("http://")) {
            "EPG URL must start with https:// or http://"
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/xml, text/xml, application/gzip, */*")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.use {
                val capped = CappedInputStream(it, MAX_FILE_BYTES, "EPG download exceeds 512 MB")
                if (copy == null) return@use parseStream(capped)
                val tee = CopyingInputStream(capped, copy)
                // The parser may stop, or close its input, before the download's end: the copy needs all of it.
                parseStream(object : java.io.FilterInputStream(tee) { override fun close() {} })
                    .also { val rest = ByteArray(16 * 1024); while (tee.read(rest, 0, rest.size) >= 0) Unit }
            }
        } finally {
            conn.disconnect()
        }
    }

    private class CopyingInputStream(input: InputStream, private val copy: java.io.OutputStream) : java.io.FilterInputStream(input) {
        override fun markSupported() = false
        override fun read(): Int = super.read().also { if (it >= 0) copy.write(it) }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) copy.write(b, off, it) }
        // Skipped bytes belong in the copy too.
        override fun skip(n: Long): Long {
            if (n <= 0) return 0
            val buf = ByteArray(minOf(n, 8192L).toInt())
            return maxOf(0, read(buf, 0, buf.size)).toLong()
        }
    }

    fun parseBytes(raw: ByteArray, nowMs: Long = System.currentTimeMillis()): Guide {
        if (raw.size < 4) return Guide.EMPTY
        return parseStream(ByteArrayInputStream(raw), nowMs)
    }

    fun parseFile(file: java.io.File, nowMs: Long = System.currentTimeMillis()): Guide {
        if (file.length() > MAX_FILE_BYTES) throw IllegalStateException("XMLTV file exceeds 512 MB")
        return file.inputStream().use { parseStream(it, nowMs) }
    }

    /** Parses a plain or gzipped XMLTV stream without buffering the uncompressed XML. */
    fun parseStream(raw: InputStream, nowMs: Long = System.currentTimeMillis()): Guide {
        val input = if (raw.markSupported()) raw else BufferedInputStream(raw, 64 * 1024)
        input.mark(2)
        val b0 = input.read()
        val b1 = input.read()
        input.reset()
        if (b0 < 0 || b1 < 0) return Guide.EMPTY
        val xml = if (b0 == 0x1F && b1 == 0x8B) GZIPInputStream(input, 64 * 1024) else input
        return CappedInputStream(xml, MAX_XML_BYTES, "Uncompressed XMLTV guide exceeds 2 GB").use { parseXml(it, nowMs) }
    }

    /** Throws once more than [max] bytes have been read. */
    class CappedInputStream(input: InputStream, private val max: Long, private val message: String) : FilterInputStream(input) {
        private var total = 0L
        private fun count(n: Long) {
            if (n > 0) {
                total += n
                if (total > max) throw java.io.IOException(message)
            }
        }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { count(it.toLong()) }
        override fun skip(n: Long): Long = super.skip(n).also { count(it) }
        override fun markSupported(): Boolean = false
    }

    fun parseXml(input: InputStream, nowMs: Long = System.currentTimeMillis()): Guide {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }

        val byId = LinkedHashMap<String, EpgChannel>()
        val nameToId = HashMap<String, String>()
        val programmes = HashMap<String, ArrayList<Programme>>()
        var totalProgs = 0

        val minKeepMs = nowMs - KEEP_PAST_MS
        val detailFromMs = nowMs - DETAIL_PAST_MS
        val maxKeepMs = nowMs + KEEP_FUTURE_MS
        // Channel ids and categories repeat in every programme: one copy of each.
        val shared = HashMap<String, String>()
        fun one(v: String): String = shared.getOrPut(v) { v }
        var anyInWindow = false
        val fallbackAll = ArrayList<Programme>()

        val handler = object : DefaultHandler() {
            var curChannelId: String? = null
            val curNames = ArrayList<String>()
            var curIcon: String? = null

            var inProg = false
            var pChan = ""
            var pStart = 0L
            var pStop = 0L
            var pTitle = ""
            var pSub = ""
            var pDesc = ""
            var pCat = ""

            var captureTag: String? = null
            val textBuf = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes?) {
                val tag = (if (!localName.isNullOrEmpty()) localName else qName.orEmpty()).lowercase(Locale.ROOT)
                captureTag = null
                textBuf.setLength(0)
                when {
                    tag == "channel" -> {
                        val rawId = attrs?.getValue("id")?.trim()
                        if (!rawId.isNullOrEmpty()) {
                            curChannelId = rawId.lowercase(Locale.ROOT)
                            curNames.clear()
                            curIcon = null
                        }
                    }
                    curChannelId != null && tag == "display-name" -> captureTag = "display-name"
                    curChannelId != null && tag == "icon" && curIcon == null -> {
                        val src = attrs?.getValue("src")?.trim()
                        if (src != null && src.startsWith("https://")) curIcon = src
                    }
                    tag == "programme" && totalProgs < MAX_PROGRAMMES -> {
                        val ch = attrs?.getValue("channel")?.trim()
                        val start = parseXmltvTime(attrs?.getValue("start"))
                        val stop = parseXmltvTime(attrs?.getValue("stop"))
                        if (!ch.isNullOrEmpty() && start > 0L) {
                            inProg = true
                            pChan = one(ch.lowercase(Locale.ROOT))
                            pStart = start
                            pStop = if (stop > start) stop else start + 30 * 60_000L
                            pTitle = ""
                            pSub = ""
                            pDesc = ""
                            pCat = ""
                        }
                    }
                    inProg && (tag == "title" || tag == "sub-title" || tag == "desc" || tag == "category") -> {
                        captureTag = tag
                    }
                }
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (captureTag != null && ch != null && length > 0 && textBuf.length < 4096) {
                    textBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (if (!localName.isNullOrEmpty()) localName else qName.orEmpty()).lowercase(Locale.ROOT)
                if (captureTag == tag) {
                    val value = textBuf.toString().trim()
                    if (value.isNotEmpty()) {
                        when (tag) {
                            "display-name" -> if (curChannelId != null) curNames += value
                            "title" -> if (pTitle.isEmpty()) pTitle = value
                            "sub-title" -> if (pSub.isEmpty()) pSub = value
                            "desc" -> if (pDesc.isEmpty()) pDesc = value
                            "category" -> if (pCat.isEmpty()) pCat = value
                        }
                    }
                    captureTag = null
                    textBuf.setLength(0)
                }
                if (tag == "channel" && curChannelId != null) {
                    val id = curChannelId!!
                    val namesCopy = curNames.toList()
                    byId.putIfAbsent(id, EpgChannel(id, namesCopy, curIcon))
                    registerAliases(nameToId, id, namesCopy)
                    curChannelId = null
                } else if (tag == "programme" && inProg) {
                    if (pTitle.isNotEmpty()) {
                        val old = pStop < detailFromMs
                        val p = Programme(pChan, pStart, pStop, pTitle, if (old) "" else pSub,
                            if (old) "" else if (pDesc.length > MAX_DESC) pDesc.take(MAX_DESC - 1) + "…" else pDesc,
                            if (old) "" else one(pCat))
                        if (pStop >= minKeepMs && pStart <= maxKeepMs) {
                            programmes.getOrPut(pChan) { ArrayList() }.add(p)
                            anyInWindow = true
                            totalProgs++
                        } else if (!anyInWindow && fallbackAll.size < 20_000) {
                            fallbackAll += p
                        }
                    }
                    inProg = false
                }
            }
        }

        factory.newSAXParser().parse(input, handler)

        if (!anyInWindow && fallbackAll.isNotEmpty()) {
            for (p in fallbackAll) {
                programmes.getOrPut(p.channelId) { ArrayList() }.add(p)
                totalProgs++
            }
        }
        for (list in programmes.values) list.sortBy { it.startMs }
        for (cid in programmes.keys) {
            val norm = normalizeChannelKey(cid)
            if (norm.isNotEmpty()) nameToId.putIfAbsent(norm, cid)
        }
        return Guide(byId, nameToId, programmes, totalProgs)
    }

    private fun registerAliases(map: MutableMap<String, String>, id: String, names: List<String>) {
        normalizeChannelKey(id).takeIf { it.isNotEmpty() }?.let { map.putIfAbsent(it, id) }
        normalizeChannelKey(stripDecorators(id.replace('.', ' '))).takeIf { it.isNotEmpty() }?.let { map.putIfAbsent(it, id) }
        for (n in names) {
            normalizeChannelKey(n).takeIf { it.isNotEmpty() }?.let { map.putIfAbsent(it, id) }
            normalizeChannelKey(stripDecorators(n)).takeIf { it.isNotEmpty() }?.let { map.putIfAbsent(it, id) }
        }
    }

    fun parseXmltvTime(raw: String?): Long {
        if (raw == null) return 0L
        val s = raw.trim()
        if (s.length < 12) return 0L
        return runCatching {
            val year = s.substring(0, 4).toInt()
            val month = s.substring(4, 6).toInt()
            val day = s.substring(6, 8).toInt()
            val hour = s.substring(8, 10).toInt()
            val min = s.substring(10, 12).toInt()
            val sec = if (s.length >= 14 && s[12].isDigit()) s.substring(12, 14).toInt() else 0
            val rest = if (s.length > 14) s.substring(14).trim() else ""
            val offset = if (rest.length >= 5 && (rest[0] == '+' || rest[0] == '-')) rest.substring(0, 5) else ""
            calendar(zoneFor(offset)).apply {
                clear()
                set(year, month - 1, day, hour, min, sec)
            }.timeInMillis
        }.getOrDefault(0L)
    }

    // A big guide has 200,000 programmes in a handful of offsets: don't build a zone and calendar for each.
    private val zones = java.util.concurrent.ConcurrentHashMap<String, TimeZone>()

    /** [offset] is "+0300", or "" for UTC. */
    private fun zoneFor(offset: String): TimeZone = zones[offset] ?: TimeZone.getTimeZone(
        if (offset.isEmpty()) "UTC" else "GMT${offset.substring(0, 3)}:${offset.substring(3, 5)}"
    ).also { if (zones.size < 128) zones[offset] = it }

    private val calendars = ThreadLocal<Pair<Locale, Calendar>>()

    private fun calendar(tz: TimeZone): Calendar {
        val locale = Locale.getDefault(Locale.Category.FORMAT)
        val cal = calendars.get()?.takeIf { it.first == locale }?.second
            ?: Calendar.getInstance(tz).also { calendars.set(locale to it) }
        cal.timeZone = tz
        return cal
    }

    private class TimeFormat(val locale: Locale, val zone: String, val format: SimpleDateFormat)

    private val timeFormats = ThreadLocal<TimeFormat>()

    /** One formatter per thread (they aren't thread-safe), remade when the device's language or zone changes. */
    private fun timeFormat(): SimpleDateFormat {
        val locale = Locale.getDefault()
        val zone = TimeZone.getDefault().id
        timeFormats.get()?.let { if (it.locale == locale && it.zone == zone) return it.format }
        return SimpleDateFormat("HH:mm", locale).also { timeFormats.set(TimeFormat(locale, zone, it)) }
    }

    fun formatTime(epochMs: Long): String = timeFormat().format(Date(epochMs))

    fun formatTimeRange(p: Programme?): String {
        if (p == null) return ""
        val f = timeFormat()
        return "${f.format(Date(p.startMs))}–${f.format(Date(p.stopMs))}"
    }

    fun stripDecorators(s: String): String {
        val t = PREFIX_RE.replaceFirst(s.trim(), "")
        return SUFFIX_RE.replaceFirst(t, "").trim()
    }

    fun normalizeChannelKey(s: String): String {
        if (s.isEmpty()) return ""
        val t = s.lowercase(Locale.ROOT)
            .replace('ı', 'i').replace('İ', 'i').replace('ğ', 'g').replace('ü', 'u')
            .replace('ş', 's').replace('ö', 'o').replace('ç', 'c')
        val sb = StringBuilder(t.length)
        for (c in t) if (c in 'a'..'z' || c in '0'..'9') sb.append(c)
        return sb.toString()
    }
}
