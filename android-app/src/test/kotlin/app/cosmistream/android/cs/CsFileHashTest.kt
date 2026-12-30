package app.cosmistream.android.cs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsFileHashTest {
    private val abc = "abc".toByteArray()
    private val abcHash = "sha256-ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun aListedHashMustMatch() {
        assertTrue(CsRepos.matchesListHash(abcHash, abc))
        assertTrue(CsRepos.matchesListHash(abcHash.uppercase(), abc))
        assertFalse(CsRepos.matchesListHash(abcHash, "abd".toByteArray()))
        assertTrue(CsRepos.matchesListHash("", abc))
        assertTrue(CsRepos.matchesListHash("md5-123", abc))
    }

    @Test
    fun theListingCarriesTheHash() {
        val list = """[{"internalName":"X","url":"https://example.com/x.cs3","fileHash":"$abcHash"}]"""
        assertEquals(abcHash, CsRepos.parsePluginsJson(list, "r").single().fileHash)
    }
}
