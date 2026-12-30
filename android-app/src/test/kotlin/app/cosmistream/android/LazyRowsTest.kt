package app.cosmistream.android

import app.cosmistream.android.LazyRows.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class LazyRowsTest {
    @Test
    fun rowsAreBuiltNearTheScreenAndDroppedFarFromIt() {
        assertEquals(Action.NOW, LazyRows.action(-100, 50, 1000))
        assertEquals(Action.BUILD, LazyRows.action(1500, 1800, 1000))
        assertEquals(Action.BUILD, LazyRows.action(-900, -500, 1000))
        assertEquals(Action.KEEP, LazyRows.action(3000, 3300, 1000))
        assertEquals(Action.DROP, LazyRows.action(4500, 4800, 1000))
        assertEquals(Action.DROP, LazyRows.action(-5000, -4700, 1000))
    }
}
