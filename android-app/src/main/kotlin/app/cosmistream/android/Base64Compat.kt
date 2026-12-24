package app.cosmistream.android

/**
 * Pure RFC 4648 Base64URL (unpadded) codec.
 *
 * Replaces `java.util.Base64` (added in Android API 26 and not desugared by `desugar_jdk_libs_nio`)
 * so Android 7.0/7.1 (API 24-25) and JVM unit tests share identical behavior without Android framework stubs.
 */
internal object Base64Compat {
    private val URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray()
    private val DEC = IntArray(128) { -1 }.apply {
        for (i in URL_ALPHABET.indices) this[URL_ALPHABET[i].code] = i
        // Also accept standard Base64 '+' and '/' when decoding.
        this['+'.code] = 62
        this['/'.code] = 63
    }

    fun encodeUrlNoPad(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
            out.append(URL_ALPHABET[b0 ushr 2])
            out.append(URL_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (has1) out.append(URL_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            if (has2) out.append(URL_ALPHABET[b2 and 0x3F])
            i += 3
        }
        return out.toString()
    }

    fun decodeUrl(input: String): ByteArray {
        val clean = input.trim().trimEnd('=')
        if (clean.isEmpty()) return ByteArray(0)
        val mod = clean.length and 3
        if (mod == 1) throw IllegalArgumentException("Invalid Base64 length")
        val outLen = (clean.length * 3) / 4
        val out = ByteArray(outLen)
        var outPos = 0
        var i = 0
        while (i < clean.length) {
            val c0 = decodeChar(clean[i])
            val c1 = decodeChar(clean[i + 1])
            out[outPos++] = ((c0 shl 2) or (c1 ushr 4)).toByte()
            if (i + 2 < clean.length) {
                val c2 = decodeChar(clean[i + 2])
                out[outPos++] = (((c1 and 0x0F) shl 4) or (c2 ushr 2)).toByte()
                if (i + 3 < clean.length) {
                    val c3 = decodeChar(clean[i + 3])
                    out[outPos++] = (((c2 and 0x03) shl 6) or c3).toByte()
                }
            }
            i += 4
        }
        return out
    }

    private fun decodeChar(ch: Char): Int {
        val code = ch.code
        val v = if (code < DEC.size) DEC[code] else -1
        if (v < 0) throw IllegalArgumentException("Illegal Base64 character: $ch")
        return v
    }
}
