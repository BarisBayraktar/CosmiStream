package app.cosmistream.model

enum class MediaType { MOVIE, EPISODE, SHOW }

data class MediaId(val trakt: Long? = null, val tmdb: Long? = null, val imdb: String? = null)
data class MediaItem(val id: MediaId, val type: MediaType, val title: String, val year: Int? = null)
data class PlaybackState(val item: MediaItem, val positionMs: Long, val durationMs: Long, val playing: Boolean)
data class CalendarEntry(val item: MediaItem, val startsAtEpochMs: Long)
