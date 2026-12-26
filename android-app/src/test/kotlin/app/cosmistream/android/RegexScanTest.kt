package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Test

class RegexScanTest {
    private fun same(re: Regex, input: String) {
        val expected = re.findAll(input).map { Triple(it.value, it.range, it.groupValues) }.toList()
        val actual = re.scan(input).map { Triple(it.value, it.range, it.groupValues) }.toList()
        assertEquals("pattern ${re.pattern}", expected, actual)
        if (re.toPattern().matcher("").groupCount() >= 1) {
            assertEquals(re.findAll(input).map { it.groups[1]?.value }.toList(), re.scan(input).map { it.groups[1]?.value }.toList())
        }
    }

    @Test fun matchesLikeFindAll() {
        val xml = buildString {
            repeat(200) { i -> append("<addon id=\"plugin.video.a$i\" version=\"1.$i\">\n<summary lang=\"en\">S$i</summary>\n</addon>\n") }
        }
        same(Regex("""<addon\s+([^>]+)>(.*?)</addon>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), xml)
        same(Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')"""), "a=\"1\" b='2' c=\"\"")
        same(Regex("""x*"""), "axxbx")            // empty matches
        same(Regex("""(\d+)?-"""), "1-2-x-")       // optional group missing
        same(Regex("""<a href="([^"]+)">(.*?)</a>"""), "<p><a href=\"/1\">One</a> <a href=\"/2\">Two</a></p>")
        same(Regex("nothing"), "none here")
    }
}
