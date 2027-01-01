package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTitlesTest {
    @Test
    fun dropsTheNoteThatTellsArticlesApart() {
        assertEquals("Attack on Titan", MultiLangTitles.withoutNote("Attack on Titan (TV serisi)"))
        assertEquals("Arka Sokaklar", MultiLangTitles.withoutNote(" Arka Sokaklar "))
        assertEquals("(500) Days of Summer", MultiLangTitles.withoutNote("(500) Days of Summer"))
        assertEquals("(Untitled)", MultiLangTitles.withoutNote("(Untitled)"))
    }

    @Test
    fun onlyImdbTitlesInAnotherLanguageAreLookedUp() {
        assertTrue(LocalTitles.applies("tt0845088", "tr"))
        assertFalse(LocalTitles.applies("tt0845088", "en"))
        assertFalse(LocalTitles.applies("tt0845088", ""))
        assertFalse(LocalTitles.applies("site:x", "tr"))
    }

    @Test
    fun knownTitlesArePerLanguage() {
        LocalTitles.put("tt0000001", "tr", "Arka Sokaklar")
        assertEquals("Arka Sokaklar", LocalTitles.cached("tt0000001", "tr"))
        assertNull(LocalTitles.cached("tt0000001", "de"))
        assertNull(LocalTitles.cached("tt0000001", "en"))
    }
}
