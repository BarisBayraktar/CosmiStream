package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackersCoreTest {

    @Test
    fun urlAndUsernameNormalization() {
        assertEquals("https://ryot.example.com", TrackersCore.normalizeUrl("ryot.example.com/"))
        assertEquals("http://192.168.1.5:8000", TrackersCore.normalizeUrl("http://192.168.1.5:8000///"))
        assertNull(TrackersCore.normalizeUrl("ftp://bad.example.com"))
        assertNull(TrackersCore.normalizeUrl(""))

        assertEquals("alice", TrackersCore.cleanLetterboxdUsername("@alice"))
        assertEquals("alice", TrackersCore.cleanLetterboxdUsername("https://letterboxd.com/alice/films/"))
        assertNull(TrackersCore.cleanLetterboxdUsername("bad user!"))
    }

    @Test
    fun parseSimklAllItemsExtractsWatchedAndWatchlist() {
        val json = JSONObject(
            """
            {
              "movies": [
                {"status":"completed","last_watched_at":"2026-10-01T12:00:00Z","movie":{"title":"Inception","year":2010,"ids":{"imdb":"tt1375666"}}},
                {"status":"plantowatch","movie":{"title":"Dune","year":2021,"ids":{"imdb":"tt1160419"}}}
              ],
              "shows": [
                {
                  "status":"watching",
                  "last_watched_at":"2026-10-05T20:00:00Z",
                  "show":{"title":"Breaking Bad","year":2008,"ids":{"imdb":"tt0903747"}},
                  "seasons":[{"number":1,"episodes":[{"number":1},{"number":2}]}]
                }
              ]
            }
            """.trimIndent()
        )
        val res = TrackersCore.parseSimklAllItems(json)
        assertTrue("tt1375666" in res.watchedKeys)
        assertTrue("tt0903747:1:1" in res.watchedKeys)
        assertTrue("tt0903747:1:2" in res.watchedKeys)
        assertEquals(setOf("tt1160419"), res.watchlistIds)
        assertEquals(2, res.history.size)
        assertEquals("tt0903747", res.history[0].imdb) // newest first
        assertEquals(2, res.history[0].watchedEpisodes)
    }

    @Test
    fun parseMediaTrackerItemsExtractsSeenWatchlistAndIds() {
        val arr = JSONArray(
            """
            [
              {"id":42,"title":"Matrix","releaseDate":"1999-03-31","imdbId":"tt0133093","seen":true,"onWatchlist":false,"lastSeenAt":1700000000000},
              {"id":99,"title":"Blade Runner","releaseDate":"1982-06-25","imdbId":"tt0083658","seen":false,"onWatchlist":true}
            ]
            """.trimIndent()
        )
        val (data, ids) = TrackersCore.parseMediaTrackerItems(arr, series = false)
        assertEquals(setOf("tt0133093"), data.watchedKeys)
        assertEquals(setOf("tt0083658"), data.watchlistIds)
        assertEquals(42L, ids["tt0133093"])
        assertEquals(1999, data.history.single().year)
    }

    @Test
    fun parseWatcharrListHandlesFinishedWatchingAndPlanned() {
        val arr = JSONArray(
            """
            [
              {"status":"FINISHED","updatedAt":"2026-09-01T10:00:00Z","content":{"title":"Interstellar","type":"movie","release_date":"2014-11-05","imdbId":"tt0816692"}},
              {"status":"PLANNED","content":{"title":"Arrival","type":"movie","imdbId":"tt2543164"}}
            ]
            """.trimIndent()
        )
        val data = TrackersCore.parseWatcharrList(arr)
        assertEquals(setOf("tt0816692"), data.watchedKeys)
        assertEquals(setOf("tt2543164"), data.watchlistIds)
        assertEquals(2014, data.history.single().year)
    }

    @Test
    fun parseLetterboxdRssExtractsFilmsAndDates() {
        val rss = """
            <rss><channel>
              <item>
                <letterboxd:filmTitle>Spirited Away &amp; Friends</letterboxd:filmTitle>
                <letterboxd:filmYear>2001</letterboxd:filmYear>
                <letterboxd:watchedDate>2026-11-20</letterboxd:watchedDate>
              </item>
            </channel></rss>
        """.trimIndent()
        val entries = TrackersCore.parseLetterboxdRss(rss)
        assertEquals(1, entries.size)
        assertEquals("Spirited Away & Friends", entries[0].title)
        assertEquals(2001, entries[0].year)
        assertTrue(entries[0].watchedAt > 0L)
    }

    @Test
    fun jellyfinAndGenericWebhookPayloadsIncludeImdbAndCompletion() {
        val ep = MediaRef.of("tt0903747", "series", 2, 5, "Breaking Bad")!!
        val jf = TrackersCore.jellyfinWebhookPayload("stop", ep, 92.5)
        assertEquals("PlaybackStop", jf.getString("NotificationType"))
        assertEquals("Episode", jf.getString("ItemType"))
        assertEquals("tt0903747", jf.getString("Provider_imdb"))
        assertEquals(2, jf.getInt("SeasonNumber"))
        assertEquals(5, jf.getInt("EpisodeNumber"))
        assertTrue(jf.getBoolean("PlayedToCompletion"))

        val gen = TrackersCore.genericJsonPayload("pause", ep, 45.0, "0.3.1")
        assertEquals("pause", gen.getString("event"))
        assertEquals("tt0903747", gen.getString("imdbId"))
        assertEquals(false, gen.getBoolean("watched"))
    }

    @Test
    fun refusalsCountOncePerRetryPeriod() {
        val op = JSONObject()
        val wait = 300_000L
        // Ten writes in a row during an outage flush the queue ten times: one try.
        repeat(10) { assertEquals(false, TrackersCore.countRefusal(op, 1_000_000L + it, wait, 3)) }
        assertEquals(1, op.getInt("n"))
        assertEquals(false, TrackersCore.countRefusal(op, 1_000_000L + wait, wait, 3))
        assertEquals(true, TrackersCore.countRefusal(op, 1_000_000L + 2 * wait, wait, 3))
    }

    @Test
    fun previousHistoryOfAFailedTrackerIsKept() {
        val fresh = listOf(TraktHistoryItem("tt1", "movie", "One", 2000, 5L, 1))
        val before = listOf(TraktHistoryItem("tt1", "movie", "tt1", 0, 9L, 1), TraktHistoryItem("tt2", "series", "Two", 2001, 1L, 4))
        val merged = TrackersCore.mergeHistories(fresh, before)
        assertEquals(listOf("tt1", "tt2"), merged.map { it.imdb })
        assertEquals(TraktHistoryItem("tt1", "movie", "One", 2000, 9L, 1), merged[0])
    }
}
