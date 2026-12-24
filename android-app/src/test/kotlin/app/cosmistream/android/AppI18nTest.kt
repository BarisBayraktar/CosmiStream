package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppI18nTest {

    @Test
    fun detectsDeviceLanguageAndFallsBackToEnglish() {
        assertEquals("tr", AppI18n.resolveLanguageCode(Locale("tr", "TR")))
        assertEquals("de", AppI18n.resolveLanguageCode(Locale("de", "AT")))
        assertEquals("es", AppI18n.resolveLanguageCode(Locale("es", "MX")))
        assertEquals("fr", AppI18n.resolveLanguageCode(Locale("fr", "CA")))
        assertEquals("pt", AppI18n.resolveLanguageCode(Locale("pt", "PT")))
        assertEquals("ja", AppI18n.resolveLanguageCode(Locale.JAPAN))
        assertEquals("en", AppI18n.resolveLanguageCode(Locale("sv", "SE")))
    }

    @Test
    fun resolvesAutoVersusExplicitPreference() {
        val tr = Locale("tr", "TR")
        assertEquals("tr", AppI18n.resolveEffectiveCode(null, tr))
        assertEquals("tr", AppI18n.resolveEffectiveCode("auto", tr))
        assertEquals("de", AppI18n.resolveEffectiveCode("de", tr))
        assertEquals("en", AppI18n.resolveEffectiveCode("en", tr))
    }

    @Test
    fun mapsDeviceLocaleToMetadataLanguageTag() {
        assertEquals("tr-TR", AppI18n.defaultMetadataLanguage(Locale("tr", "TR")))
        assertEquals("de-DE", AppI18n.defaultMetadataLanguage(Locale("de", "CH")))
        assertEquals("pt-BR", AppI18n.defaultMetadataLanguage(Locale("pt", "PT")))
        assertEquals("en-US", AppI18n.defaultMetadataLanguage(Locale("sv", "SE")))
    }

    @Test
    fun translatesKnownKeysAndPreservesUnknownStrings() {
        assertEquals("Kütüphane", AppI18n.translate("Library", "tr"))
        assertEquals("Takipçiler", AppI18n.translate("Trackers", "tr"))
        assertEquals("Mediathek", AppI18n.translate("Library", "de"))
        assertEquals("Tracker", AppI18n.translate("Trackers", "de"))
        assertEquals("Library", AppI18n.translate("Library", "en"))
        // Movie titles / user content not in UI tables are never altered
        assertEquals("Breaking Bad", AppI18n.translate("Breaking Bad", "tr"))
    }
}
