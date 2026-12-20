package app.cosmistream.playback

import app.cosmistream.model.MediaId
import kotlin.math.ceil

data class EpisodeRef(
    val showId: MediaId,
    val showTitle: String,
    val season: Int,
    val episode: Int,
    val title: String? = null,
    val overview: String? = null,
    val thumbnailUrl: String? = null,
    val runtimeMs: Long? = null
) {
    init {
        require(season >= 0) { "season must be non-negative" }
        require(episode >= 1) { "episode must be >= 1" }
    }

    fun code(): String = "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"

    fun displayTitle(): String =
        if (!title.isNullOrBlank()) "${code()} · $title" else code()
}

data class NextEpisodeConfig(
    val autoPlayEnabled: Boolean = true,
    val countdownSeconds: Int = 10,
    val fallbackTriggerRemainingMs: Long = 90_000L,
    val triggerAtProgressRatio: Double = 0.92,
    val prefetchAheadMs: Long = 120_000L
) {
    init {
        require(countdownSeconds >= 1) { "countdownSeconds must be >= 1" }
        require(fallbackTriggerRemainingMs >= 0L) { "fallbackTriggerRemainingMs must be >= 0" }
        require(triggerAtProgressRatio in 0.5..1.0) { "triggerAtProgressRatio must be in 0.5..1.0" }
        require(prefetchAheadMs >= 0L) { "prefetchAheadMs must be >= 0" }
    }
}

interface EpisodeCatalog {
    suspend fun nextEpisode(current: EpisodeRef): EpisodeRef?
}

/**
 * Resolves the next episode across episodes and seasons from an ordered episode list.
 */
class SequentialEpisodeCatalog(episodes: List<EpisodeRef>) : EpisodeCatalog {
    private val ordered: List<EpisodeRef> = episodes.sortedWith(
        compareBy<EpisodeRef> { it.season }.thenBy { it.episode }
    )

    override suspend fun nextEpisode(current: EpisodeRef): EpisodeRef? {
        val idx = ordered.indexOfFirst { it.season == current.season && it.episode == current.episode }
        if (idx >= 0) {
            return ordered.getOrNull(idx + 1)
        }
        return ordered.firstOrNull {
            it.season > current.season || (it.season == current.season && it.episode > current.episode)
        }
    }
}

sealed interface NextEpisodeOverlayState {
    data object Hidden : NextEpisodeOverlayState
    data class UpNext(
        val next: EpisodeRef,
        val secondsRemaining: Int?,
        val autoPlay: Boolean
    ) : NextEpisodeOverlayState
    data class TriggerPlay(val next: EpisodeRef) : NextEpisodeOverlayState
}

/**
 * Drives Nuvio-style "Up Next" overlay and auto-play countdown when credits begin
 * or playback nears the end of an episode.
 */
class NextEpisodeController(
    private var config: NextEpisodeConfig = NextEpisodeConfig()
) {
    private var nextEpisode: EpisodeRef? = null
    private var cancelled: Boolean = false
    private var triggered: Boolean = false
    private var countdownStartedAtMs: Long? = null

    fun setNextEpisode(next: EpisodeRef?) {
        nextEpisode = next
        cancelled = false
        triggered = false
        countdownStartedAtMs = null
    }

    fun updateConfig(newConfig: NextEpisodeConfig) {
        config = newConfig
    }

    fun cancel() {
        cancelled = true
        countdownStartedAtMs = null
    }

    fun playNow(): NextEpisodeOverlayState {
        val next = nextEpisode ?: return NextEpisodeOverlayState.Hidden
        triggered = true
        return NextEpisodeOverlayState.TriggerPlay(next)
    }

    fun shouldPrefetch(
        positionMs: Long,
        durationMs: Long,
        creditsStartMs: Long? = null
    ): Boolean {
        if (nextEpisode == null || cancelled || triggered || durationMs <= 0L) return false
        val triggerPoint = resolveTriggerPointMs(durationMs, creditsStartMs)
        return positionMs >= (triggerPoint - config.prefetchAheadMs).coerceAtLeast(0L)
    }

    fun evaluate(
        positionMs: Long,
        durationMs: Long,
        creditsStartMs: Long? = null,
        clockMs: Long = positionMs
    ): NextEpisodeOverlayState {
        val next = nextEpisode ?: return NextEpisodeOverlayState.Hidden
        if (cancelled || triggered || durationMs <= 0L) return NextEpisodeOverlayState.Hidden

        val triggerPoint = resolveTriggerPointMs(durationMs, creditsStartMs)
        val atEnd = positionMs >= durationMs
        val inTriggerWindow = positionMs >= triggerPoint

        if (!inTriggerWindow && !atEnd) {
            // User scrubbed back before the Up Next window: reset countdown.
            countdownStartedAtMs = null
            return NextEpisodeOverlayState.Hidden
        }

        if (!config.autoPlayEnabled) {
            return NextEpisodeOverlayState.UpNext(
                next = next,
                secondsRemaining = null,
                autoPlay = false
            )
        }

        val startedAt = countdownStartedAtMs ?: clockMs.also { countdownStartedAtMs = it }
        val elapsedMs = (clockMs - startedAt).coerceAtLeast(0L)
        val totalMs = config.countdownSeconds * 1000L
        val remainingMs = totalMs - elapsedMs

        if (remainingMs <= 0L || atEnd) {
            triggered = true
            return NextEpisodeOverlayState.TriggerPlay(next)
        }

        val remainingSec = ceil(remainingMs / 1000.0).toInt().coerceAtLeast(1)
        return NextEpisodeOverlayState.UpNext(
            next = next,
            secondsRemaining = remainingSec,
            autoPlay = true
        )
    }

    internal fun resolveTriggerPointMs(durationMs: Long, creditsStartMs: Long?): Long {
        if (creditsStartMs != null && creditsStartMs in 1L until durationMs) {
            return creditsStartMs
        }
        val byRemaining = (durationMs - config.fallbackTriggerRemainingMs).coerceAtLeast(0L)
        val byRatio = (durationMs * config.triggerAtProgressRatio).toLong()
        return maxOf(byRemaining, byRatio)
    }
}
