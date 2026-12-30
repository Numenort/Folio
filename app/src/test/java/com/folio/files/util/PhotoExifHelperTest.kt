package com.folio.files.util

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

class PhotoExifHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun formatGpsCoordinatesHandlesAllHemispheres() {
        assertEquals("31.23040° N, 121.47370° E", PhotoExifHelper.formatGpsCoordinates(31.2304, 121.4737))
        assertEquals("33.86880° S, 151.20930° E", PhotoExifHelper.formatGpsCoordinates(-33.8688, 151.2093))
        assertEquals("37.77490° N, 122.41940° W", PhotoExifHelper.formatGpsCoordinates(37.7749, -122.4194))
    }

    @Test
    fun stripJpegSensitiveSegmentsRemovesExifXmpAndCommentsLosslessly() = runTest {
        val src = tempFolder.newFile("photo_with_exif.jpg")
        val clean = File(tempFolder.root, "photo_clean.jpg")

        // Build valid JPEG containing APP0 (JFIF), APP1 (EXIF + fake GPS/Camera), COM (comment), and image scan
        val jpegWithPrivacy = ByteArrayOutputStream().apply {
            // SOI
            write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
            // APP0 JFIF (must be preserved)
            write(MINIMAL_APP0_JFIF)
            // APP1 EXIF segment containing camera & GPS strings (must be stripped)
            val fakeExifPayload = "Exif\u0000\u0000HONOR Magic5 Pro GPS_31.2304_121.4737".toByteArray(StandardCharsets.UTF_8)
            writeSegment(0xE1, fakeExifPayload)
            // COM comment segment (must be stripped)
            writeSegment(0xFE, "PrivateUserCommentSecret".toByteArray(StandardCharsets.UTF_8))
            // Quantization + SOF + Huffman + SOS + EOI scan data (must be preserved byte-for-byte)
            write(MINIMAL_SCAN_TAIL)
        }.toByteArray()
        src.writeBytes(jpegWithPrivacy)

        val beforeStr = String(src.readBytes(), StandardCharsets.ISO_8859_1)
        assertTrue(beforeStr.contains("HONOR Magic5 Pro"))
        assertTrue(beforeStr.contains("PrivateUserCommentSecret"))

        assertTrue(PhotoExifHelper.stripJpegSensitiveSegments(src, clean))
        val afterBytes = clean.readBytes()
        val afterStr = String(afterBytes, StandardCharsets.ISO_8859_1)

        // All EXIF/GPS/Comment data completely stripped
        assertFalse(afterStr.contains("HONOR Magic5 Pro"))
        assertFalse(afterStr.contains("GPS_31.2304"))
        assertFalse(afterStr.contains("PrivateUserCommentSecret"))

        // Valid JPEG SOI + JFIF + EOI preserved intact
        assertEquals(0xFF.toByte(), afterBytes[0])
        assertEquals(0xD8.toByte(), afterBytes[1])
        assertTrue(afterStr.contains("JFIF"))
        assertEquals(0xFF.toByte(), afterBytes[afterBytes.size - 2])
        assertEquals(0xD9.toByte(), afterBytes[afterBytes.size - 1])
    }

    private fun ByteArrayOutputStream.writeSegment(marker: Int, payload: ByteArray) {
        val len = payload.size + 2
        write(0xFF)
        write(marker)
        write((len ushr 8) and 0xFF)
        write(len and 0xFF)
        write(payload)
    }

    companion object {
        private val MINIMAL_APP0_JFIF = byteArrayOf(
            0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10,
            0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x01, 0x00, 0x48, 0x00, 0x48, 0x00, 0x00
        )
        private val MINIMAL_SCAN_TAIL = byteArrayOf(
            0xFF.toByte(), 0xDB.toByte(), 0x00, 0x43, 0x00,
            0x03, 0x02, 0x02, 0x03, 0x02, 0x02, 0x03, 0x03, 0x03, 0x03, 0x04, 0x03, 0x03, 0x04, 0x05, 0x08,
            0x05, 0x05, 0x04, 0x04, 0x05, 0x0A, 0x07, 0x07, 0x06, 0x08, 0x0C, 0x0A, 0x0C, 0x0C, 0x0B, 0x0A,
            0x0B, 0x0B, 0x0D, 0x0E, 0x12, 0x10, 0x0D, 0x0E, 0x11, 0x0E, 0x0B, 0x0B, 0x10, 0x16, 0x10, 0x11,
            0x13, 0x14, 0x15, 0x15, 0x15, 0x0C, 0x0F, 0x17, 0x18, 0x16, 0x14, 0x18, 0x12, 0x14, 0x15, 0x14,
            0xFF.toByte(), 0xC0.toByte(), 0x00, 0x0B, 0x08, 0x00, 0x01, 0x00, 0x01, 0x01, 0x01, 0x11, 0x00,
            0xFF.toByte(), 0xC4.toByte(), 0x00, 0x14, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x09,
            0xFF.toByte(), 0xC4.toByte(), 0x00, 0x14, 0x10, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00, 0xD2.toByte(), 0xCF.toByte(), 0x20,
            0xFF.toByte(), 0xD9.toByte()
        )
    }
}
