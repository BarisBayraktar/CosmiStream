package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputTest {
    @Test
    fun onlyAc3AndDtsAreBitstreamedThroughMpv() {
        assertEquals("ac3,dts", AudioOutput.spdifCodecs(ac3 = true, dts = true))
        assertEquals("ac3", AudioOutput.spdifCodecs(ac3 = true, dts = false))
        assertEquals("", AudioOutput.spdifCodecs(ac3 = false, dts = false))
    }

    @Test
    fun everyMultiChannelLayoutHasAStereoMix() {
        for (n in 3..8) {
            val m = AudioOutput.stereoMix(n)
            assertEquals(n * 2, m.size)
            // Front left stays left only, front right stays right only.
            assertEquals(listOf(1f, 0f, 0f, 1f), m.take(4))
        }
    }

    @Test
    fun namesWhatTheTrackReallyIs() {
        assertEquals("truehd atmos", AudioOutput.codecName("truehd", "Dolby TrueHD + Dolby Atmos", null))
        assertEquals("eac3 atmos", AudioOutput.codecName("eac3", null, "English Atmos"))
        assertEquals("ac3", AudioOutput.codecName("ac3", null, "Atmos compatibility"))
        assertEquals("dts-hd ma", AudioOutput.codecName("dts", "DTS-HD MA", null))
        assertEquals("dts:x", AudioOutput.codecName("dts-hd", null, "DTS:X 7.1"))
        assertEquals("dts", AudioOutput.codecName("dts", null, "DTS 5.1"))
    }

    private fun audio(codec: String?, isDefault: Boolean) = MpvPlayer.Track(
        type = "audio", id = 1, lang = null, title = null, codec = codec, selected = false, isDefault = isDefault,
        forced = false, external = false, width = null, height = null, channels = null, sampleRate = null, fps = null,
    )

    @Test
    fun warnsWhenTheTrackAChromecastPlaysIsSilentThere() {
        assertTrue(AudioOutput.chromecastCantPlay(listOf(audio("ac3", false), audio("truehd atmos", true)), ""))
        assertFalse(AudioOutput.chromecastCantPlay(listOf(audio("aac", false), audio("dts", false)), "Film DTS"))
        assertTrue(AudioOutput.chromecastCantPlay(emptyList(), "Film.2160p.DTS-HD.MA.mkv"))
        assertFalse(AudioOutput.chromecastCantPlay(emptyList(), "Film.1080p.AAC.mkv"))
    }

    @Test
    fun findsTheDtsHdExtensionAfterTheCoreFrame() {
        // A core frame of 1024 bytes: FSIZE (bits 46..59) = 1023.
        fun frame(extension: Boolean) = ByteArray(1100).also {
            byteArrayOf(0x7f, 0xfe.toByte(), 0x80.toByte(), 0x01, 0xfc.toByte(), 0x3c, 0x3f, 0xf0.toByte()).copyInto(it)
            if (extension) byteArrayOf(0x64, 0x58, 0x20, 0x25).copyInto(it, 1024)
        }
        assertTrue(DtsHd.isHd(frame(true)))
        assertFalse(DtsHd.isHd(frame(false)))
        assertTrue(DtsHd.isHd(byteArrayOf(0x64, 0x58, 0x20, 0x25, 0)))
        assertFalse(DtsHd.isHd(ByteArray(2)))
    }
}
