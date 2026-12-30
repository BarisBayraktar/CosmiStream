package app.cosmistream.android

/**
 * Which episode comes next: for Continue Watching after an episode is finished, and for the episode a series page
 * opens on. Specials (season 0) never come into a regular run; within the specials the next special follows.
 */
internal object NextEpisode {
    private val order = compareBy<CinemetaVideo>({ it.season }, { it.episode })

    /** Epoch ms of an ISO-8601 release time or date, or null. */
    fun releaseMs(released: String?): Long? {
        if (released.isNullOrBlank()) return null
        return runCatching { java.time.OffsetDateTime.parse(released).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.Instant.parse(released).toEpochMilli() }.getOrNull()
            ?: runCatching {
                java.time.LocalDate.parse(released.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull()
    }

    /** Out already. An episode without a date counts as out (add-ons often give none). */
    fun isReleased(v: CinemetaVideo, now: Long): Boolean = (releaseMs(v.released) ?: 0L) <= now

    private fun run(videos: List<CinemetaVideo>, season: Int): List<CinemetaVideo> =
        videos.filter { (it.season == 0) == (season == 0) }.sortedWith(order)

    /**
     * The episode to watch after S[season]E[episode]: the first one after it that isn't watched. It may be one that
     * isn't out yet (see [isReleased]); null when the series has nothing more.
     */
    fun after(videos: List<CinemetaVideo>, season: Int, episode: Int, watched: (CinemetaVideo) -> Boolean): CinemetaVideo? =
        run(videos, season).firstOrNull { (it.season > season || (it.season == season && it.episode > episode)) && !watched(it) }

    /**
     * The episode a series page opens on without a resume point: the first released unwatched one after the last
     * watched; the first released one when nothing was watched; the last watched when nothing follows it.
     */
    fun select(videos: List<CinemetaVideo>, now: Long, watched: (CinemetaVideo) -> Boolean): CinemetaVideo? {
        val sorted = videos.sortedWith(order)
        val regular = sorted.filter { it.season > 0 }.ifEmpty { sorted }
        val last = regular.lastOrNull(watched) ?: return regular.firstOrNull()
        return regular.firstOrNull { order.compare(it, last) > 0 && isReleased(it, now) && !watched(it) } ?: last
    }
}
