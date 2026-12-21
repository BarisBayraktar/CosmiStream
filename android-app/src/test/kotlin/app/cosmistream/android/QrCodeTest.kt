package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class QrCodeTest {

    private fun finderAt(qr: QrCode, x0: Int, y0: Int): Boolean {
        for (dy in 0 until 7) for (dx in 0 until 7) {
            val ring = maxOf(kotlin.math.abs(dx - 3), kotlin.math.abs(dy - 3))
            if (qr.get(x0 + dx, y0 + dy) != (ring != 2)) return false
        }
        return true
    }

    @Test
    fun versionsAndFunctionPatterns() {
        assertEquals(1, QrCode.encode("HELLO", QrCode.Ecc.M).version)
        val url = TraktPkce.authorizeUrl("29ptKY0HRLr8MqeK7j8JAIa1YKGjzVIvrUcIx-SnCmQ", TraktPkce.REDIRECT,
            TraktPkce.newState(toApp = false), TraktPkce.challenge(TraktPkce.newVerifier()))
        val qr = QrCode.encode(url, QrCode.Ecc.L)
        assertEquals(qr.version * 4 + 17, qr.size)
        assertTrue(qr.version in 8..12)
        assertTrue(finderAt(qr, 0, 0) && finderAt(qr, qr.size - 7, 0) && finderAt(qr, 0, qr.size - 7))
        // Dark module next to the bottom-left finder.
        assertTrue(qr.get(8, qr.size - 8))
        // Optional: dump PBM files for decoding with an external tool (zbarimg) when asked.
        System.getProperty("qr.dump")?.let { dir ->
            for ((name, text) in listOf("short" to "HELLO", "url" to url, "long" to "x".repeat(600))) {
                val q = QrCode.encode(text, QrCode.Ecc.L)
                val n = q.size + 8
                val sb = StringBuilder("P1\n${n * 4} ${n * 4}\n")
                for (y in 0 until n * 4) {
                    for (x in 0 until n * 4) {
                        val mx = x / 4 - 4
                        val my = y / 4 - 4
                        sb.append(if (mx in 0 until q.size && my in 0 until q.size && q.get(mx, my)) "1 " else "0 ")
                    }
                    sb.append('\n')
                }
                File(dir, "qr-$name.pbm").writeText(sb.toString())
                File(dir, "qr-$name.txt").writeText(text)
            }
        }
    }
}
