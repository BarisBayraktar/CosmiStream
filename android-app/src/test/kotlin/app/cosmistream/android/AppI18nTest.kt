package app.cosmistream.android

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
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

    @Test
    fun episodesWithoutANameAreLabelledInTheAppLanguage() {
        AppI18n.useAssetsForTest { File(assetDir, it.substringAfterLast('/')).inputStream() }
        AppI18n.applyPref("tr", Locale.US)
        try {
            assertEquals("Bölüm 1", AppI18n.episodeLabel(1, "Episode 1"))
            assertEquals("Bölüm 3", AppI18n.episodeLabel(3, "Episode #1.3"))
            assertEquals("Bölüm 2", AppI18n.episodeLabel(2, ""))
            assertEquals("4. Episode IV", AppI18n.episodeLabel(4, "Episode IV"))
            assertEquals("1. Pilot", AppI18n.episodeLabel(1, "Pilot"))
        } finally {
            AppI18n.applyPref("en", Locale.US)
        }
    }

    private val assetDir = File("src/main/assets/i18n")

    @After
    fun dropAssets() = AppI18n.useAssetsForTest(null)

    private fun pairs(name: String): List<Pair<String, String>> = File(assetDir, name).readLines().mapNotNull { line ->
        val tab = line.indexOf('\t')
        if (tab <= 0 || line.startsWith("#")) null
        else line.substring(0, tab).unescape() to line.substring(tab + 1).unescape()
    }

    private fun String.unescape() = replace("\\n", "\n").replace("\\t", "\t")

    private val marker = Regex("""\{(\d+)\}""")

    /** The template matching as it was before the literal-pieces pre-check: every regex tried in turn. */
    private fun reference(lang: String): (String) -> String {
        val table = pairs("$lang.tsv").toMap()
        val templates = pairs("${lang}_templates.tsv")
            .sortedByDescending { (en, _) -> marker.replace(en, "").length }
            .mapNotNull { (en, tr) ->
                val markers = marker.findAll(en).map { it.groupValues[1] }.toList()
                if (markers.isEmpty()) return@mapNotNull null
                val parts = marker.split(en)
                val sb = StringBuilder("^")
                parts.forEachIndexed { i, p ->
                    if (p.isNotEmpty()) sb.append(Regex.escape(p))
                    if (i < parts.size - 1) sb.append("(.+?)")
                }
                Triple(Regex(sb.append('$').toString(), RegexOption.DOT_MATCHES_ALL), markers, tr)
            }
        return reference@{ english ->
            table[english]?.let { return@reference it }
            for ((regex, markers, tr) in templates) {
                val m = regex.matchEntire(english) ?: continue
                var out = tr
                m.groupValues.drop(1).forEachIndexed { i, value -> out = out.replace("{${markers[i]}}", table[value] ?: value) }
                return@reference out
            }
            english
        }
    }

    @Test
    fun templatesAndMissesComeOutAsWithEveryRegexTried() {
        val words = listOf("Zq", "Breaking Bad", "7", "1080p", "Kanal D HD", "a · b", "(2021)", "…", "v1.2", "x\ny", "🎬", " ")
        val random = java.util.Random(7)
        fun word() = words[random.nextInt(words.size)]
        val arbitrary = List(400) { List(1 + random.nextInt(6)) { word() }.joinToString(if (random.nextBoolean()) " " else "") }
        for (lang in listOf("de", "ja")) {
            val expected = reference(lang)
            // Strings built from the templates, and near misses of them.
            val built = pairs("${lang}_templates.tsv").flatMap { (en, _) ->
                val full = marker.replace(en) { "Zq${it.groupValues[1]}" }
                listOf(full, marker.replace(en, ""), "x$full", "${full}x", full.drop(1), full.dropLast(1))
            }
            val all = (arbitrary + built).filter { it.isNotEmpty() }
            // Without assets only the built-in tables answer, ahead of both template paths.
            AppI18n.useAssetsForTest(null)
            val builtIn = all.associateWith { AppI18n.translate(it, lang) }
            AppI18n.useAssetsForTest { File(assetDir, it).inputStream() }
            // Twice: the second pass comes from the cache.
            repeat(2) {
                for (s in all) {
                    val want = builtIn.getValue(s).takeIf { it != s } ?: expected(s)
                    assertEquals("$lang: $s", want, AppI18n.translate(s, lang))
                }
            }
        }
    }

    @Test
    fun turkishPatternsStillMatchBehindThePrefixCheck() {
        val cases = mapOf(
            "FEATURED · 1 / 5" to "ÖNE ÇIKAN  ·  1 / 5",
            "CosmiStream v1.2.3 is ready to install" to "CosmiStream v1.2.3 yüklemeye hazır",
            "CosmiStream v1.2.3 is up to date." to "CosmiStream v1.2.3 güncel.",
            "v1.2 available · Backup & Restore" to "v1.2 mevcut · Yedekle ve Geri Yükle",
            "v1.2 · Updates & Backup" to "v1.2 · Güncellemeler ve Yedekleme",
            "Play S1 E2" to "S1 B2 Oynat",
            "Season 3" to "Sezon 3",
            "Season 3 · 1/10 watched" to "Sezon 3 · 1/10 izlendi",
            "All (12)" to "Tümü (12)",
            "Loading streams from 2 add-on(s)…" to "2 eklentiden yayınlar yükleniyor…",
            "No streams from Zq for this title." to "Bu yapım için Zq kaynağında yayın bulunamadı.",
            "Searching Zq…" to "Zq aranıyor…",
            "Browse Zq" to "Zq içeriğine göz at",
            "Cast: Zq" to "Oyuncular: Zq",
            "Metadata: Zq · details from Cinemeta" to "Meta veri: Zq · Cinemeta detayları",
            "Latest in Zq" to "Zq — En Yeniler",
            "Followed titles (4)" to "Takip edilen yapımlar (4)",
            "2 add-on(s) · Refreshing…" to "2 eklenti · Yenileniyor…",
            "7 channels loaded" to "7 kanal yüklendi",
            "5m left" to "5 dk kaldı",
            "40% watched" to "%40 izlendi",
            "Next: Zq" to "Sonraki: Zq",
            "Popular This Week · Zq" to "Bu Hafta Popüler · Zq",
            "3 titles" to "3 yapım",
            "3 characters" to "3 karakter",
            "3 performances" to "3 gösteri",
            "3 stations" to "3 istasyon",
        )
        for ((en, tr) in cases) assertEquals(en, tr, AppI18n.translate(en, "tr"))
    }
}
