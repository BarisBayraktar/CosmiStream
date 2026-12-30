package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextEpisodeTest {
    private val now = NextEpisode.releaseMs("2025-06-01T00:00:00.000Z")!!

    private fun video(season: Int, episode: Int, released: String = "2024-01-01T00:00:00.000Z") =
        CinemetaVideo("tt1:$season:$episode", season, episode, "E$episode", released, "", "")

    private val videos = listOf(video(0, 1), video(1, 1), video(1, 2), video(2, 1, "2027-01-01T00:00:00.000Z"))

    private fun key(v: CinemetaVideo?) = v?.let { it.season to it.episode }

    @Test fun nextFollowsSeasonOrderAndSkipsSpecials() {
        assertEquals(1 to 2, key(NextEpisode.after(videos, 1, 1) { false }))
        assertEquals(2 to 1, key(NextEpisode.after(videos, 1, 2) { false }))
        assertNull(NextEpisode.after(videos, 2, 1) { false })
    }

    @Test fun watchedEpisodesAreSkipped() {
        assertEquals(2 to 1, key(NextEpisode.after(videos, 1, 1) { it.season == 1 && it.episode == 2 }))
    }

    @Test fun selectionIsTheFirstUnwatchedReleasedEpisode() {
        assertEquals(1 to 1, key(NextEpisode.select(videos, now) { false }))
        assertEquals(1 to 2, key(NextEpisode.select(videos, now) { it.season == 1 && it.episode == 1 }))
        // The next one isn't out yet: stay on the last watched.
        assertEquals(1 to 2, key(NextEpisode.select(videos, now) { it.season == 1 }))
    }
}
