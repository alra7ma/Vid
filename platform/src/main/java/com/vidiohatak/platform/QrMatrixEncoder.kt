package com.vidiohatak.platform

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, Level L, Versions 1..4)
 * supporting URLs up to ~78 bytes (sufficient for http://192.168.xxx.xxx:xxxxx)
 * with genuine Reed-Solomon GF(256) ECC and no external network/library dependency.
 */
object QrMatrixEncoder {

    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val totalCodewords: Int,
        val dataCodewords: Int,
        val eccCodewords: Int,
        val alignmentCenter: Int?
    )

    private val specs = listOf(
        VersionSpec(1, 21, 26, 19, 7, null),
        VersionSpec(2, 25, 44, 34, 10, 18),
        VersionSpec(3, 29, 70, 55, 15, 22),
        VersionSpec(4, 33, 100, 80, 20, 26)
    )

    fun encodeToBitmap(content: String, pixelSize: Int = 512): Bitmap? {
        val matrix = encode(content) ?: return null
        val dim = matrix.size
        val quiet = 2
        val fullDim = dim + quiet * 2
        val scale = (pixelSize / fullDim).coerceAtLeast(4)
        val bmpSize = fullDim * scale
        val pixels = IntArray(bmpSize * bmpSize) { Color.WHITE }

        for (r in 0 until dim) {
            for (c in 0 until dim) {
                if (matrix[r][c]) {
                    val startX = (c + quiet) * scale
                    val startY = (r + quiet) * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (startY + dy) * bmpSize
                        for (dx in 0 until scale) {
                            pixels[rowOffset + startX + dx] = Color.BLACK
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, bmpSize, bmpSize, Bitmap.Config.ARGB_8888)
    }

    fun encode(content: String): Array<BooleanArray>? {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val spec = specs.firstOrNull { bytes.size <= it.dataCodewords - 2 } ?: return null

        val dataBits = ArrayList<Int>(spec.dataCodewords * 8)
        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                dataBits.add((value ushr i) and 1)
            }
        }

        // Byte mode indicator (0100) + 8-bit character count
        pushBits(0b0100, 4)
        pushBits(bytes.size, 8)
        bytes.forEach { b -> pushBits(b.toInt() and 0xFF, 8) }

        val maxBits = spec.dataCodewords * 8
        val termLen = minOf(4, maxBits - dataBits.size)
        repeat(termLen) { dataBits.add(0) }
        while (dataBits.size % 8 != 0) dataBits.add(0)

        var padToggle = true
        while (dataBits.size < maxBits) {
            pushBits(if (padToggle) 0xEC else 0x11, 8)
            padToggle = !padToggle
        }

        val dataCodewords = IntArray(spec.dataCodewords) { idx ->
            var v = 0
            for (b in 0 until 8) {
                v = (v shl 1) or dataBits[idx * 8 + b]
            }
            v
        }

        val ecc = computeReedSolomon(dataCodewords, spec.eccCodewords)
        val allCodewords = IntArray(spec.totalCodewords)
        System.arraycopy(dataCodewords, 0, allCodewords, 0, dataCodewords.size)
        System.arraycopy(ecc, 0, allCodewords, dataCodewords.size, ecc.size)

        val size = spec.size
        val modules = Array(size) { BooleanArray(size) }
        val reserved = Array(size) { BooleanArray(size) }

        placeFinderPattern(modules, reserved, 0, 0)
        placeFinderPattern(modules, reserved, size - 7, 0)
        placeFinderPattern(modules, reserved, 0, size - 7)
        spec.alignmentCenter?.let { center ->
            placeAlignmentPattern(modules, reserved, center, center)
        }
        placeTimingPatterns(modules, reserved)
        // Dark module + reserve format info strips
        modules[size - 8][8] = true
        reserved[size - 8][8] = true
        reserveFormatInfo(reserved, size)

        // Place data bits in zig-zag order
        var bitIdx = 0
        val totalBits = allCodewords.size * 8
        var col = size - 1
        var upward = true
        while (col > 0) {
            if (col == 6) col--
            val rows = if (upward) (size - 1 downTo 0) else (0 until size)
            for (row in rows) {
                for (dx in 0..1) {
                    val c = col - dx
                    if (!reserved[row][c]) {
                        val bit = if (bitIdx < totalBits) {
                            val cw = allCodewords[bitIdx ushr 3]
                            (cw ushr (7 - (bitIdx and 7))) and 1
                        } else 0
                        bitIdx++
                        val masked = if ((row + c) % 2 == 0) (bit xor 1) else bit
                        modules[row][c] = masked == 1
                    }
                }
            }
            col -= 2
            upward = !upward
        }

        // Format info for ECC Level L (01), Mask 0 (000) -> 15-bit BCH + mask 101010000010010 -> 0x77C4
        writeFormatInfo(modules, size, 0b111011111000100)
        return modules
    }

    private fun placeFinderPattern(modules: Array<BooleanArray>, reserved: Array<BooleanArray>, r0: Int, c0: Int) {
        val size = modules.size
        for (dr in -1..7) {
            for (dc in -1..7) {
                val r = r0 + dr
                val c = c0 + dc
                if (r !in 0 until size || c !in 0 until size) continue
                reserved[r][c] = true
                modules[r][c] = dr in 0..6 && dc in 0..6 && (
                    dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr in 2..4 && dc in 2..4)
                    )
            }
        }
    }

    private fun placeAlignmentPattern(modules: Array<BooleanArray>, reserved: Array<BooleanArray>, rCenter: Int, cCenter: Int) {
        for (dr in -2..2) {
            for (dc in -2..2) {
                val r = rCenter + dr
                val c = cCenter + dc
                reserved[r][c] = true
                modules[r][c] = maxOf(abs(dr), abs(dc)) != 1
            }
        }
    }

    private fun placeTimingPatterns(modules: Array<BooleanArray>, reserved: Array<BooleanArray>) {
        val size = modules.size
        for (i in 8 until size - 8) {
            val isDark = i % 2 == 0
            if (!reserved[6][i]) {
                reserved[6][i] = true
                modules[6][i] = isDark
            }
            if (!reserved[i][6]) {
                reserved[i][6] = true
                modules[i][6] = isDark
            }
        }
    }

    private fun reserveFormatInfo(reserved: Array<BooleanArray>, size: Int) {
        for (i in 0..8) {
            if (i != 6) {
                reserved[8][i] = true
                reserved[i][8] = true
            }
        }
        for (i in 0..6) reserved[size - 1 - i][8] = true
        for (i in 0..7) reserved[8][size - 1 - i] = true
    }

    private fun writeFormatInfo(modules: Array<BooleanArray>, size: Int, formatBits: Int) {
        for (i in 0..14) {
            val bit = ((formatBits ushr (14 - i)) and 1) == 1
            if (i < 6) modules[8][i] = bit
            else if (i == 6) modules[8][7] = bit
            else if (i == 7) modules[8][8] = bit
            else if (i == 8) modules[7][8] = bit
            else modules[14 - i][8] = bit

            if (i < 7) modules[size - 1 - i][8] = bit
            else modules[8][size - 15 + i] = bit
        }
    }

    private fun computeReedSolomon(data: IntArray, eccCount: Int): IntArray {
        val gfExp = IntArray(512)
        val gfLog = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) gfExp[i] = gfExp[i - 255]

        fun gfMul(a: Int, b: Int): Int =
            if (a == 0 || b == 0) 0 else gfExp[gfLog[a] + gfLog[b]]

        var gen = intArrayOf(1)
        for (i in 0 until eccCount) {
            val factor = intArrayOf(1, gfExp[i])
            val next = IntArray(gen.size + 1)
            for (j in gen.indices) {
                for (k in factor.indices) {
                    next[j + k] = next[j + k] xor gfMul(gen[j], factor[k])
                }
            }
            gen = next
        }

        val res = IntArray(eccCount)
        for (d in data) {
            val factor = d xor res[0]
            System.arraycopy(res, 1, res, 0, eccCount - 1)
            res[eccCount - 1] = 0
            for (j in 0 until eccCount) {
                res[j] = res[j] xor gfMul(gen[j + 1], factor)
            }
        }
        return res
    }
}
