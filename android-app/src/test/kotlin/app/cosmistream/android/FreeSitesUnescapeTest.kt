package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test

class FreeSitesUnescapeTest {
    // The previous regex implementation, as the reference.
    private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|#39|nbsp);""")
    private fun reference(s: String): String {
        if (s.indexOf('&') < 0) return s
        return ENTITY.replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos", "#39" -> "'"; "nbsp" -> " "
                else -> try {
                    val cp = if (e.startsWith("#x")) e.substring(2).toInt(16) else e.substring(1).toInt()
                    String(Character.toChars(cp))
                } catch (_: RuntimeException) { m.value }
            }
        }
    }

    @Test fun sameAsRegexVersion() {
        val cases = listOf(
            "", "plain", "a &amp; b", "&lt;b&gt;x&lt;/b&gt;", "&quot;q&quot; &apos;a&#39;", "x&nbsp;y",
            "&#65;&#x42;&#x1F600;", "&#X41;", "&#;", "&#x;", "&unknown;", "& alone", "&&amp;", "&amp",
            "trailing &", "&#99999999999;", "&#x110000;", "&;", "a&b&c;d", "&amp;amp;", "&#0065;",
            "{&quot;videos&quot;:{&quot;list&quot;:[{&quot;movie&quot;:{&quot;id&quot;:&quot;123&quot;}}]}}"
        )
        for (c in cases) assertEquals("input: $c", reference(c), FreeSites.unescape(c))
        val big = buildString { repeat(5000) { append("{&quot;k$it&quot;:&quot;v &amp; w&#39;&quot;} ") } }
        assertEquals(reference(big), FreeSites.unescape(big))
    }
}
