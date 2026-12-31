package com.folio.files.lan

import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanQrScannerEngineTest {

    @Test
    fun parseLanConnectionUrlAcceptsQrTokenIpv4Ipv6AndBareHostPort() {
        val qrTarget = LanQrScannerEngine.parseLanConnectionUrl("http://192.168.31.47:8899/?qr=AbCd1234EfGh5678")
        assertNotNull(qrTarget)
        assertEquals("http://192.168.31.47:8899/?qr=AbCd1234EfGh5678", qrTarget!!.url)
        assertEquals("192.168.31.47:8899", qrTarget.hostPort)
        assertEquals("远程 · 192.168.31.47", qrTarget.title)
        assertTrue(qrTarget.isQrAutoLogin)

        val bareTarget = LanQrScannerEngine.parseLanConnectionUrl("  192.168.1.88:8899  ")
        assertNotNull(bareTarget)
        assertEquals("http://192.168.1.88:8899/", bareTarget!!.url)
        assertEquals("192.168.1.88:8899", bareTarget.hostPort)
        assertFalse(bareTarget.isQrAutoLogin)

        val ipv6Target = LanQrScannerEngine.parseLanConnectionUrl("http://[fe80::1]:8899/")
        assertNotNull(ipv6Target)
        assertEquals("[fe80::1]:8899", ipv6Target!!.hostPort)
    }

    @Test
    fun parseLanConnectionUrlRejectsUnsafeAndNonUrlPayloads() {
        assertNull(LanQrScannerEngine.parseLanConnectionUrl(""))
        assertNull(LanQrScannerEngine.parseLanConnectionUrl("just some random wifi text"))
        assertNull(LanQrScannerEngine.parseLanConnectionUrl("javascript:alert(1)"))
        assertNull(LanQrScannerEngine.parseLanConnectionUrl("file:///etc/passwd"))
        assertNull(LanQrScannerEngine.parseLanConnectionUrl("weixin://wxpay/bizpayurl?pr=123"))
    }

    @Test
    fun roundTripQrGeneratorAndDecoderViaArgbAndStridedYuvPlane() {
        val originalUrl = "http://192.168.31.47:8899/?qr=XyZ987654321AbCd"
        val matrix = QrCodeGenerator.encode(originalUrl)
        val quiet = 4
        val scale = 8
        val imgSide = (matrix.size + quiet * 2) * scale

        // 1. Render to ARGB pixels (simulating gallery screenshot)
        val argb = IntArray(imgSide * imgSide) { 0xFFFFFFFF.toInt() }
        for (my in 0 until matrix.size) {
            for (mx in 0 until matrix.size) {
                if (matrix.get(mx, my)) {
                    val x0 = (mx + quiet) * scale
                    val y0 = (my + quiet) * scale
                    for (dy in 0 until scale) {
                        val rowOff = (y0 + dy) * imgSide + x0
                        for (dx in 0 until scale) {
                            argb[rowOff + dx] = 0xFF000000.toInt()
                        }
                    }
                }
            }
        }
        val decodedFromArgb = LanQrScannerEngine.decodeQrFromArgbPixels(argb, imgSide, imgSide)
        assertEquals(originalUrl, decodedFromArgb)

        // 2. Render to strided YUV Y-plane (rowStride > width, simulating Camera2 YUV_420_888)
        val rowStride = imgSide + 32
        val yPlane = ByteArray(rowStride * imgSide) { 0xE8.toByte() }
        for (y in 0 until imgSide) {
            for (x in 0 until imgSide) {
                val dark = argb[y * imgSide + x] == 0xFF000000.toInt()
                yPlane[y * rowStride + x] = if (dark) 0x12.toByte() else 0xEE.toByte()
            }
        }
        val decodedFromYuv = LanQrScannerEngine.decodeQrFromYuvPlane(
            yData = yPlane,
            width = imgSide,
            height = imgSide,
            rowStride = rowStride,
            pixelStride = 1
        )
        assertEquals(originalUrl, decodedFromYuv)
        val parsed = LanQrScannerEngine.parseLanConnectionUrl(decodedFromYuv!!)
        assertNotNull(parsed)
        assertTrue(parsed!!.isQrAutoLogin)
    }

    @Test
    fun resolveRotatedDisplayDimensionsRestoresPortraitAfterLandscape() {
        // Portrait-natural phone panel (1312 x 2848): ROTATION_90 -> landscape, ROTATION_0 -> portrait
        assertEquals(
            2848 to 1312,
            LanScreenMirrorEngine.resolveRotatedDisplayDimensions(1312, 2848, Surface.ROTATION_90)
        )
        assertEquals(
            2848 to 1312,
            LanScreenMirrorEngine.resolveRotatedDisplayDimensions(1312, 2848, Surface.ROTATION_270)
        )
        assertEquals(
            1312 to 2848,
            LanScreenMirrorEngine.resolveRotatedDisplayDimensions(1312, 2848, Surface.ROTATION_0)
        )
        assertEquals(
            1312 to 2848,
            LanScreenMirrorEngine.resolveRotatedDisplayDimensions(1312, 2848, Surface.ROTATION_180)
        )
    }

    @Test
    fun parseUserAgentLabelIdentifiesFolioAndroidClient() {
        assertEquals(
            "Android · Folio",
            LanWebServer.parseUserAgentLabel(
                "Mozilla/5.0 (Linux; Android 15; PGT-AN10) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36 FolioAndroidClient/1.12.0",
                viaWebDav = false
            )
        )
    }
}
