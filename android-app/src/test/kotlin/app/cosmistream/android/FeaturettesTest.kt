package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturettesTest {
    private fun own(p: String, y: Int, t: String) = Featurettes.isFeaturette(p, t) && Featurettes.ownEntry(p, y, t)

    @Test fun acceptsTheFilmsOwnFeaturettes() {
        assertTrue(own("The Matrix", 1999, "The Matrix (1999) - Behind the Scenes Featurette"))
        assertTrue(own("Alien", 1979, "Alien (1979) - Making of"))
        assertTrue(own("Star Trek", 0, "Star Trek Beyond (2016) - Justin Lin Featurette"))
    }

    @Test fun rejectsReactionsTrailersGamesSequelsAndOtherYears() {
        assertFalse(own("The Matrix", 1999, "The Matrix Reaction - first time watching"))
        assertFalse(own("The Matrix", 1999, "The Matrix | Official Trailer"))
        assertFalse(own("Star Trek", 0, "LEGO Star Trek behind the scenes"))
        assertFalse(own("Alien", 1979, "Alien 3 - Making of"))
        assertFalse(own("The Matrix", 1999, "The Matrix Revolutions Behind The Scenes Extras DVD"))
        assertFalse(own("The Matrix", 1999, "The Matrix (2021) featurette"))
    }

    @Test fun categories() {
        assertEquals("Behind the Scenes", Featurettes.typeOf("The Matrix [1999] - Making of \"Bullet Time\""))
        assertEquals("Deleted Scenes", Featurettes.typeOf("Dune: Part Two | Deleted Scenes"))
        assertEquals("Bloopers", Featurettes.typeOf("Gag Reel"))
        assertEquals("Featurette", Featurettes.typeOf("The Matrix | Legacy Featurette"))
        assertTrue(Featurettes.isFeaturetteType("Behind the Scenes"))
        assertFalse(Featurettes.isFeaturetteType("Trailer"))
    }

    @Test fun torrentAndAddonExtras() {
        assertTrue(Featurettes.isExtrasTorrent("The Matrix", "The Matrix (1999) +Extras x264 Mkv DVDrip"))
        assertTrue(Featurettes.ownEntry("The Matrix", 1999, "The Matrix Trilogy (1999-2003) + Extras 1080p"))
        assertFalse(Featurettes.isExtrasTorrent("The Matrix", "CTC3 - Cracking the Code 3 + extras (matrix).pdf"))
        assertFalse(Featurettes.isExtrasTorrent("The Matrix", "The Matrix 1999 1080p BluRay x264"))
        assertTrue(Featurettes.isExtrasStream("Torrentio\n1080p", "The.Matrix.1999.Extras.Behind.The.Scenes.mkv"))
        assertFalse(Featurettes.isExtrasStream("Torrentio\n1080p", "The.Matrix.1999.1080p.BluRay.x264.mkv"))
    }
}
