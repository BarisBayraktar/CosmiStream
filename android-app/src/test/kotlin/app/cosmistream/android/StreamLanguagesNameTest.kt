package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class StreamLanguagesNameTest {
    // The previous lookup (ICU / JDK names asked on every call), as the reference.
    private val FIRST_SPLIT = Regex("""[\s(_,/-]+""")
    private val CODE = Regex("[A-Za-z]{2,3}")
    private fun reference(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val t = raw.trim()
        val first = t.split(FIRST_SPLIT).firstOrNull().orEmpty()
        if (CODE.matches(first)) {
            val n = Locale.forLanguageTag(first.lowercase(Locale.ROOT)).getDisplayLanguage(Locale.ENGLISH)
            if (!n.isNullOrBlank() && !n.equals(first, ignoreCase = true)) return n
        }
        val low = t.lowercase(Locale.ROOT)
        for (l in Locale.getAvailableLocales()) {
            val own = l.getDisplayLanguage(l)
            if (own.isNotBlank() && low.startsWith(own.lowercase(Locale.ROOT))) return l.getDisplayLanguage(Locale.ENGLISH).ifBlank { null }
            val en = l.getDisplayLanguage(Locale.ENGLISH)
            if (en.isNotBlank() && low.startsWith(en.lowercase(Locale.ROOT))) return en
        }
        return null
    }

    @Test fun sameAsBefore() {
        val inputs = listOf(null, "", " ", "tr", "tur", "TR", "en", "eng", "pt-BR", "zh_CN", "Türkçe", "Turkish",
            "Turkish (forced)", "Español", "Deutsch", "français", "русский", "日本語", "العربية", "English SDH",
            "Altyazı", "Dublaj", "xx", "Unknown", "Multi", "es-419", "Portuguese (Brazil)", "Ελληνικά", "ไทย", "hi")
        for (i in inputs) {
            assertEquals("input: $i", reference(i), StreamLanguages.languageName(i))
            assertEquals("cached input: $i", reference(i), StreamLanguages.languageName(i)) // second call: from the cache
        }
    }
}
