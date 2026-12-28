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
        assertFalse(Featurettes.isExtrasTorrent("Star Trek", "Star Trek (001-050+TPBs+Extras)(2011-Ongoing)"))
        assertFalse(Featurettes.isExtrasTorrent("Star Trek", "www.UIndex.org - Star.Trek.Into.Darkness.Extras"))
        assertTrue(Featurettes.isExtrasTorrent("Star Trek", "Star Trek (1966) Remastered Extras - Species180) [TAoE]"))
        assertFalse(Featurettes.isExtrasTorrent("Star Wars", "Star Wars (001-017+Extras) (2015-) (digital) (Minutemen-Midas)"))
        assertFalse(Featurettes.isExtrasTorrent("Star Wars", "Star Wars - Shadows of the Empire (01 - 06 + Extras) (1996)"))
        assertTrue(Featurettes.isExtrasTorrent("The Matrix", "The Matrix Trilogy (1999-2003) + Extras 1080p"))
        assertEquals(0.146, Featurettes.sizeMb("featurettes-2160p 149.94 KB"), 0.01)
        assertEquals(2611.2, Featurettes.sizeMb("Extras 2.55 GB"), 0.5)
        assertTrue(Featurettes.isExtrasStream("Torrentio\n1080p", "The.Matrix.1999.Extras.Behind.The.Scenes.mkv"))
        assertFalse(Featurettes.isExtrasStream("Torrentio\n1080p", "The.Matrix.1999.1080p.BluRay.x264.mkv"))
        // The film itself in a pack's "Bonus Films" folder is not bonus material.
        assertFalse(Featurettes.isExtrasStream("Torrentio", "Amazing Docs 6 - Mp4 x264 AC3 1080p Bonus Films/The Matrix (1999) 1080p Surround.mp4"))
        assertTrue(Featurettes.isExtrasStream("Torrentio", "The Matrix 1999 Remastered Bonus BR OPUS 1080p x265"))
    }

    @Test fun aProductionsNameMustStandAlone() {
        assertFalse(Featurettes.standsAlone("Star Trek", "Star Trek Nemesis Deleted Scene"))
        assertFalse(Featurettes.standsAlone("Star Trek", "Star Trek: The Next Generation Season 1 Bloopers"))
        assertFalse(Featurettes.standsAlone("Star Trek", "Star Trek TNG - Data Bloopers"))
        assertFalse(Featurettes.standsAlone("Star Trek", "Star Trek VII: Generations - 2009 Blu-ray Featurettes"))
        assertTrue(Featurettes.standsAlone("Star Trek", "Star Trek (1966) Bloopers"))
        assertTrue(Featurettes.standsAlone("Star Trek", "Star Trek: Behind the Scenes"))
        assertTrue(Featurettes.standsAlone("Avengers: Endgame", "Marvel Studios' Avengers: Endgame | “Stakes” Featurette"))
        assertFalse(Featurettes.standsAlone("Alien", "Alien: Covenant featurette"))
        assertTrue(Featurettes.standsAlone("The Matrix", "The Matrix Trilogy (1999-2003) + Extras 1080p"))
    }

    @Test fun junkIsNotAFeaturette() {
        assertTrue(Featurettes.isJunk("Portals Theme - 10 Hour Marvel LoFi"))
        assertTrue(Featurettes.isJunk("Digital Edition Ad"))
        assertTrue(Featurettes.isJunk("Star Trek (1966): 15 Behind-the-Scenes Facts You Never Knew"))
        assertFalse(Featurettes.isJunk("Marvel Studios' Avengers Endgame | We Lost Featurette"))
        assertTrue(Featurettes.isJunk("Hilarious Star Trek Bloopers That BROKE The Cast Apart"))
        assertTrue(Featurettes.isJunk("Star Trek Bloopers They Tried to Keep Hidden!"))
    }
}
