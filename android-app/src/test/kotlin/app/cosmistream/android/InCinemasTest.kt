package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Which releases make a film count as in cinemas (the desktop's InCinemasTest has the same cases). */
class InCinemasTest {
    private fun r(country: String, type: String, date: String) =
        JSONObject().put("country", country).put("release_type", type).put("release_date", date)

    private fun opened(vararg releases: JSONObject) =
        InCinemas.opened(JSONArray().apply { releases.forEach { put(it) } }, "TR")?.toString()

    @Test fun ownCountryThenTheUsThenTheFirst() {
        assertEquals("2026-12-25", opened(r("us", "theatrical", "2026-12-18"), r("tr", "theatrical", "2026-12-25")))
        assertEquals("2026-12-18", opened(r("ae", "theatrical", "2026-12-16"), r("us", "theatrical", "2026-12-18")))
        assertEquals("2026-12-02", opened(r("kr", "theatrical", "2026-12-05"), r("it", "limited", "2026-12-02")))
    }

    @Test fun streamingFilmsAndFestivalsDoNotCount() {
        assertEquals("2026-12-04", opened(r("us", "limited", "2026-12-04"), r("us", "digital", "2026-12-18")))
        assertEquals(null, opened(r("us", "digital", "2026-12-02")))
        assertEquals(null, opened(r("de", "digital", "2026-11-05"), r("ua", "theatrical", "2026-12-31")))
        assertEquals(null, opened(r("us", "premiere", "2026-09-12")))
        assertEquals(null, opened())
    }

    @Test fun theRunEnds() {
        val today = LocalDate.of(2027, 1, 1)
        assertTrue(InCinemas.running(today, today))
        assertFalse(InCinemas.running(today.plusDays(1), today))
        assertTrue(InCinemas.running(today.minusDays(14), today))
        assertFalse(InCinemas.running(today.minusDays(InCinemas.RUN_DAYS), today))
        assertFalse(InCinemas.running(null, today))
        assertFalse(InCinemas.worthAsking(LocalDate.of(2021, 10, 22), today))
        assertTrue(InCinemas.worthAsking(LocalDate.of(2026, 12, 18), today))
    }
}
