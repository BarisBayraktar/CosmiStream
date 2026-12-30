package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class XmltvEpgTest {

    private val sampleXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <tv>
          <channel id="bbc.earth.tr">
            <display-name>BBC Earth</display-name>
            <icon src="https://example.com/bbcearth.png" />
          </channel>
          <programme start="20261223200000 +0000" stop="20261223210000 +0000" channel="bbc.earth.tr">
            <title>Planet Earth III</title>
            <sub-title>Coasts</sub-title>
            <desc>Exploring wild coastlines around the world.</desc>
            <category>Documentary</category>
          </programme>
          <programme start="20261223210000 +0000" stop="20261223220000 +0000" channel="bbc.earth.tr">
            <title>Frozen Planet II</title>
            <category>Documentary</category>
          </programme>
        </tv>
    """.trimIndent()

    @Test
    fun parsesXmlAndMatchesDecoratedChannelNames() {
        val nowMs = XmltvEpg.parseXmltvTime("20261223203000 +0000")
        val guide = XmltvEpg.parseBytes(sampleXml.toByteArray(Charsets.UTF_8), nowMs)
        assertEquals(1, guide.channelCount)
        assertEquals(2, guide.programmeCount)

        // Exact tvg-id match
        val byId = guide.nowNext("bbc.earth.tr", null, "Anything", nowMs)
        assertNotNull(byId)
        assertEquals("Planet Earth III", byId!!.now?.title)
        assertEquals("Frozen Planet II", byId.next?.title)
        assertEquals(50, byId.progressPercent)
        assertEquals("https://example.com/bbcearth.png", byId.channelIcon)

        // Fuzzy match for "TR: BBC Earth HD" without tvg-id
        val byFuzzy = guide.nowNext(null, null, "TR: BBC Earth HD", nowMs)
        assertNotNull(byFuzzy)
        assertEquals("Planet Earth III", byFuzzy!!.now?.title)
    }

    @Test
    fun parsesGzippedXmltv() {
        val gzOut = ByteArrayOutputStream()
        GZIPOutputStream(gzOut).use { it.write(sampleXml.toByteArray(Charsets.UTF_8)) }
        val nowMs = XmltvEpg.parseXmltvTime("20261223201500 +0000")
        val guide = XmltvEpg.parseBytes(gzOut.toByteArray(), nowMs)
        val up = guide.upcoming("bbc.earth.tr", null, null, nowMs, 5)
        assertEquals(2, up.size)
        assertEquals("Planet Earth III", up[0].title)
        assertEquals("Frozen Planet II", up[1].title)
    }

    @Test
    fun extractsM3uEpgUrls() {
        val m3u = """#EXTM3U url-tvg="https://epg.example.com/guide.xml.gz,https://backup.example.com/epg.xml"""" + "\n"
        val urls = XmltvEpg.extractM3uEpgUrls(m3u)
        assertEquals(2, urls.size)
        assertTrue(urls[0] == "https://epg.example.com/guide.xml.gz")
        assertTrue(urls[1] == "https://backup.example.com/epg.xml")
    }

    @Test
    fun keepsOnlyTheWindowAndCapsDescriptions() {
        fun prog(start: String, stop: String, title: String) =
            """<programme start="$start +0000" stop="$stop +0000" channel="A"><title>$title</title><desc>${"x".repeat(2000)}</desc></programme>"""
        val xml = "<tv>" + prog("20261220100000", "20261220110000", "Long ago") +
            prog("20261223100000", "20261223110000", "This morning") +
            prog("20261223200000", "20261223210000", "Now") +
            prog("20261227200000", "20261227210000", "Days ahead") + "</tv>"
        val nowMs = XmltvEpg.parseXmltvTime("20261223203000 +0000")
        val guide = XmltvEpg.parseBytes(xml.toByteArray(Charsets.UTF_8), nowMs)
        assertEquals(2, guide.programmeCount)
        val past = guide.between("a", null, null, nowMs - 30L * 86_400_000L, nowMs)
        assertEquals(listOf("This morning", "Now"), past.map { it.title })
        assertEquals("", past[0].desc)
        assertEquals(500, past[1].desc.length)
    }
}
