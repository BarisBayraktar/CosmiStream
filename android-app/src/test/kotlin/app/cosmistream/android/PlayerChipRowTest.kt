package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerChipRowTest {
    /** Four buttons of 100, "More" of 50; the third is given up first, then from the end. */
    private fun fit(room: Int) =
        PlayerChipRow.fit(listOf(100, 100, 100, 100), listOf(2, 3, 1, 0), 50, room, roomy = 14, tight = 9, roomyGap = 6, tightGap = 3)

    @Test fun roomyThenTightThenMore() {
        assertEquals(PlayerChipRow.Plan(false, emptySet()), fit(530))
        assertEquals(PlayerChipRow.Plan(true, emptySet()), fit(529))
        assertEquals(PlayerChipRow.Plan(true, emptySet()), fit(481))
        assertEquals(PlayerChipRow.Plan(false, setOf(2)), fit(480))
        assertEquals(PlayerChipRow.Plan(true, setOf(2)), fit(479))
        assertEquals(PlayerChipRow.Plan(true, setOf(2)), fit(431))
        assertEquals(PlayerChipRow.Plan(false, setOf(2, 3)), fit(430))
        assertEquals(PlayerChipRow.Plan(false, setOf(0, 1, 2, 3)), fit(100))
    }

    @Test fun atMostSoManyButtons() {
        fun five(max: Int, room: Int = 2000) =
            PlayerChipRow.fit(List(5) { 100 }, listOf(4, 3, 2, 1, 0), 50, room, roomy = 14, tight = 9, roomyGap = 6, tightGap = 3, max = max)
        assertEquals(PlayerChipRow.Plan(false, emptySet()), five(5))
        // "More" takes a place of its own.
        assertEquals(PlayerChipRow.Plan(false, setOf(4, 3)), five(4))
        assertEquals(PlayerChipRow.Plan(true, setOf(4, 3, 2)), five(4, 320))
    }
}
