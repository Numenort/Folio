package com.folio.files.lan

import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin, zero-dependency ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level L,
 * Versions 1–10 supporting up to 271 UTF-8 bytes) for one-tap LAN URL / QR login scanning.
 */
object QrCodeGenerator {

    data class QrMatrix(
        val size: Int,
        val modules: BooleanArray
    ) {
        fun get(x: Int, y: Int): Boolean = modules[y * size + x]

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is QrMatrix) return false
            return size == other.size && modules.contentEquals(other.modules)
        }

        override fun hashCode(): Int = 31 * size + modules.contentHashCode()
    }

    // Level-L capacity & block structure for Versions 1..10 (ISO/IEC 18004 Table 7 & Table 9)
    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocks: Int,
        val alignmentCenters: IntArray
    )

    private val VERSION_SPECS = arrayOf(
        VersionSpec(1, 26, 7, 1, intArrayOf()),
        VersionSpec(2, 44, 10, 1, intArrayOf(6, 18)),
        VersionSpec(3, 70, 15, 1, intArrayOf(6, 22)),
        VersionSpec(4, 100, 20, 1, intArrayOf(6, 26)),
        VersionSpec(5, 134, 26, 1, intArrayOf(6, 30)),
        VersionSpec(6, 172, 18, 2, intArrayOf(6, 34)),
        VersionSpec(7, 196, 20, 2, intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 24, 2, intArrayOf(6, 24, 42)),
        VersionSpec(9, 292, 30, 2, intArrayOf(6, 26, 46)),
        VersionSpec(10, 346, 18, 4, intArrayOf(6, 28, 50))
    )

    fun encode(text: String): QrMatrix {
        val data = text.toByteArray(StandardCharsets.UTF_8)
        val spec = selectVersion(data.size)
        val dataCapacityBytes = spec.totalCodewords - spec.ecCodewordsPerBlock * spec.numBlocks

        // 1. Build Byte-mode bit stream: mode(4) + count(8 or 16) + bytes + terminator + pad
        val bits = BitBuffer()
        bits.append(0b0100, 4)
        val countBits = if (spec.version < 10) 8 else 16
        bits.append(data.size, countBits)
        for (b in data) bits.append(b.toInt() and 0xFF, 8)

        val capacityBits = dataCapacityBytes * 8
        val terminatorLen = minOf(4, capacityBits - bits.length)
        if (terminatorLen > 0) bits.append(0, terminatorLen)
        while (bits.length % 8 != 0) bits.append(0, 1)

        var padToggle = true
        while (bits.length < capacityBits) {
            bits.append(if (padToggle) 0xEC else 0x11, 8)
            padToggle = !padToggle
        }

        val dataCodewords = bits.toByteArray()

        // 2. Split into Reed-Solomon blocks and interleave data + EC codewords
        val interleaved = addErrorCorrectionAndInterleave(dataCodewords, spec)

        // 3. Build base module grid with function patterns
        val size = spec.version * 4 + 17
        val baseModules = BooleanArray(size * size)
        val isFunction = BooleanArray(size * size)

        drawFinderPatterns(size, baseModules, isFunction)
        drawTimingPatterns(size, baseModules, isFunction)
        drawAlignmentPatterns(size, spec.alignmentCenters, baseModules, isFunction)
        reserveFormatAndVersionAreas(size, spec.version, baseModules, isFunction)

        // 4. Place data bits in standard upward/downward 2-column zigzag
        placeDataBits(size, interleaved, baseModules, isFunction)

        // 5. Evaluate all 8 masks and pick the lowest penalty score
        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules
        for (mask in 0..7) {
            val candidate = baseModules.copyOf()
            applyMask(size, mask, candidate, isFunction)
            drawFormatBits(size, mask, candidate)
            if (spec.version >= 7) drawVersionBits(size, spec.version, candidate)
            val penalty = computePenalty(size, candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }
        // bestMask already applied in bestModules
        @Suppress("UNUSED_VARIABLE")
        val chosenMask = bestMask
        return QrMatrix(size, bestModules)
    }

    private fun selectVersion(byteLen: Int): VersionSpec {
        for (spec in VERSION_SPECS) {
            val dataBytes = spec.totalCodewords - spec.ecCodewordsPerBlock * spec.numBlocks
            val headerBits = 4 + if (spec.version < 10) 8 else 16
            val maxPayload = (dataBytes * 8 - headerBits) / 8
            if (byteLen <= maxPayload) return spec
        }
        throw IllegalArgumentException("QR 文本过长（$byteLen 字节，上限 271 字节）")
    }

    private fun addErrorCorrectionAndInterleave(data: ByteArray, spec: VersionSpec): ByteArray {
        val numBlocks = spec.numBlocks
        val ecLen = spec.ecCodewordsPerBlock
        val totalData = data.size
        val shortBlockDataLen = totalData / numBlocks
        val numLongBlocks = totalData % numBlocks
        val numShortBlocks = numBlocks - numLongBlocks

        val gen = rsGeneratorPoly(ecLen)
        val dataBlocks = Array(numBlocks) { ByteArray(0) }
        val ecBlocks = Array(numBlocks) { ByteArray(0) }

        var offset = 0
        for (i in 0 until numBlocks) {
            val len = shortBlockDataLen + if (i >= numShortBlocks) 1 else 0
            val block = data.copyOfRange(offset, offset + len)
            offset += len
            dataBlocks[i] = block
            ecBlocks[i] = rsComputeRemainder(block, gen)
        }

        val out = ByteArray(spec.totalCodewords)
        var pos = 0
        val maxDataLen = shortBlockDataLen + if (numLongBlocks > 0) 1 else 0
        for (i in 0 until maxDataLen) {
            for (b in 0 until numBlocks) {
                if (i < dataBlocks[b].size) out[pos++] = dataBlocks[b][i]
            }
        }
        for (i in 0 until ecLen) {
            for (b in 0 until numBlocks) {
                out[pos++] = ecBlocks[b][i]
            }
        }
        return out
    }

    // GF(256) arithmetic with QR primitive polynomial 0x11D
    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var res = 0
        for (i in 0 until 8) {
            if ((y and 1) != 0) res = res xor x
            val hi = x and 0x80
            x = (x shl 1) and 0xFF
            if (hi != 0) x = x xor 0x1D
            y = y ushr 1
        }
        return res
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        var root = 1
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
            root = gfMul(root, 2)
        }
        return poly
    }

    private fun rsComputeRemainder(data: ByteArray, gen: IntArray): ByteArray {
        val degree = gen.size - 1
        val rem = IntArray(degree)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, degree - 1)
            rem[degree - 1] = 0
            for (j in 0 until degree) {
                rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
            }
        }
        return ByteArray(degree) { rem[it].toByte() }
    }

    private fun setFunc(size: Int, x: Int, y: Int, dark: Boolean, modules: BooleanArray, isFunc: BooleanArray) {
        if (x in 0 until size && y in 0 until size) {
            val idx = y * size + x
            modules[idx] = dark
            isFunc[idx] = true
        }
    }

    private fun drawFinderPatterns(size: Int, modules: BooleanArray, isFunc: BooleanArray) {
        val corners = arrayOf(0 to 0, (size - 7) to 0, 0 to (size - 7))
        for ((ox, oy) in corners) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val x = ox + dx
                    val y = oy + dy
                    if (x !in 0 until size || y !in 0 until size) continue
                    val inBox = dx in 0..6 && dy in 0..6
                    val dark = inBox && (
                        dx == 0 || dx == 6 || dy == 0 || dy == 6 ||
                            (dx in 2..4 && dy in 2..4)
                        )
                    setFunc(size, x, y, dark, modules, isFunc)
                }
            }
        }
    }

    private fun drawTimingPatterns(size: Int, modules: BooleanArray, isFunc: BooleanArray) {
        for (i in 8 until size - 8) {
            val dark = (i % 2 == 0)
            setFunc(size, i, 6, dark, modules, isFunc)
            setFunc(size, 6, i, dark, modules, isFunc)
        }
    }

    private fun drawAlignmentPatterns(size: Int, centers: IntArray, modules: BooleanArray, isFunc: BooleanArray) {
        for (cy in centers) {
            for (cx in centers) {
                val nearTopLeft = cx <= 8 && cy <= 8
                val nearTopRight = cx >= size - 9 && cy <= 8
                val nearBottomLeft = cx <= 8 && cy >= size - 9
                if (nearTopLeft || nearTopRight || nearBottomLeft) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFunc(size, cx + dx, cy + dy, dist != 1, modules, isFunc)
                    }
                }
            }
        }
    }

    private fun reserveFormatAndVersionAreas(size: Int, version: Int, modules: BooleanArray, isFunc: BooleanArray) {
        for (i in 0..8) {
            if (i != 6) {
                setFunc(size, 8, i, false, modules, isFunc)
                setFunc(size, i, 8, false, modules, isFunc)
            }
        }
        for (i in 0..7) {
            setFunc(size, size - 1 - i, 8, false, modules, isFunc)
            setFunc(size, 8, size - 1 - i, false, modules, isFunc)
        }
        // Dark module always at (8, 4*version + 9) == (8, size - 8)
        setFunc(size, 8, size - 8, true, modules, isFunc)

        if (version >= 7) {
            for (i in 0 until 6) {
                for (j in 0 until 3) {
                    setFunc(size, size - 11 + j, i, false, modules, isFunc)
                    setFunc(size, i, size - 11 + j, false, modules, isFunc)
                }
            }
        }
    }

    private fun placeDataBits(size: Int, codewords: ByteArray, modules: BooleanArray, isFunc: BooleanArray) {
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var upward = true
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right-- // Skip vertical timing column
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    val idx = y * size + x
                    if (!isFunc[idx]) {
                        val dark = if (bitIdx < totalBits) {
                            ((codewords[bitIdx ushr 3].toInt() ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else {
                            false
                        }
                        modules[idx] = dark
                        bitIdx++
                    }
                }
            }
            upward = !upward
            right -= 2
        }
    }

    private fun applyMask(size: Int, mask: Int, modules: BooleanArray, isFunc: BooleanArray) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                val idx = y * size + x
                if (isFunc[idx]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> ((y / 2) + (x / 3)) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                    else -> false
                }
                if (invert) modules[idx] = !modules[idx]
            }
        }
    }

    private fun drawFormatBits(size: Int, mask: Int, modules: BooleanArray) {
        // ECC Level L = 01 (2 bits) + 3-bit mask -> 5-bit data
        val data = (0b01 shl 3) or mask
        var rem = data
        for (i in 0 until 10) rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        val bits = ((data shl 10) or rem) xor 0x5412

        // First copy around top-left finder
        for (i in 0..5) modules[i * size + 8] = ((bits ushr i) and 1) != 0
        modules[7 * size + 8] = ((bits ushr 6) and 1) != 0
        modules[8 * size + 8] = ((bits ushr 7) and 1) != 0
        modules[8 * size + 7] = ((bits ushr 8) and 1) != 0
        for (i in 9..14) modules[8 * size + (14 - i)] = ((bits ushr i) and 1) != 0

        // Second copy split between top-right & bottom-left
        for (i in 0..7) modules[8 * size + (size - 1 - i)] = ((bits ushr i) and 1) != 0
        for (i in 8..14) modules[(size - 15 + i) * size + 8] = ((bits ushr i) and 1) != 0
        modules[(size - 8) * size + 8] = true
    }

    private fun drawVersionBits(size: Int, version: Int, modules: BooleanArray) {
        var rem = version
        for (i in 0 until 12) rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
        val bits = (version shl 12) or rem
        for (i in 0 until 18) {
            val dark = ((bits ushr i) and 1) != 0
            val a = size - 11 + (i % 3)
            val b = i / 3
            modules[b * size + a] = dark
            modules[a * size + b] = dark
        }
    }

    private fun computePenalty(size: Int, m: BooleanArray): Int {
        var score = 0
        // Rule 1: 5+ consecutive same-color modules in rows/cols
        for (y in 0 until size) {
            var runColor = m[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = m[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = m[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = m[y * size + x]
                if (c == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        // Rule 2: 2x2 same-color blocks
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = m[y * size + x]
                if (c == m[y * size + x + 1] && c == m[(y + 1) * size + x] && c == m[(y + 1) * size + x + 1]) {
                    score += 3
                }
            }
        }
        // Rule 4: dark ratio balance
        var darkCount = 0
        for (b in m) if (b) darkCount++
        val pct = (darkCount * 100) / (size * size)
        val diff = kotlin.math.abs(pct - 50) / 5
        score += diff * 10
        return score
    }

    private class BitBuffer {
        private var buf = ByteArray(64)
        var length = 0
            private set

        fun append(value: Int, bitCount: Int) {
            for (i in bitCount - 1 downTo 0) {
                val byteIdx = length ushr 3
                if (byteIdx >= buf.size) buf = buf.copyOf(buf.size * 2)
                if (((value ushr i) and 1) != 0) {
                    buf[byteIdx] = (buf[byteIdx].toInt() or (1 shl (7 - (length and 7)))).toByte()
                }
                length++
            }
        }

        fun toByteArray(): ByteArray = buf.copyOf((length + 7) / 8)
    }
}
