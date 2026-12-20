package app.cosmistream.playback

import app.cosmistream.model.MediaId
import app.cosmistream.player.Player
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackAutomationTest {

    private class RecordingPlayer : Player {
        val seeks = mutableListOf<Long>()
        override fun open(uri: String) {}
        override fun play() {}
        override fun pause() {}
        override fun seekTo(ms: Long) { seeks += ms }
        override fun stop() {}
    }

    private val showId = MediaId(imdb = "tt0944947")
    private val ep1 = EpisodeRef(showId, "Demo Show", 1, 1, "Pilot")
    private val ep2 = EpisodeRef(showId, "Demo Show", 1, 2, "Second Episode")
    private val epS2 = EpisodeRef(showId, "Demo Show", 2, 1, "Season Two")

    @Test
    fun chapterExtractorIdentifiesIntroRecapCreditsAndPreview() {
        val chapters = listOf(
            MediaChapter("Previously On", 0L, 30_000L),
            MediaChapter("Opening", 30_000L, 120_000L),
            MediaChapter("Act 1", 120_000L, 1_200_000L),
            MediaChapter("End Credits", 1_200_000L, 1_290_000L),
            MediaChapter("Next Episode Preview", 1_290_000L, 1_320_000L)
        )
        val segs = ChapterSkipExtractor.fromChapters(chapters)
        assertEquals(
            listOf(
                SkipSegmentType.RECAP,
                SkipSegmentType.INTRO,
                SkipSegmentType.CREDITS,
                SkipSegmentType.PREVIEW
            ),
            segs.map { it.type }
        )
    }

    @Test
    fun skipControllerSupportsPromptDismissAndSingleShotAutoSkip() {
        val intro = SkipSegment(SkipSegmentType.INTRO, 10_000L, 90_000L, "introdb")
        val ctrl = SkipController(SkipPreferences(intro = SkipBehavior.PROMPT))
        ctrl.load(listOf(intro))

        assertEquals(SkipOverlayState.Hidden, ctrl.evaluate(5_000L))
        val prompt = assertIs<SkipOverlayState.Prompt>(ctrl.evaluate(15_000L))
        assertEquals("Skip Intro", prompt.label)

        ctrl.dismiss(intro)
        assertEquals(SkipOverlayState.Hidden, ctrl.evaluate(20_000L))

        val autoCtrl = SkipController(SkipPreferences(intro = SkipBehavior.AUTO_SKIP))
        autoCtrl.load(listOf(intro))
        val auto = assertIs<SkipOverlayState.AutoSkip>(autoCtrl.evaluate(12_000L))
        assertEquals(90_000L, auto.targetMs)
        // Re-evaluating inside the same segment does not loop infinitely
        assertEquals(SkipOverlayState.Hidden, autoCtrl.evaluate(15_000L))
    }

    @Test
    fun sequentialEpisodeCatalogAdvancesWithinAndAcrossSeasons() = runTest {
        val catalog = SequentialEpisodeCatalog(listOf(epS2, ep1, ep2))
        assertEquals(ep2, catalog.nextEpisode(ep1))
        assertEquals(epS2, catalog.nextEpisode(ep2))
        assertNull(catalog.nextEpisode(epS2))
    }

    @Test
    fun nextEpisodeControllerTriggersOnCreditsCountsDownAndSupportsCancel() {
        val ctrl = NextEpisodeController(
            NextEpisodeConfig(autoPlayEnabled = true, countdownSeconds = 10, prefetchAheadMs = 60_000L)
        )
        ctrl.setNextEpisode(ep2)

        val duration = 1_800_000L // 30 min
        val creditsStart = 1_710_000L // 28:30

        assertFalse(ctrl.shouldPrefetch(1_500_000L, duration, creditsStart))
        assertTrue(ctrl.shouldPrefetch(1_660_000L, duration, creditsStart))
        assertEquals(NextEpisodeOverlayState.Hidden, ctrl.evaluate(1_660_000L, duration, creditsStart))

        val first = assertIs<NextEpisodeOverlayState.UpNext>(
            ctrl.evaluate(1_710_000L, duration, creditsStart, clockMs = 1_710_000L)
        )
        assertEquals(10, first.secondsRemaining)
        assertEquals("S01E02 · Second Episode", first.next.displayTitle())

        val mid = assertIs<NextEpisodeOverlayState.UpNext>(
            ctrl.evaluate(1_714_000L, duration, creditsStart, clockMs = 1_714_000L)
        )
        assertEquals(6, mid.secondsRemaining)

        val trigger = assertIs<NextEpisodeOverlayState.TriggerPlay>(
            ctrl.evaluate(1_720_000L, duration, creditsStart, clockMs = 1_720_000L)
        )
        assertEquals(ep2, trigger.next)

        // Reset and test cancel
        ctrl.setNextEpisode(ep2)
        assertIs<NextEpisodeOverlayState.UpNext>(ctrl.evaluate(1_710_000L, duration, creditsStart))
        ctrl.cancel()
        assertEquals(NextEpisodeOverlayState.Hidden, ctrl.evaluate(1_715_000L, duration, creditsStart))
    }

    @Test
    fun coordinatorAutoSkipsIntroAndHidesSkipCreditsWhenUpNextIsVisible() {
        val player = RecordingPlayer()
        val coordinator = PlaybackAutomationCoordinator(
            player = player,
            skipController = SkipController(SkipPreferences(intro = SkipBehavior.AUTO_SKIP, credits = SkipBehavior.PROMPT)),
            nextEpisodeController = NextEpisodeController(NextEpisodeConfig(countdownSeconds = 10))
        )
        coordinator.prepareEpisode(
            segments = listOf(
                SkipSegment(SkipSegmentType.INTRO, 5_000L, 65_000L, "introdb"),
                SkipSegment(SkipSegmentType.CREDITS, 1_200_000L, 1_260_000L, "introdb")
            ),
            nextEpisode = ep2
        )

        val duringIntro = coordinator.onProgress(10_000L, 1_260_000L)
        assertIs<SkipOverlayState.AutoSkip>(duringIntro.skip)
        assertEquals(listOf(65_000L), player.seeks)

        val duringCredits = coordinator.onProgress(1_205_000L, 1_260_000L)
        assertEquals(SkipOverlayState.Hidden, duringCredits.skip)
        assertIs<NextEpisodeOverlayState.UpNext>(duringCredits.nextEpisode)
    }

    @Test
    fun compositeProviderIsolatesFailingProvidersAndDeduplicatesOverlaps() = runTest {
        val failing = object : SkipSegmentProvider {
            override val id = "broken"
            override suspend fun segments(imdbId: String, season: Int, episode: Int): List<SkipSegment> =
                error("network down")
        }
        val primary = object : SkipSegmentProvider {
            override val id = "introdb"
            override suspend fun segments(imdbId: String, season: Int, episode: Int) =
                listOf(SkipSegment(SkipSegmentType.INTRO, 10_000L, 80_000L, "introdb"))
        }
        val fallback = object : SkipSegmentProvider {
            override val id = "chapters"
            override suspend fun segments(imdbId: String, season: Int, episode: Int) = listOf(
                SkipSegment(SkipSegmentType.INTRO, 12_000L, 82_000L, "chapters"),
                SkipSegment(SkipSegmentType.CREDITS, 1_200_000L, 1_260_000L, "chapters")
            )
        }

        val merged = CompositeSkipSegmentProvider(listOf(failing, primary, fallback))
            .segments("tt0944947", 1, 1)
        assertEquals(2, merged.size)
        assertEquals("introdb", merged[0].source)
        assertEquals("chapters", merged[1].source)
    }
}
