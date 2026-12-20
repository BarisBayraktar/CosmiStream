package app.cosmistream.playback

import app.cosmistream.player.Player

data class PlaybackOverlaySnapshot(
    val skip: SkipOverlayState,
    val nextEpisode: NextEpisodeOverlayState,
    val shouldPrefetchNext: Boolean
)

/**
 * Coordinates Nuvio-style intro/recap/credits skipping and Up Next episode progression
 * against any [Player] implementation.
 */
class PlaybackAutomationCoordinator(
    private val player: Player,
    val skipController: SkipController = SkipController(),
    val nextEpisodeController: NextEpisodeController = NextEpisodeController()
) {
    fun prepareEpisode(
        segments: List<SkipSegment>,
        nextEpisode: EpisodeRef?
    ) {
        skipController.load(segments)
        nextEpisodeController.setNextEpisode(nextEpisode)
    }

    fun onProgress(
        positionMs: Long,
        durationMs: Long,
        clockMs: Long = positionMs
    ): PlaybackOverlaySnapshot {
        val creditsStart = skipController.creditsStartMs()
        val skipState = skipController.evaluate(positionMs)
        if (skipState is SkipOverlayState.AutoSkip) {
            player.seekTo(skipState.targetMs)
        }
        val nextState = nextEpisodeController.evaluate(
            positionMs = positionMs,
            durationMs = durationMs,
            creditsStartMs = creditsStart,
            clockMs = clockMs
        )
        val shouldPrefetch = nextEpisodeController.shouldPrefetch(
            positionMs = positionMs,
            durationMs = durationMs,
            creditsStartMs = creditsStart
        )
        // Avoid showing a redundant "Skip Credits" prompt while the Up Next card is already active.
        val resolvedSkip = if (
            skipState is SkipOverlayState.Prompt &&
            skipState.segment.type == SkipSegmentType.CREDITS &&
            nextState is NextEpisodeOverlayState.UpNext
        ) {
            SkipOverlayState.Hidden
        } else {
            skipState
        }
        return PlaybackOverlaySnapshot(
            skip = resolvedSkip,
            nextEpisode = nextState,
            shouldPrefetchNext = shouldPrefetch
        )
    }

    fun skipSegment(segment: SkipSegment) {
        skipController.markSkipped(segment)
        player.seekTo(segment.endMs)
    }

    fun dismissSkip(segment: SkipSegment) {
        skipController.dismiss(segment)
    }

    fun cancelNextEpisode() {
        nextEpisodeController.cancel()
    }

    fun triggerNextEpisodeNow(): NextEpisodeOverlayState =
        nextEpisodeController.playNow()
}
