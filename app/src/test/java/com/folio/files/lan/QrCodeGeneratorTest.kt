package com.folio.files.lan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeGeneratorTest {

    @Test
    fun encodesLanAndOneTimeQrUrlsWithValidFinderTimingAndDarkModule() {
        val urls = listOf(
            "http://192.168.1.8:8899",
            "http://192.168.31.65:8899/?qr=AbCdEf1234567890XY",
            "http://10.0.0.42:8899/?qr=" + "A".repeat(120)
        )
        for (url in urls) {
            val matrix = QrCodeGenerator.encode(url)
            assertTrue("QR size should be >= 21 and (size-17)%4==0", matrix.size >= 21 && (matrix.size - 17) % 4 == 0)
            assertEquals(matrix.size * matrix.size, matrix.modules.size)

            // Verify all 3 finder patterns (7x7 outer ring dark, 3x3 center dark)
            val corners = listOf(0 to 0, (matrix.size - 7) to 0, 0 to (matrix.size - 7))
            for ((ox, oy) in corners) {
                for (i in 0..6) {
                    assertTrue(matrix.get(ox + i, oy))
                    assertTrue(matrix.get(ox + i, oy + 6))
                    assertTrue(matrix.get(ox, oy + i))
                    assertTrue(matrix.get(ox + 6, oy + i))
                }
                for (dy in 2..4) {
                    for (dx in 2..4) {
                        assertTrue(matrix.get(ox + dx, oy + dy))
                    }
                }
                assertFalse(matrix.get(ox + 1, oy + 1))
            }

            // Verify ISO 18004 always-dark module at (8, size - 8)
            assertTrue(matrix.get(8, matrix.size - 8))

            // Verify timing patterns alternate on row 6 and col 6
            for (i in 8 until matrix.size - 8) {
                assertEquals(i % 2 == 0, matrix.get(i, 6))
                assertEquals(i % 2 == 0, matrix.get(6, i))
            }

            // Verify reasonable dark/light balance (mask penalty selection working)
            val darkCount = matrix.modules.count { it }
            val ratio = darkCount.toDouble() / matrix.modules.size.toDouble()
            assertTrue("Dark ratio $ratio out of reasonable range", ratio in 0.25..0.75)
        }
    }

    @Test
    fun identicalInputProducesDeterministicQrMatrix() {
        val a = QrCodeGenerator.encode("http://192.168.31.65:8899/?qr=testToken123")
        val b = QrCodeGenerator.encode("http://192.168.31.65:8899/?qr=testToken123")
        assertEquals(a, b)
    }
}
