package app.cosmistream.android

/**
 * Minimal QR Code encoder (ISO/IEC 18004, byte mode, error correction L or M, versions 1–40), enough to show a sign-in
 * link as a QR code on a TV without a library. Pure Kotlin; covered by QrCodeTest. Follows the well-known reference
 * structure (Reed–Solomon over GF(256)/0x11D, block interleaving, the 8 masks with the standard penalty score).
 */
internal class QrCode private constructor(val version: Int, private val modules: Array<BooleanArray>) {
    val size: Int get() = modules.size

    /** True for a dark module at column [x], row [y]. */
    fun get(x: Int, y: Int): Boolean = modules[y][x]

    enum class Ecc(val formatBits: Int, val index: Int) { L(1, 0), M(0, 1) }

    companion object {
        private val ECC_PER_BLOCK = arrayOf(
            intArrayOf(-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
            intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28)
        )
        private val NUM_BLOCKS = arrayOf(
            intArrayOf(-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25),
            intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49)
        )

        /** Encodes [text] (UTF-8) in the smallest version that fits; throws IllegalArgumentException when too long. */
        fun encode(text: String, ecc: Ecc = Ecc.M): QrCode {
            val data = text.toByteArray(Charsets.UTF_8)
            var version = 1
            while (true) {
                val countBits = if (version <= 9) 8 else 16
                val capacityBits = dataCodewords(version, ecc) * 8
                if (4 + countBits + data.size * 8 <= capacityBits) break
                version++
                require(version <= 40) { "Text too long for a QR code" }
            }
            val bits = BitBuffer()
            bits.append(0b0100, 4)
            bits.append(data.size, if (version <= 9) 8 else 16)
            for (b in data) bits.append(b.toInt() and 0xFF, 8)
            val capacity = dataCodewords(version, ecc) * 8
            bits.append(0, minOf(4, capacity - bits.size))
            bits.append(0, (8 - bits.size % 8) % 8)
            var pad = 0xEC
            while (bits.size < capacity) { bits.append(pad, 8); pad = pad xor 0xEC xor 0x11 }
            val codewords = ByteArray(bits.size / 8)
            for (i in 0 until bits.size) if (bits[i]) codewords[i ushr 3] = (codewords[i ushr 3].toInt() or (1 shl (7 - (i and 7)))).toByte()
            return build(version, ecc, addEccAndInterleave(codewords, version, ecc))
        }

        private fun rawDataModules(ver: Int): Int {
            var result = (16 * ver + 128) * ver + 64
            if (ver >= 2) {
                val numAlign = ver / 7 + 2
                result -= (25 * numAlign - 10) * numAlign - 55
                if (ver >= 7) result -= 36
            }
            return result
        }

        private fun dataCodewords(ver: Int, ecc: Ecc): Int =
            rawDataModules(ver) / 8 - ECC_PER_BLOCK[ecc.index][ver] * NUM_BLOCKS[ecc.index][ver]

        private fun addEccAndInterleave(data: ByteArray, ver: Int, ecc: Ecc): ByteArray {
            val numBlocks = NUM_BLOCKS[ecc.index][ver]
            val blockEccLen = ECC_PER_BLOCK[ecc.index][ver]
            val rawCodewords = rawDataModules(ver) / 8
            val numShortBlocks = numBlocks - rawCodewords % numBlocks
            val shortBlockLen = rawCodewords / numBlocks
            val divisor = rsDivisor(blockEccLen)
            val blocks = ArrayList<ByteArray>()
            var k = 0
            for (i in 0 until numBlocks) {
                val datLen = shortBlockLen - blockEccLen + if (i < numShortBlocks) 0 else 1
                val dat = data.copyOfRange(k, k + datLen)
                k += datLen
                val eccBytes = rsRemainder(dat, divisor)
                // Short blocks get a dummy byte so all blocks line up; it is skipped when interleaving.
                val block = ByteArray(shortBlockLen + 1)
                val padded = if (i < numShortBlocks) dat + ByteArray(1) else dat
                padded.copyInto(block, 0)
                eccBytes.copyInto(block, padded.size)
                blocks += block
            }
            val result = ByteArray(rawCodewords)
            var n = 0
            for (i in 0 until shortBlockLen + 1) {
                for (j in blocks.indices) {
                    if (i != shortBlockLen - blockEccLen || j >= numShortBlocks) result[n++] = blocks[j][i]
                }
            }
            return result
        }

        private fun rsMul(x: Int, y: Int): Int {
            var z = 0
            for (i in 7 downTo 0) {
                z = (z shl 1) xor ((z ushr 7) * 0x11D)
                z = z xor (((y ushr i) and 1) * x)
            }
            return z and 0xFF
        }

        private fun rsDivisor(degree: Int): IntArray {
            val result = IntArray(degree)
            result[degree - 1] = 1
            var root = 1
            for (i in 0 until degree) {
                for (j in 0 until degree) {
                    result[j] = rsMul(result[j], root)
                    if (j + 1 < degree) result[j] = result[j] xor result[j + 1]
                }
                root = rsMul(root, 0x02)
            }
            return result
        }

        private fun rsRemainder(data: ByteArray, divisor: IntArray): ByteArray {
            val result = IntArray(divisor.size)
            for (b in data) {
                val factor = (b.toInt() and 0xFF) xor result[0]
                System.arraycopy(result, 1, result, 0, result.size - 1)
                result[result.size - 1] = 0
                for (i in result.indices) result[i] = result[i] xor rsMul(divisor[i], factor)
            }
            return ByteArray(result.size) { result[it].toByte() }
        }

        private fun build(ver: Int, ecc: Ecc, codewords: ByteArray): QrCode {
            val size = ver * 4 + 17
            val m = Array(size) { BooleanArray(size) }
            val fn = Array(size) { BooleanArray(size) }
            fun set(x: Int, y: Int, dark: Boolean) { m[y][x] = dark; fn[y][x] = true }

            // Timing patterns, finders, alignment patterns, format (placeholder) and version info.
            for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
            for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
                for (dy in -4..4) for (dx in -4..4) {
                    val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val x = cx + dx
                    val y = cy + dy
                    if (x in 0 until size && y in 0 until size) set(x, y, d != 2 && d != 4)
                }
            }
            val align = alignmentPositions(ver)
            for (i in align.indices) for (j in align.indices) {
                if ((i == 0 && j == 0) || (i == 0 && j == align.size - 1) || (i == align.size - 1 && j == 0)) continue
                for (dy in -2..2) for (dx in -2..2) set(align[i] + dx, align[j] + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
            }
            fun drawFormat(mask: Int) {
                val data = ecc.formatBits shl 3 or mask
                var rem = data
                repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
                val bits = (data shl 10 or rem) xor 0x5412
                fun bit(i: Int) = ((bits ushr i) and 1) != 0
                for (i in 0..5) set(8, i, bit(i))
                set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
                for (i in 9 until 15) set(14 - i, 8, bit(i))
                for (i in 0 until 8) set(size - 1 - i, 8, bit(i))
                for (i in 8 until 15) set(8, size - 15 + i, bit(i))
                set(8, size - 8, true)
            }
            drawFormat(0)
            if (ver >= 7) {
                var rem = ver
                repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
                val bits = ver shl 12 or rem
                for (i in 0 until 18) {
                    val b = ((bits ushr i) and 1) != 0
                    val a = size - 11 + i % 3
                    val c = i / 3
                    set(a, c, b); set(c, a, b)
                }
            }

            // Data in the zigzag order.
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) {
                    for (j in 0..1) {
                        val x = right - j
                        val upward = ((right + 1) and 2) == 0
                        val y = if (upward) size - 1 - vert else vert
                        if (!fn[y][x] && i < codewords.size * 8) {
                            m[y][x] = ((codewords[i ushr 3].toInt() ushr (7 - (i and 7))) and 1) != 0
                            i++
                        }
                    }
                }
                right -= 2
            }

            fun applyMask(mask: Int) {
                for (y in 0 until size) for (x in 0 until size) {
                    if (fn[y][x]) continue
                    val invert = when (mask) {
                        0 -> (x + y) % 2 == 0
                        1 -> y % 2 == 0
                        2 -> x % 3 == 0
                        3 -> (x + y) % 3 == 0
                        4 -> (x / 3 + y / 2) % 2 == 0
                        5 -> x * y % 2 + x * y % 3 == 0
                        6 -> (x * y % 2 + x * y % 3) % 2 == 0
                        else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                    }
                    if (invert) m[y][x] = !m[y][x]
                }
            }

            var best = 0
            var bestPenalty = Int.MAX_VALUE
            for (mask in 0 until 8) {
                applyMask(mask)
                drawFormat(mask)
                val p = penalty(m)
                if (p < bestPenalty) { best = mask; bestPenalty = p }
                applyMask(mask) // undo (XOR)
            }
            applyMask(best)
            drawFormat(best)
            return QrCode(ver, m)
        }

        private fun alignmentPositions(ver: Int): IntArray {
            if (ver == 1) return IntArray(0)
            val numAlign = ver / 7 + 2
            val step = (ver * 8 + numAlign * 3 + 5) / (numAlign * 4 - 4) * 2
            val result = IntArray(numAlign)
            result[0] = 6
            var pos = ver * 4 + 17 - 7
            for (i in numAlign - 1 downTo 1) { result[i] = pos; pos -= step }
            return result
        }

        /** Standard penalty (runs, 2×2 blocks, finder-like patterns, dark balance); lower is better. */
        private fun penalty(m: Array<BooleanArray>): Int {
            val size = m.size
            var result = 0
            fun line(get: (Int) -> Boolean) {
                var runColor = get(0)
                var run = 1
                for (i in 1 until size) {
                    val c = get(i)
                    if (c == runColor) {
                        run++
                        if (run == 5) result += 3 else if (run > 5) result++
                    } else { runColor = c; run = 1 }
                }
                // 1:1:3:1:1 finder-like pattern with 4 light modules on either side.
                for (i in 0..size - 11) {
                    val a = (0 until 11).map { get(i + it) }
                    val p1 = listOf(true, false, true, true, true, false, true, false, false, false, false)
                    val p2 = p1.reversed()
                    if (a == p1 || a == p2) result += 40
                }
            }
            for (y in 0 until size) line { m[y][it] }
            for (x in 0 until size) line { m[it][x] }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = m[y][x]
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) result += 3
            }
            var dark = 0
            for (row in m) for (c in row) if (c) dark++
            val total = size * size
            val k = (kotlin.math.abs(dark * 20 - total * 10) + total - 1) / total - 1
            result += k.coerceAtLeast(0) * 10
            return result
        }
    }

    private class BitBuffer {
        private val bits = ArrayList<Boolean>()
        val size: Int get() = bits.size
        operator fun get(i: Int) = bits[i]
        fun append(value: Int, len: Int) { for (i in len - 1 downTo 0) bits += ((value ushr i) and 1) != 0 }
    }
}
