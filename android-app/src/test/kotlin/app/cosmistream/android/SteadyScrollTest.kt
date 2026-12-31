package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a page goes when its content changes ([SteadyScrollView]). */
class SteadyScrollTest {
    @Test fun staysWithWhatIsOnTheScreen() {
        assertEquals(900, SteadyScrollView.goal(before = 900, moved = 0, wanted = -1))
        assertEquals(1100, SteadyScrollView.goal(before = 900, moved = 200, wanted = -1))
        assertEquals(700, SteadyScrollView.goal(before = 900, moved = -200, wanted = -1))
    }

    @Test fun goesBackAfterThePageWasShort() {
        assertEquals(900, SteadyScrollView.goal(before = 300, moved = 0, wanted = 900))
    }
}
