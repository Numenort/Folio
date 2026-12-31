package com.folio.files.engine

import com.folio.files.lan.LanScreenMirrorEngine
import com.folio.files.lan.LanWebServer
import com.folio.files.lan.ScreenResolutionPreset
import com.folio.files.lan.ScreenStreamCodecMode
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
    fun screenMirrorDimensionsScaleCleanlyToMacroblock16WithoutUpscaling() {
        // Honor Magic5 Pro portrait: 1312 x 2848 (already aligned to 16)
        assertEquals(1312 to 2848, LanScreenMirrorEngine.computeCaptureDimensions(1312, 2848, ScreenResolutionPreset.NATIVE))
        val (w1080, h1080) = LanScreenMirrorEngine.computeCaptureDimensions(1312, 2848, ScreenResolutionPreset.P1080)
        assertEquals(1088, w1080)
        assertEquals(0, w1080 % 16)
        assertEquals(0, h1080 % 16)
        assertTrue(h1080 in 2336..2368)

        val (w720, h720) = LanScreenMirrorEngine.computeCaptureDimensions(1312, 2848, ScreenResolutionPreset.P720)
        assertEquals(720, w720)
        assertEquals(0, h720 % 16)

        // Landscape orientation: 2848 x 1312 -> short edge is height!
        val (lw720, lh720) = LanScreenMirrorEngine.computeCaptureDimensions(2848, 1312, ScreenResolutionPreset.P720)
        assertEquals(720, lh720)
        assertEquals(0, lw720 % 16)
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

            // GET /api/screen/stats -> defaults to Hardware H.264 @ 1080p / 60 FPS / 4 Mbps
            val statsConn = (URL("$base/api/screen/stats").openConnection() as HttpURLConnection)
            assertEquals(200, statsConn.responseCode)
            val statsBody = statsConn.inputStream.bufferedReader().readText()
            assertTrue(statsBody.contains("\"isSharing\":false"))
            assertTrue(statsBody.contains("\"codec\":\"h264\""))
            assertTrue(statsBody.contains("\"resolution\":\"1080p\""))
            assertTrue(statsBody.contains("\"targetFps\":60"))
            assertTrue(statsBody.contains("\"bitrateMbps\":4"))

            // GET /api/screen/h264 while not sharing returns 503 cleanly
            val h264Conn = (URL("$base/api/screen/h264").openConnection() as HttpURLConnection)
            assertEquals(503, h264Conn.responseCode)

            // POST /api/screen/config -> switch codec, bitrate, resolution, fps & quality
            val cfgConn = (URL("$base/api/screen/config").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            cfgConn.outputStream.use {
                it.write(
                    """{"codec":"mjpeg","resolution":"720p","fps":30,"bitrateMbps":8,"quality":90}"""
                        .toByteArray(StandardCharsets.UTF_8)
                )
            }
            assertEquals(200, cfgConn.responseCode)
            val cfgBody = cfgConn.inputStream.bufferedReader().readText()
            assertTrue(cfgBody.contains("\"codec\":\"mjpeg\""))
            assertTrue(cfgBody.contains("\"resolution\":\"720p\""))
            assertTrue(cfgBody.contains("\"targetFps\":30"))
            assertTrue(cfgBody.contains("\"bitrateMbps\":8"))
            assertTrue(cfgBody.contains("\"quality\":90"))
            assertEquals(ScreenStreamCodecMode.MJPEG, mirror.stats.value.codecMode)
            assertEquals(ScreenResolutionPreset.P720, mirror.stats.value.resolutionPreset)
            assertEquals(30, mirror.stats.value.targetFps)
            assertEquals(8, mirror.stats.value.bitrateLimitMbps)
            assertEquals(90, mirror.stats.value.jpegQuality)

            // Switch back to H.264 14 Mbps
            val cfg2 = (URL("$base/api/screen/config").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            cfg2.outputStream.use {
                it.write("""{"codec":"h264","bitrateMbps":14,"fps":60}""".toByteArray(StandardCharsets.UTF_8))
            }
            assertEquals(200, cfg2.responseCode)
            assertEquals(ScreenStreamCodecMode.H264, mirror.stats.value.codecMode)
            assertEquals(14, mirror.stats.value.bitrateLimitMbps)
            assertEquals(60, mirror.stats.value.targetFps)
        } finally {
            server.stop()
            mirror.stop()
        }
    }
}
