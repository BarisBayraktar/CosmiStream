package app.cosmistream.theme

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppThemeTest {
    @Test
    fun builtInPresetsAreValidAndUnique() {
        assertTrue(AppTheme.BUILT_IN.size >= 5)
        assertEquals(AppTheme.BUILT_IN.size, AppTheme.BUILT_IN.map { it.id }.toSet().size)
    }

    @Test
    fun jsonRoundTripPreservesCustomThemeAndClearsBuiltInFlag() {
        val sample = AppTheme.BUILT_IN.first().copy(id = "custom-sunset", name = "Sunset Gold", accentHex = "#F59E0B")
        val json = AppTheme.toJson(sample)
        val parsed = AppTheme.fromJson(json)
        assertEquals("custom-sunset", parsed.id)
        assertEquals("Sunset Gold", parsed.name)
        assertEquals("#F59E0B", parsed.accentHex)
        assertFalse(parsed.builtIn)
    }

    @Test
    fun rejectsInvalidHexColors() {
        assertFailsWith<IllegalArgumentException> {
            AppTheme.BUILT_IN.first().copy(accentHex = "gold")
        }
        assertFailsWith<IllegalArgumentException> {
            AppTheme.BUILT_IN.first().copy(backgroundHex = "#12345")
        }
    }
}
