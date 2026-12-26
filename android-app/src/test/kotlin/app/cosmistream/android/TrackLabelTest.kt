package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class TrackLabelTest {
    private fun label(lang: String?, title: String?, forced: Boolean = false): String {
        Locale.setDefault(Locale.ENGLISH)
        return MpvPlayer.trackLabel(1, lang, title, forced)
    }

    @Test fun titleLanguageCodes() {
        assertEquals("English · Full", label("eng", "en full"))
        assertEquals("English · SDH", label("eng", "en SDH"))
        assertEquals("Czech", label("cze", "cz forced", forced = true))
    }

    @Test fun contradictingTagIsShown() {
        assertEquals("English · Full (tagged Czech)", label("cze", "en full"))
    }

    @Test fun plainTitlesUnchanged() {
        assertEquals("English · Commentary", label("eng", "Commentary"))
        assertEquals("English", label("eng", "English"))
        assertEquals("SDH", label(null, "SDH"))
        assertEquals("Track 1", label(null, null))
    }
}
