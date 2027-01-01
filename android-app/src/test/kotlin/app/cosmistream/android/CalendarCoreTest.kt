package app.cosmistream.android

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class CalendarCoreTest {
    private fun ep(at: String, title: String = "Show", s: Int = 1, e: Int = 1) =
        CalendarEpisode("tt1", title, null, s, e, "", Instant.parse(at), null)

    @Test
    fun followsLibraryWatchingAndWatchedSeries() {
        assertEquals(listOf("tt1", "tt2", "tt3"),
            CalendarCore.ids(listOf("tt1", "kitsu:5"), listOf("tt2", "tt1"), listOf("tt3:1:2", "tt3:1:3", "tt9")))
    }

    @Test
    fun aDateWithoutATimeStaysThatDateEverywhere() {
        val day = ep("2027-01-14T00:00:00Z")
        assertFalse(day.timeKnown)
        assertEquals(LocalDate.of(2027, 1, 14), day.day(ZoneId.of("America/New_York")))
        val timed = ep("2027-01-14T02:00:00Z")
        assertTrue(timed.timeKnown)
        assertEquals(LocalDate.of(2027, 1, 13), timed.day(ZoneId.of("America/New_York")))
        assertEquals(LocalDate.of(2027, 1, 14), timed.day(ZoneId.of("Europe/Istanbul")))
    }

    @Test
    fun aDaysEpisodesAreInOrder() {
        val t = "2027-01-14T10:00:00Z"
        val day = CalendarCore.byDay(listOf(listOf(ep(t, "B", 1, 2), ep(t, "B", 1, 1)), listOf(ep(t, "A"))), ZoneId.of("UTC")).values.single()
        assertEquals(listOf("A" to 1, "B" to 1, "B" to 2), day.map { it.showTitle to it.episode })
    }

    @Test
    fun aMonthsEpisodesAreKeptInEveryTimeZone() {
        val month = YearMonth.of(2027, 1)
        val inside = listOf(ep("2026-12-31T11:00:00Z"), ep("2027-01-14T10:00:00Z"), ep("2027-02-01T10:00:00Z"))
        val near = CalendarCore.near(listOf(inside + ep("2026-12-01T10:00:00Z") + ep("2027-02-20T10:00:00Z")), month)
        assertEquals(inside, near.single())
    }

    @Test
    fun aTvsMonthFillsTheScreen() {
        // The same TV as 960 x 540, 1280 x 720 and 1920 x 1080 dp.
        for ((w, h) in listOf(960 to 540, 1280 to 720, 1920 to 1080)) {
            val s = CalendarCore.tvScale(w.toFloat(), h.toFloat())
            assertEquals(h / 540f, s, 0.01f)
            for (weeks in 4..6) {
                val gap = (6 * s).toInt()
                val room = (h - 92 * s - 28).toInt()
                val used = weeks * (CalendarCore.cellHeight(room, weeks, gap, (44 * s).toInt(), (100 * s).toInt()) + gap)
                assertTrue("$w x $h, $weeks weeks: $used of $room", used <= room && used > room * 0.95)
            }
        }
    }

    @Test
    fun anEpisodeGoesToGoogleCalendar() {
        assertEquals("https://calendar.google.com/calendar/render?action=TEMPLATE&text=A%20%26%20B%20S1%20E2&dates=20270114T233000Z/20270115T003000Z",
            ep("2027-01-14T23:30:00Z").googleCalendarUrl("A & B S1 E2"))
        assertTrue(ep("2027-01-31T00:00:00Z").googleCalendarUrl("A").endsWith("&dates=20270131/20270201"))
    }

    @Test
    fun theWholeCalendarIsOneFile() {
        val now = Instant.parse("2027-01-15T02:00:00Z")
        val all = listOf(listOf(ep("2027-03-01T00:00:00Z", e = 3), ep("2027-01-16T20:00:00Z", e = 2), ep("2020-01-01T20:00:00Z")))
        val up = CalendarCore.upcoming(all, now, ZoneId.of("UTC"))
        assertEquals(listOf(2, 3), up.map { it.episode })
        val title = "A, B; C\\D 進撃の巨人 ".repeat(8).trim()
        val ics = CalendarCore.ics(up.map { it to title }, now)
        assertEquals(2, Regex("BEGIN:VEVENT\r\n").findAll(ics).count())
        assertTrue("\r\nUID:tt1-1-2@cosmistream\r\nDTSTAMP:20270115T020000Z\r\nDTSTART:20270116T200000Z\r\nDTEND:20270116T210000Z\r\n" in ics)
        assertTrue("\r\nDTSTART;VALUE=DATE:20270301\r\nDTEND;VALUE=DATE:20270302\r\n" in ics)
        assertTrue(ics.split("\r\n").all { it.toByteArray().size <= 75 })
        assertTrue("SUMMARY:A\\, B\\; C\\\\D 進撃の巨人 " in ics.replace("\r\n ", ""))
    }

    @Test
    fun theFileIsServedAtItsAddressOnly() {
        val share = CalendarShare.start("BEGIN:VCALENDAR", java.net.InetAddress.getLoopbackAddress())!!
        val idle = java.net.Socket("127.0.0.1", java.net.URL(share.url).port) // a browser's spare connection
        val open = { url: String -> java.net.URL(url).openConnection() as java.net.HttpURLConnection }
        val good = open(share.url)
        assertEquals("BEGIN:VCALENDAR", good.inputStream.readBytes().decodeToString())
        assertTrue(good.contentType.startsWith("text/calendar"))
        assertEquals(404, open(share.url.replace("CosmiStream.ics", "x")).responseCode)
        idle.close()
        share.close()
        assertTrue(runCatching { open(share.url).responseCode }.isFailure)
    }

    @Test
    fun onlyEpisodesToComeAreOffered() {
        val zone = ZoneId.of("America/New_York")
        val now = Instant.parse("2027-01-15T02:00:00Z") // still the 14th there
        assertTrue(ep("2027-01-14T00:00:00Z").upcoming(now, zone))
        assertFalse(ep("2027-01-13T00:00:00Z").upcoming(now, zone))
        assertFalse(ep("2027-01-15T01:00:00Z").upcoming(now, zone))
        assertTrue(ep("2027-01-15T03:00:00Z").upcoming(now, zone))
    }

    @Test
    fun weeksStartOnMonday() {
        val weeks = CalendarCore.weeks(YearMonth.of(2027, 1)) // January 1st, 2027 is a Friday
        assertEquals(listOf(null, null, null, null, 1, 2, 3), weeks.first().map { it?.dayOfMonth })
        assertEquals(5, weeks.size)
        assertTrue(weeks.all { it.size == 7 })
        assertEquals((1..31).toList(), weeks.flatten().mapNotNull { it?.dayOfMonth })
    }

    @Test
    fun opensOnThePickedDayTodayOrTheFirstEpisode() {
        val today = LocalDate.of(2027, 1, 20)
        val feb = YearMonth.of(2027, 2)
        val eps = setOf(LocalDate.of(2027, 2, 9), LocalDate.of(2027, 2, 4))
        assertEquals(today, CalendarCore.opening(YearMonth.of(2027, 1), null, today, eps))
        assertEquals(LocalDate.of(2027, 2, 4), CalendarCore.opening(feb, LocalDate.of(2027, 1, 3), today, eps))
        assertEquals(LocalDate.of(2027, 2, 1), CalendarCore.opening(feb, null, today, emptySet()))
    }

    @Test
    fun namesAreTheLanguagesOwn() {
        assertEquals("Ocak", CalendarCore.monthName(YearMonth.of(2027, 1), Locale.forLanguageTag("tr")))
        assertEquals("14 Ocak Perşembe", CalendarCore.dayName(LocalDate.of(2027, 1, 14), Locale.forLanguageTag("tr")))
    }
}
