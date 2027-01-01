package app.cosmistream.android

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** One episode's air date, without the rest of Cinemeta's data (a library's series have many thousands of these). */
internal data class CalendarEpisode(
    val showId: String,
    val showTitle: String,
    val poster: String?,
    val season: Int,
    val episode: Int,
    val title: String,
    val at: Instant,
    val thumbnail: String?
) {
    /** False when only the day is known: sources then give midnight UTC. */
    val timeKnown: Boolean get() = at.atZone(ZoneOffset.UTC).toLocalTime() != LocalTime.MIDNIGHT

    /**
     * The day it is out where the user is. A date without a time stays that date: midnight UTC would be the day before
     * in the Americas.
     */
    fun day(zone: ZoneId): LocalDate =
        if (timeKnown) at.atZone(zone).toLocalDate() else at.atZone(ZoneOffset.UTC).toLocalDate()

    fun time(zone: ZoneId): ZonedDateTime = at.atZone(zone)

    /** Not out yet; with only the day known, that whole day counts. */
    fun upcoming(now: Instant, zone: ZoneId): Boolean = if (timeKnown) at > now else day(zone) >= now.atZone(zone).toLocalDate()

    /** Google Calendar's "new event" page for this episode: an hour from its start, or the whole day without a time. */
    fun googleCalendarUrl(title: String): String {
        val dates = if (timeKnown) {
            val f = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)
            f.format(at) + "/" + f.format(at.plusSeconds(3600))
        } else {
            val day = at.atZone(ZoneOffset.UTC).toLocalDate()
            val f = DateTimeFormatter.BASIC_ISO_DATE
            day.format(f) + "/" + day.plusDays(1).format(f)
        }
        return "https://calendar.google.com/calendar/render?action=TEMPLATE&text=" +
            java.net.URLEncoder.encode(title, "UTF-8").replace("+", "%20") + "&dates=" + dates
    }
}

/** The Calendar tab's logic, without Android views. */
internal object CalendarCore {
    private val SERIES_ID = Regex("""^(tt\d+)(?::.*)?$""")

    /** Ids to follow: saved titles, then Continue watching, then every series with a watched episode. */
    fun ids(library: Collection<String>, watching: Collection<String>, watchedKeys: Collection<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (id in library + watching) SERIES_ID.matchEntire(id)?.takeIf { ':' !in id }?.let { out += id }
        for (key in watchedKeys) if (':' in key) SERIES_ID.matchEntire(key)?.let { out += it.groupValues[1] }
        return out.toList()
    }

    /** Dated episodes of a series; specials (season 0) are left out, as on the PC. */
    fun episodes(m: CinemetaMeta): List<CalendarEpisode> = m.videos.mapNotNull { v ->
        val at = ReleaseTexts.parseInstant(v.released) ?: return@mapNotNull null
        if (v.season <= 0) return@mapNotNull null
        CalendarEpisode(m.id, m.name, m.poster, v.season, v.episode, v.title, at, v.thumbnail)
    }

    fun byDay(all: Collection<List<CalendarEpisode>>, zone: ZoneId): Map<LocalDate, List<CalendarEpisode>> =
        all.flatten().groupBy { it.day(zone) }
            .mapValues { (_, l) -> l.sortedWith(compareBy({ it.showTitle }, { it.season }, { it.episode })) }

    /** Only what can fall in [month] (any time zone): a long library has tens of thousands of episodes to group. */
    fun near(all: Collection<List<CalendarEpisode>>, month: YearMonth): List<List<CalendarEpisode>> {
        val from = month.atDay(1).minusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant()
        val to = month.atEndOfMonth().plusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant()
        return all.map { l -> l.filter { it.at >= from && it.at < to } }
    }

    /** Every episode still to come, the nearest first. */
    fun upcoming(all: Collection<List<CalendarEpisode>>, now: Instant, zone: ZoneId): List<CalendarEpisode> {
        val from = now.minusSeconds(2 * 86_400L)
        return all.flatMap { l -> l.filter { it.at > from && it.upcoming(now, zone) } }.sortedBy { it.at }
    }

    /**
     * An iCalendar file (RFC 5545) with these episodes and their titles: an hour from the start, or the whole day without
     * a time. An episode keeps its UID, so a calendar can tell it is the same one when the file is added again.
     */
    fun ics(episodes: List<Pair<CalendarEpisode, String>>, now: Instant): String {
        val utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)
        val out = mutableListOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//CosmiStream//Calendar//EN")
        for ((e, title) in episodes) {
            out += "BEGIN:VEVENT"
            out += "UID:${e.showId}-${e.season}-${e.episode}@cosmistream"
            out += "DTSTAMP:" + utc.format(now)
            if (e.timeKnown) {
                out += "DTSTART:" + utc.format(e.at)
                out += "DTEND:" + utc.format(e.at.plusSeconds(3600))
            } else {
                val day = e.at.atZone(ZoneOffset.UTC).toLocalDate()
                out += "DTSTART;VALUE=DATE:" + day.format(DateTimeFormatter.BASIC_ISO_DATE)
                out += "DTEND;VALUE=DATE:" + day.plusDays(1).format(DateTimeFormatter.BASIC_ISO_DATE)
            }
            out += fold("SUMMARY:" + title.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(Regex("\\s*[\r\n]+\\s*"), " "))
            out += "END:VEVENT"
        }
        out += "END:VCALENDAR"
        return out.joinToString("\r\n", postfix = "\r\n")
    }

    /** Lines are at most 75 bytes; a longer one goes on after a line break and a space. */
    private fun fold(line: String): String {
        val out = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < line.length) {
            val c = String(Character.toChars(line.codePointAt(i)))
            val n = c.toByteArray().size
            if (bytes + n > 75) { out.append("\r\n "); bytes = 1 }
            out.append(c)
            bytes += n
            i += c.length
        }
        return out.toString()
    }

    /** How much bigger than on a 960 x 540 dp TV everything is drawn: boxes report very different dp sizes. */
    fun tvScale(widthDp: Float, heightDp: Float): Float = minOf(widthDp / 960f, heightDp / 540f).coerceIn(0.8f, 2.5f)

    /** A day's height so that the month's [weeks] fill [room], with [gap] under each. */
    fun cellHeight(room: Int, weeks: Int, gap: Int, min: Int, max: Int): Int = (room / weeks - gap).coerceIn(min, max)

    /** The month's weeks, Monday first; days of the months around it are null. */
    fun weeks(month: YearMonth): List<List<LocalDate?>> {
        val lead = month.atDay(1).dayOfWeek.value - 1
        val days = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        return days.chunked(7).map { w -> w + List(7 - w.size) { null } }
    }

    /** The day a month opens on: the picked one, else today, else its first day with an episode, else the first. */
    fun opening(month: YearMonth, picked: LocalDate?, today: LocalDate, withEpisodes: Set<LocalDate>): LocalDate = when {
        picked != null && YearMonth.from(picked) == month -> picked
        YearMonth.from(today) == month -> today
        else -> withEpisodes.filter { YearMonth.from(it) == month }.minOrNull() ?: month.atDay(1)
    }

    /** A month or weekday on its own starts with a capital, as a heading does. */
    private fun heading(s: String, l: Locale) = s.replaceFirstChar { it.titlecase(l) }

    fun monthName(m: YearMonth, l: Locale): String = heading(m.month.getDisplayName(TextStyle.FULL_STANDALONE, l), l)

    fun weekday(n: Int, l: Locale): String =
        heading(java.time.DayOfWeek.of(n).getDisplayName(TextStyle.SHORT_STANDALONE, l), l)

    /** "Thursday, January 14" the language's way ("14 Ocak Perşembe"). */
    fun dayName(d: LocalDate, l: Locale): String = heading(d.format(DateTimeFormatter.ofPattern(when (l.language) {
        "en" -> "EEEE, MMMM d"
        "tr" -> "d MMMM EEEE"
        "ja", "zh" -> "M月d日 EEEE"
        "ko" -> "M월 d일 EEEE"
        "de" -> "EEEE, d. MMMM"
        "es", "pt" -> "EEEE, d 'de' MMMM"
        else -> "EEEE, d MMMM"
    }, l)), l)
}
