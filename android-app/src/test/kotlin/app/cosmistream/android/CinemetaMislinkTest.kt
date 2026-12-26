package app.cosmistream.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemetaMislinkTest {
    @Test
    fun anotherTitleUnderTheIdIsMislinked() {
        // Cinemeta's tt0079499 carries a 2010 short; IMDb's tt0079499 is the 1979 RSC Macbeth.
        assertTrue(Cinemeta.isMislinked("Salesman Pete and the Amazing Stone from Outer Space!", 2010, "Macbeth", 1979))
    }

    @Test
    fun sameTitleOrCloseYearIsNot() {
        assertFalse(Cinemeta.isMislinked("A Performance of Macbeth", 1979, "Macbeth", 1979))
        assertFalse(Cinemeta.isMislinked("Macbeth", 1978, "Macbeth", 1979))
        // A localized / differently named entry with the right year stays.
        assertFalse(Cinemeta.isMislinked("Babam ve Oğlum", 2005, "My Father and My Son", 2005))
        assertFalse(Cinemeta.isMislinked("Amélie", 2001, "Le fabuleux destin d'Amélie Poulain", 2001))
        // Unknown years never count as a mismatch.
        assertFalse(Cinemeta.isMislinked("Something", 0, "Other", 1999))
    }
}
