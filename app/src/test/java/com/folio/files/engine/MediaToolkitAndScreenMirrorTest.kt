package com.folio.files.engine

import com.folio.files.lan.LanScreenMirrorEngine
import com.folio.files.lan.LanWebServer
import com.folio.files.lan.ScreenResolutionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class MediaToolkitAndScreenMirrorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun mediaToolkitMathAndContainerHelpersWorkCorrectly() {
        assertEquals(1, MediaToolkitEngine.calculateSampleSize(1080, 1920, 0))
        assertEquals(2, MediaToolkitEngine.calculateSampleSize(4000, 3000, 1920))
        assertEquals(4, MediaToolkitEngine.calculateSampleSize(8000, 6000, 1920))

        assertEquals(1920 to 1080, MediaToolkitEngine.calculateTargetDimensions(3840, 2160, 1920))
        assertEquals(800 to 600, MediaToolkitEngine.calculateTargetDimensions(800, 600, 1920))

        assertEquals("m4a", MediaToolkitEngine.chooseAudioContainerForMime("audio/mp4a-latm")?.second)
        assertEquals("m4a", MediaToolkitEngine.chooseAudioContainerForMime("audio/mpeg")?.second)
        assertEquals("webm", MediaToolkitEngine.chooseAudioContainerForMime("audio/opus")?.second)
        assertNull(MediaToolkitEngine.chooseAudioContainerForMime("audio/flac"))

        val dir = tempFolder.newFolder("out")
        File(dir, "photo_opt.jpg").writeBytes(ByteArray(4))
        val unique = MediaToolkitEngine.resolveNonConflictingFile(dir, "photo_opt.jpg")
        assertEquals("photo_opt (1).jpg", unique.name)
    }

    @Test
    fun screenMirrorDimensionsScaleCleanlyToEvenPixelsWithoutUpscaling() {
        // Honor Magic5 Pro portrait: 1312 x 2848
        assertEquals(1312 to 2848, LanScreenMirrorEngine.computeCaptureDimensions(1312, 2848, ScreenResolutionPreset.NATIVE))
        val (w1080, h1080) = LanScreenMirrorEngine.computeCaptureDimensions(1312, 2848, ScreenResolutionPreset.P1080)
        assertEquals(1080, w1080)
        assertEquals(0, h1080 % 2)
        assertTrue(h1080 in 2340..2350)

        val (w720, h720) = LanScreenMirrorEngine.computeCaptureDimensions(1312, 2848, ScreenResolutionPreset.P720)
        assertEquals(720, w720)
        assertEquals(0, h720 % 2)

        // Landscape orientation: 2848 x 1312 -> short edge is height!
        val (lw720, lh720) = LanScreenMirrorEngine.computeCaptureDimensions(2848, 1312, ScreenResolutionPreset.P720)
        assertEquals(720, lh720)
        assertEquals(0, lw720 % 2)
        assertTrue(lw720 > lh720)

        // Small screen must never upscale
        assertEquals(640 to 960, LanScreenMirrorEngine.computeCaptureDimensions(640, 960, ScreenResolutionPreset.P1080))
    }

    @Test
    fun lanServerScreenStatsAndConfigEndpointsWorkOverHttp() {
        val mirror = LanScreenMirrorEngine()
        val root = tempFolder.newFolder("lan_root")
        val server = LanWebServer(
            deviceName = "TestPhone",
            webHtmlProvider = { "<html>ok</html>".toByteArray(StandardCharsets.UTF_8) },
            allowedTrashRootsProvider = { listOf(root.absolutePath) },
            screenMirror = mirror
        )
        val started = server.start(
            sharedRootPath = root.absolutePath,
            sharedRootLabel = "Test",
            pinEnabled = false,
            bindHost = "127.0.0.1",
            preferredPort = 0
        ).getOrThrow()

        try {
            val base = "http://127.0.0.1:${started.port}"

            // GET /api/screen/stats
            val statsConn = (URL("$base/api/screen/stats").openConnection() as HttpURLConnection)
            assertEquals(200, statsConn.responseCode)
            val statsBody = statsConn.inputStream.bufferedReader().readText()
            assertTrue(statsBody.contains("\"isSharing\":false"))
            assertTrue(statsBody.contains("\"resolution\":\"720p\""))

            // POST /api/screen/config
            val cfgConn = (URL("$base/api/screen/config").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            cfgConn.outputStream.use {
                it.write("""{"resolution":"1080p","fps":60,"quality":95}""".toByteArray(StandardCharsets.UTF_8))
            }
            assertEquals(200, cfgConn.responseCode)
            val cfgBody = cfgConn.inputStream.bufferedReader().readText()
            assertTrue(cfgBody.contains("\"resolution\":\"1080p\""))
            assertTrue(cfgBody.contains("\"targetFps\":60"))
            assertTrue(cfgBody.contains("\"quality\":95"))
            assertEquals(ScreenResolutionPreset.P1080, mirror.stats.value.resolutionPreset)
            assertEquals(60, mirror.stats.value.targetFps)
            assertEquals(95, mirror.stats.value.jpegQuality)
        } finally {
            server.stop()
            mirror.stop()
        }
    }
}
