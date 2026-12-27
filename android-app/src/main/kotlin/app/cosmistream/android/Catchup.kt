package app.cosmistream.android

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * IPTV catch-up (as in the desktop app's Catchup.java): watching a programme that already aired on a channel whose
 * provider keeps an archive. From the M3U's `catchup` / `catchup-type`, `catchup-source`, `catchup-days` /
 * `timeshift` attributes, and from Xtream Codes logins (`catchup="xc"`). Modes: default, append, shift, flussonic,
 * xc (Xtream's /timeshift/ addresses, in the server's time zone). Placeholders: {utc} {start} {timestamp} {utcend}
 * {end} {lutc} {now} {duration} {duration:60} {offset} {Y} {m} {d} {H} {M} {S}, also spelled ${…}.
 */
internal object Catchup {
    data class Info(val mode: String, val source: String, val days: Int, val timeZone: String?)

    private val byUrl = ConcurrentHashMap<String, Info>()

    fun register(url: String, attrs: Map<String, String>) {
        var mode = attrs["catchup"] ?: attrs["catchup-type"]
        val source = attrs["catchup-source"]
        val days = (attrs["catchup-days"] ?: attrs["timeshift"])?.trim()?.toDoubleOrNull()?.toInt()?.coerceIn(0, 30) ?: 0
        if (mode.isNullOrBlank() && !source.isNullOrBlank()) mode = "default"
        if (mode.isNullOrBlank()) return
        mode = mode.trim().lowercase(Locale.ROOT).let { if (it == "fs") "flussonic" else it }
        if (mode !in setOf("default", "append", "shift", "flussonic", "xc")) return
        byUrl[url] = Info(mode, source?.trim().orEmpty(), if (days > 0) days else 3, attrs["catchup-tz"])
    }

    fun of(liveUrl: String?): Info? = liveUrl?.let { byUrl[it] }

    fun available(info: Info?, startMs: Long, nowMs: Long): Boolean =
        info != null && startMs < nowMs && nowMs - startMs <= info.days * 86_400_000L

    private val xcLive = Regex("""^(https?://.+?)/live/([^/]+)/([^/]+)/(\d+)(?:\.\w+)?$""")
    private val xcShort = Regex("""^(https?://[^/]+)/([^/]+)/([^/]+)/(\d+)$""")

    fun url(liveUrl: String, info: Info?, startMs: Long, stopMs: Long, nowMs: Long): String? {
        info ?: return null
        val start = startMs / 1000
        val end = maxOf(stopMs, startMs + 60_000) / 1000
        val now = nowMs / 1000
        return when (info.mode) {
            "default" -> fill(info.source.ifEmpty { liveUrl }, start, end, now, info)
            "append" -> liveUrl + fill(info.source.ifEmpty { "?utc={utc}&lutc={lutc}" }, start, end, now, info)
            "shift" -> liveUrl + (if ('?' in liveUrl) "&" else "?") + "utc=$start&lutc=$now"
            "flussonic" -> {
                val slash = liveUrl.lastIndexOf('/')
                if (slash < 0) null else {
                    val file = liveUrl.substring(slash + 1)
                    val ext = if ("mpegts" in file || file.endsWith(".ts")) "ts" else "m3u8"
                    liveUrl.substring(0, slash) + "/archive-$start-${end - start}.$ext"
                }
            }
            "xc" -> {
                val m = xcLive.matchEntire(liveUrl) ?: xcShort.matchEntire(liveUrl) ?: return null
                val g = m.groupValues
                val whenStr = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm").format(Instant.ofEpochSecond(start).atZone(zone(info.timeZone)))
                val minutes = maxOf(1L, (end - start + 59) / 60)
                "${g[1]}/timeshift/${g[2]}/${g[3]}/$minutes/$whenStr/${g[4]}.ts"
            }
            else -> null
        }
    }

    private fun zone(tz: String?): ZoneId = runCatching { if (tz.isNullOrBlank()) ZoneId.of("UTC") else ZoneId.of(tz.trim()) }
        .getOrDefault(ZoneId.of("UTC"))

    private fun fill(template: String, start: Long, end: Long, now: Long, info: Info): String {
        val t = Instant.ofEpochSecond(start).atZone(zone(info.timeZone))
        fun two(n: Int) = String.format(Locale.ROOT, "%02d", n)
        return template.replace("\${", "{")
            .replace("{utc}", "$start").replace("{start}", "$start").replace("{timestamp}", "$start")
            .replace("{utcend}", "$end").replace("{end}", "$end")
            .replace("{lutc}", "$now").replace("{now}", "$now")
            .replace("{duration:60}", "${maxOf(1L, (end - start) / 60)}")
            .replace("{duration}", "${end - start}")
            .replace("{offset}", "${maxOf(0L, now - start)}")
            .replace("{Y}", String.format(Locale.ROOT, "%04d", t.year))
            .replace("{m}", two(t.monthValue)).replace("{d}", two(t.dayOfMonth))
            .replace("{H}", two(t.hour)).replace("{M}", two(t.minute)).replace("{S}", two(t.second))
    }
}
