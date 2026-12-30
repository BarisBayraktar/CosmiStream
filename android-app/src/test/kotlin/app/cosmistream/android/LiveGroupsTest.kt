package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveGroupsTest {
    @Test fun countsByNameWithoutRegardToCase() {
        val counts = LiveGroups.count(sequenceOf("sports", "News", "", "News", "Arts"))
        assertEquals(listOf("Arts", "Live", "News", "sports"), counts.keys.toList())
        assertEquals(2, counts["News"])
        assertEquals(1, counts["Live"])
    }
}
