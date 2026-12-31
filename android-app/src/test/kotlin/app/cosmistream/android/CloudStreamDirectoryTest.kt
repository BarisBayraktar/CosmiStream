package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudStreamDirectoryTest {
    @Test fun readsTheWikiList() {
        val l = CloudStreamDirectory.parse(listOf(
            "== Official ==", "=== Own ===", "{{Extensions list/install|cloudstreamrepo://a.example/own/repo.json}}",
            "== Repository loader ==", "=== All ===", "{{Extensions list/install|cloudstreamrepo://a.example/all/repo.json}}",
            "== Global ==", "=== First [[X|Repo]] ===", "{{Extensions list/badge|https://a.example/plugins.json}}",
            "{{Extensions list/install|cloudstreamrepo://a.example/one/repo.json}} {{Extensions list/last updated|x}}",
            "=== Again ===", "{{Extensions list/install|cloudstreamrepo://a.example/one/repo.json}}",
            "=== Plain http ===", "{{Extensions list/install|http://a.example/two/repo.json}}",
            "== Regional ==", "=== Arabic — <span lang=\"ar\">''عربي''</span> ===",
            "{{Extensions list/install|cloudstreamrepo://b.example/ar/main/repo.json}}",
            "== Repositories with anti-features ==", "=== Bad ===", "{{Extensions list/install|cloudstreamrepo://c.example/r.json}}"
        ).joinToString("\n"))
        assertEquals(listOf("First Repo", "Arabic — عربي", "Bad"), l.map { it.name })
        assertEquals("https://a.example/one/repo.json", l[0].url)
        assertEquals("ar · b.example", l[1].origin)
        assertEquals(listOf(false, false, true), l.map { it.warned })
        assertTrue(CloudStreamDirectory.parse("nothing").isEmpty())
        val d = CloudStreamDirectory.describe(l[0], """{"name":"x","description":"Two\n lines","iconUrl":"https://a.example/i.png"}""")
        assertEquals("Two lines", d.description)
        assertEquals("https://a.example/i.png", d.icon)
        assertEquals("First Repo", d.name)
        assertEquals("", CloudStreamDirectory.describe(l[0], """{"iconUrl":"http://a.example/i.png"}""").icon)
        assertEquals(l[0], CloudStreamDirectory.describe(l[0], "<html>"))
        assertTrue(d.matches("TWO") && !d.matches("three"))
    }
}
