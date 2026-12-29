package app.cosmistream.update

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Ed25519 signature check (RFC 8032) without the platform's help: Android only has the algorithm since version 13, and
 * an update must never be installed on the word of the download server alone. Verifying only, so nothing here is secret
 * and timing doesn't matter.
 */
internal object Ed25519 {
    private val P = BigInteger.ONE.shiftLeft(255) - BigInteger.valueOf(19)
    private val L = BigInteger.ONE.shiftLeft(252) + BigInteger("27742317777372353535851937790883648493")
    private val D = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val SQRT_M1 = BigInteger.valueOf(2).modPow((P - BigInteger.ONE).shiftRight(2), P)

    /** Extended coordinates: x = X/Z, y = Y/Z, xy = T/Z. */
    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger) {
        operator fun plus(o: Point): Point {
            val a = ((y - x) * (o.y - o.x)).mod(P)
            val b = ((y + x) * (o.y + o.x)).mod(P)
            val c = (t * o.t * D.shiftLeft(1)).mod(P)
            val d = (z * o.z).shiftLeft(1).mod(P)
            val e = b - a
            val f = d - c
            val g = d + c
            val h = b + a
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }

        operator fun times(k: BigInteger): Point {
            var r = ZERO
            for (i in k.bitLength() - 1 downTo 0) {
                r += r
                if (k.testBit(i)) r += this
            }
            return r
        }

        fun negated() = Point((P - x).mod(P), y, z, (P - t).mod(P))

        fun encoded(): ByteArray {
            val inv = z.modInverse(P)
            val ax = (x * inv).mod(P)
            val out = littleEndian((y * inv).mod(P))
            if (ax.testBit(0)) out[31] = (out[31].toInt() or 0x80).toByte()
            return out
        }
    }

    private val ZERO = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
    private val BASE = decode(ByteArray(32) { if (it == 0) 0x58 else 0x66 })!!

    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != 32 || signature.size != 64) return false
        val r = signature.copyOfRange(0, 32)
        val s = number(signature.copyOfRange(32, 64))
        if (s >= L) return false
        val a = decode(publicKey) ?: return false
        val h = number(MessageDigest.getInstance("SHA-512").run { update(r); update(publicKey); digest(message) }).mod(L)
        return (BASE * s + a.negated() * h).encoded().contentEquals(r)
    }

    private fun decode(b: ByteArray): Point? {
        val sign = b[31].toInt() and 0x80 != 0
        val y = number(b.copyOf().also { it[31] = (it[31].toInt() and 0x7f).toByte() })
        if (y >= P) return null
        val yy = (y * y).mod(P)
        val xx = ((yy - BigInteger.ONE) * (D * yy + BigInteger.ONE).modInverse(P)).mod(P)
        var x = xx.modPow((P + BigInteger.valueOf(3)).shiftRight(3), P)
        if ((x * x).mod(P) != xx) x = (x * SQRT_M1).mod(P)
        if ((x * x).mod(P) != xx) return null
        if (x.signum() == 0 && sign) return null
        if (x.testBit(0) != sign) x = P - x
        return Point(x, y, BigInteger.ONE, (x * y).mod(P))
    }

    private fun number(little: ByteArray) = BigInteger(1, little.reversedArray())

    private fun littleEndian(n: BigInteger): ByteArray {
        val big = n.toByteArray()
        return ByteArray(32) { i -> if (i < big.size) big[big.size - 1 - i] else 0 }
    }
}
