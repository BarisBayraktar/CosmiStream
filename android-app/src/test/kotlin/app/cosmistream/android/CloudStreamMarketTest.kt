package app.cosmistream.android

import app.cosmistream.android.cs.CsRepos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CloudStreamMarketTest {

    private val official = CloudStreamMarket.Source("CloudStream", listOf(CloudStreamMarket.OFFICIAL_URL), official = true)
    private val mine = CloudStreamMarket.Source("Mine", listOf("https://mine.example/plugins.json"))

    private fun plugin(
        internalName: String,
        repo: String,
        version: Int = 1,
        name: String = internalName,
        types: List<String> = listOf("Movie"),
        language: String = "en",
        description: String = "",
    ): CsRepos.Plugin = CsRepos.createPlugin(internalName, name, description, version,
        "https://${repo.lowercase()}.example/builds/$internalName.cs3", "", language, types, 1, repo)

    @Test
    fun sourcesAreTheEnabledRepositoriesThenTheOfficialList() {
        val sources = CloudStreamMarket.sources(listOf(
            CsRepos.createRepo("https://a.example/repo.json", "A", "", listOf("https://a.example/p.json"), true),
            CsRepos.createRepo("https://b.example/repo.json", "B", "", listOf("https://b.example/p.json"), false),
        ))
        assertEquals(listOf("A", "CloudStream"), sources.map { it.name })
        assertTrue(sources.last().official)
        assertEquals(listOf(CloudStreamMarket.OFFICIAL_URL), sources.last().lists)
    }

    @Test
    fun usersRepositoriesWinDuplicates() {
        val items = CloudStreamMarket.merge(listOf(
            mine to listOf(plugin("Alpha", "Mine")),
            official to listOf(plugin("alpha", "CloudStream", version = 9), plugin("Beta", "CloudStream")),
        ), emptyList())
        assertEquals(listOf("Alpha", "Beta"), items.map { it.plugin.internalName })
        assertEquals("Mine", items[0].plugin.repoName)
        assertFalse(items[0].official)
        assertTrue(items[1].official)
    }

    @Test
    fun installedPluginKeepsTheEntryItCameFrom() {
        val installed = plugin("Alpha", "CloudStream", version = 2)
        val items = CloudStreamMarket.merge(listOf(
            mine to listOf(plugin("Alpha", "Mine", version = 7)),
            official to listOf(plugin("Alpha", "CloudStream", version = 3)),
        ), listOf(installed))
        assertEquals("CloudStream", items.single().plugin.repoName)
        assertTrue(CloudStreamMarket.updateAvailable(items.single().plugin, installed))
    }

    @Test
    fun updateOnlyForANewerVersionFromTheSameSource() {
        val installed = plugin("Alpha", "Mine", version = 3)
        assertTrue(CloudStreamMarket.updateAvailable(plugin("Alpha", "Mine", version = 4), installed))
        assertFalse(CloudStreamMarket.updateAvailable(plugin("Alpha", "Mine", version = 3), installed))
        assertFalse(CloudStreamMarket.updateAvailable(plugin("Alpha", "Mine", version = 2), installed))
        assertFalse(CloudStreamMarket.updateAvailable(plugin("Alpha", "Other", version = 40), installed))
        assertFalse(CloudStreamMarket.updateAvailable(plugin("Alpha", "Mine", version = 4), null))
    }

    @Test
    fun renamedRepositoryIsRecognisedByItsDownloadFolder() {
        val installed = plugin("Alpha", "Mine")
        val renamed = CsRepos.createPlugin("Alpha", "Alpha", "", 2, installed.url, "", "en", emptyList(), 1, "Renamed")
        assertTrue(CloudStreamMarket.updateAvailable(renamed, installed))
    }

    private fun at(url: String, version: Int = 1, repo: String = "R") =
        CsRepos.createPlugin("Alpha", "Alpha", "", version, url, "", "en", emptyList(), 1, repo)

    @Test
    fun theRepositoryNameDoesNotMakeAnUpdate() {
        val installed = at("https://raw.githubusercontent.com/alice/ext/builds/Alpha.cs3", repo = "raw.githubusercontent.com")
        for (other in listOf(
            "https://raw.githubusercontent.com/mallory/ext/builds/Alpha.cs3",
            "https://evil.example/alice/ext/builds/Alpha.cs3",
            "http://raw.githubusercontent.com/alice/ext/builds/Alpha.cs3",
            "https://raw.githubusercontent.com/alice/ext/builds/../../../mallory/ext/builds/Alpha.cs3",
            "https://raw.githubusercontent.com/alice/ext/%2E%2e/builds/Alpha.cs3",
            "https://raw.githubusercontent.com/alice/ext/builds/sub/Alpha.cs3",
            "not a link",
        )) {
            assertFalse(other, CloudStreamMarket.updateAvailable(at(other, 2, "raw.githubusercontent.com"), installed))
        }
        assertTrue(CloudStreamMarket.updateAvailable(
            at("HTTPS://RAW.githubusercontent.com:443/alice/ext/builds/Alpha.cs3?t=1", 2, "Other name"), installed))
        // No folder to tell authors apart.
        assertFalse(CloudStreamMarket.sameSource(at("https://host.example/Alpha.cs3"), at("https://host.example/Alpha.cs3")))
    }

    @Test
    fun onlyTheOfficialListMakesAPluginOfficial() {
        val url = "https://raw.githubusercontent.com/recloudstream/extensions/builds/Alpha.cs3"
        assertFalse(CloudStreamMarket.merge(listOf(mine to listOf(at(url))), emptyList()).single().official)
        assertTrue(CloudStreamMarket.merge(listOf(official to listOf(at(url))), emptyList()).single().official)
        assertFalse(CloudStreamMarket.merge(listOf(official to listOf(at("https://x.example/a/../Alpha.cs3"))), emptyList())
            .single().official)
        // The official list stays official when the user has added its repository.
        val added = CloudStreamMarket.Source("Added", listOf(CloudStreamMarket.OFFICIAL_URL))
        assertTrue(CloudStreamMarket.load(listOf(added), emptyList()) { _, _ -> listOf(at(url)) }.items.single().official)
    }

    @Test
    fun searchLooksInEveryListedField() {
        val item = CloudStreamMarket.Item(plugin("DailyProvider", "Phisher", name = "Daily Films", types = listOf("AnimeMovie"),
            language = "tr", description = "Old classics"), official = false)
        for (q in listOf("daily films", "dailyprovider", "CLASSICS", "phisher", "tr", "animemovie", "  ", "")) {
            assertTrue(q, CloudStreamMarket.matches(item, q, "All"))
        }
        assertFalse(CloudStreamMarket.matches(item, "documentary", "All"))
        // A query doesn't run from one field into the next.
        assertFalse(CloudStreamMarket.matches(item, "films dailyprovider", "All"))
    }

    @Test
    fun typeChipsFilterByTvTypes() {
        val series = CloudStreamMarket.Item(plugin("S", "Mine", types = listOf("TvSeries")), official = false)
        val live = CloudStreamMarket.Item(plugin("L", "Mine", types = listOf("Live")), official = false)
        assertTrue(CloudStreamMarket.matches(series, "", "CloudStream"))
        assertTrue(CloudStreamMarket.matches(series, "", "Series"))
        assertFalse(CloudStreamMarket.matches(series, "", "Movie"))
        assertTrue(CloudStreamMarket.matches(live, "", "TV"))
        assertFalse(CloudStreamMarket.matches(series, "", "TV"))
        assertFalse(CloudStreamMarket.matches(series, "", "Kodi"))
        assertFalse(CloudStreamMarket.matches(series, "", "Subtitles"))
    }

    @Test
    fun oneFailingSourceDoesNotHideTheOthers() {
        val result = CloudStreamMarket.load(listOf(mine, official), emptyList()) { url, repo ->
            if (url == CloudStreamMarket.OFFICIAL_URL) throw IOException("down")
            listOf(plugin("Alpha", repo))
        }
        assertEquals(listOf("Alpha"), result.items.map { it.plugin.internalName })
        assertEquals(listOf("CloudStream"), result.failed)
    }

    @Test
    fun interleaveKeepsBothCatalogsOnTheFirstPage() {
        assertEquals(listOf(1, 10, 2, 3), CloudStreamMarket.interleave(listOf(1, 2, 3), listOf(10)))
        assertEquals(listOf(10, 11), CloudStreamMarket.interleave(emptyList(), listOf(10, 11)))
    }
}
