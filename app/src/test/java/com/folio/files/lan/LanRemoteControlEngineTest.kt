package com.folio.files.lan

import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.MotionEvent
import com.folio.files.shizuku.IShizukuFileService
import com.folio.files.shizuku.ShizukuFileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class LanRemoteControlEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeShizukuService : IShizukuFileService.Stub() {
        val touchLog = mutableListOf<Triple<Int, Float, Float>>()
        val swipeLog = mutableListOf<FloatArray>()
        val keyLog = mutableListOf<Int>()
        val inputCmdLog = mutableListOf<List<String>>()

        override fun destroy() = Unit
        override fun exit() = Unit
        override fun ping(): Boolean = true
        override fun listDirectory(path: String?, showHidden: Boolean): List<ShizukuFileEntry> = emptyList()
        override fun stat(path: String?): ShizukuFileEntry? = null
        override fun mkdirs(path: String?): Boolean = false
        override fun createFile(path: String?): Boolean = false
        override fun rename(fromPath: String?, toPath: String?): Boolean = false
        override fun deleteRecursively(path: String?): Boolean = false
        override fun copy(fromPath: String?, toPath: String?, overwrite: Boolean): Boolean = false
        override fun move(fromPath: String?, toPath: String?, overwrite: Boolean): Boolean = false
        override fun readBytes(path: String?, offset: Long, length: Int): ByteArray = ByteArray(0)
        override fun openRead(path: String?): ParcelFileDescriptor? = null
        override fun openWrite(path: String?, truncate: Boolean): ParcelFileDescriptor? = null
        override fun calculateSize(path: String?): Long = 0L
        override fun search(rootPath: String?, query: String?, showHidden: Boolean, maxResults: Int): List<ShizukuFileEntry> = emptyList()
        override fun openDirectoryStream(path: String?, showHidden: Boolean): ParcelFileDescriptor? = null
        override fun invalidateSizeCache(path: String?) = Unit

        override fun injectTouchEvent(action: Int, x: Float, y: Float): Boolean {
            touchLog.add(Triple(action, x, y))
            return true
        }

        override fun injectSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Int): Boolean {
            swipeLog.add(floatArrayOf(x1, y1, x2, y2, durationMs.toFloat()))
            return true
        }

        override fun injectKeyEvent(keyCode: Int): Boolean {
            keyLog.add(keyCode)
            return true
        }

        override fun runInputCommand(subcommand: String?, a1: String?, a2: String?, a3: String?, a4: String?, a5: String?): Boolean {
            inputCmdLog.add(listOfNotNull(subcommand, a1, a2, a3, a4, a5).filter { it.isNotEmpty() })
            return true
        }
    }

    @Test
    fun normalizedCoordinateMapperClampsAndScalesAccurately() {
        val (x0, y0) = LanRemoteControlEngine.mapNormalizedToScreenPx(0.0, 0.0, 1312, 2848)
        assertEquals(0f, x0, 0.01f)
        assertEquals(0f, y0, 0.01f)

        val (xMid, yMid) = LanRemoteControlEngine.mapNormalizedToScreenPx(0.5, 0.5, 1312, 2848)
        assertEquals(655.5f, xMid, 1.0f)
        assertEquals(1423.5f, yMid, 1.0f)

        val (xClamp, yClamp) = LanRemoteControlEngine.mapNormalizedToScreenPx(1.5, -0.4, 1312, 2848)
        assertEquals(1311f, xClamp, 0.01f)
        assertEquals(0f, yClamp, 0.01f)
    }

    @Test
    fun keyCodeResolverMapsAllNavigationAndHardwareKeys() {
        assertEquals(KeyEvent.KEYCODE_BACK, LanRemoteControlEngine.resolveKeyCode("back"))
        assertEquals(KeyEvent.KEYCODE_HOME, LanRemoteControlEngine.resolveKeyCode("home"))
        assertEquals(KeyEvent.KEYCODE_APP_SWITCH, LanRemoteControlEngine.resolveKeyCode("recents"))
        assertEquals(KeyEvent.KEYCODE_POWER, LanRemoteControlEngine.resolveKeyCode("power"))
        assertEquals(KeyEvent.KEYCODE_VOLUME_UP, LanRemoteControlEngine.resolveKeyCode("vol_up"))
        assertEquals(KeyEvent.KEYCODE_VOLUME_DOWN, LanRemoteControlEngine.resolveKeyCode("vol_down"))
        assertEquals(KeyEvent.KEYCODE_DEL, LanRemoteControlEngine.resolveKeyCode("backspace"))
        assertEquals(KeyEvent.KEYCODE_ENTER, LanRemoteControlEngine.resolveKeyCode("enter"))
        assertEquals(42, LanRemoteControlEngine.resolveKeyCode("", 42))
        assertEquals(-1, LanRemoteControlEngine.resolveKeyCode("unknown_key"))
    }

    @Test
    fun shizukuBackendExecutesTouchSwipeKeysAndTextCommands() {
        val fake = FakeShizukuService()
        val rc = LanRemoteControlEngine(
            context = null,
            shizukuServiceProvider = { fake },
            displayDimensionsProvider = { 1000 to 2000 }
        )

        assertEquals(RemoteControlBackend.SHIZUKU, rc.activeBackend())
        assertTrue(rc.statusMap()["controlReady"] == true)

        assertTrue(rc.executeCommand(mapOf("type" to "touch", "action" to "down", "nx" to 0.5, "ny" to 0.25)).first)
        assertTrue(rc.executeCommand(mapOf("type" to "touch", "action" to "move", "nx" to 0.5, "ny" to 0.5)).first)
        assertTrue(rc.executeCommand(mapOf("type" to "touch", "action" to "up", "nx" to 0.5, "ny" to 0.5)).first)
        assertEquals(3, fake.touchLog.size)
        assertEquals(MotionEvent.ACTION_DOWN, fake.touchLog[0].first)
        assertEquals(MotionEvent.ACTION_MOVE, fake.touchLog[1].first)
        assertEquals(MotionEvent.ACTION_UP, fake.touchLog[2].first)

        assertTrue(rc.executeCommand(mapOf("type" to "swipe", "nx1" to 0.5, "ny1" to 0.8, "nx2" to 0.5, "ny2" to 0.2, "durationMs" to 200)).first)
        assertEquals(1, fake.swipeLog.size)

        assertTrue(rc.executeCommand(mapOf("type" to "key", "action" to "back")).first)
        assertTrue(rc.executeCommand(mapOf("type" to "key", "action" to "vol_up")).first)
        assertEquals(listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP), fake.keyLog)

        // Notifications triggers a top-edge pull-down swipe in Shizuku mode
        assertTrue(rc.executeCommand(mapOf("type" to "key", "action" to "notifications")).first)
        assertEquals(2, fake.swipeLog.size)

        // Simple ASCII text falls back cleanly when context is null
        assertTrue(rc.executeCommand(mapOf("type" to "text", "text" to "FolioTest")).first)
        assertEquals(listOf("text", "FolioTest"), fake.inputCmdLog.first())

        // Disabled state rejects all commands
        rc.enabled = false
        assertFalse(rc.executeCommand(mapOf("type" to "key", "action" to "home")).first)
    }

    @Test
    fun lanServerControlEndpointEnforcesEnabledAndReadOnlySecurity() {
        val fake = FakeShizukuService()
        val mirror = LanScreenMirrorEngine()
        val rc = LanRemoteControlEngine(
            context = null,
            shizukuServiceProvider = { fake },
            displayDimensionsProvider = { 1312 to 2848 }
        )
        val root = tempFolder.newFolder("ctrl_root")
        val server = LanWebServer(
            deviceName = "TestPhone",
            webHtmlProvider = { "<html>ok</html>".toByteArray(StandardCharsets.UTF_8) },
            allowedTrashRootsProvider = { listOf(root.absolutePath) },
            screenMirror = mirror,
            remoteControl = rc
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

            // /api/screen/stats exposes remote control backend & status
            val stats = (URL("$base/api/screen/stats").openConnection() as HttpURLConnection)
                .inputStream.bufferedReader().readText()
            assertTrue(stats.contains("\"controlBackend\":\"shizuku\""))
            assertTrue(stats.contains("\"controlReady\":true"))

            // When not sharing, POST /api/screen/control returns 503
            val c1 = (URL("$base/api/screen/control").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            c1.outputStream.use { it.write("""{"type":"key","action":"back"}""".toByteArray()) }
            assertEquals(503, c1.responseCode)

            // When phone disables remote control, returns 403
            rc.enabled = false
            val c2 = (URL("$base/api/screen/control").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            c2.outputStream.use { it.write("""{"type":"key","action":"back"}""".toByteArray()) }
            assertEquals(403, c2.responseCode)

            // Read-only mode always blocks control with 403
            rc.enabled = true
            server.updateSettings(readOnly = true)
            val c3 = (URL("$base/api/screen/control").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            c3.outputStream.use { it.write("""{"type":"key","action":"back"}""".toByteArray()) }
            assertEquals(403, c3.responseCode)
        } finally {
            server.stop()
            mirror.stop()
        }
    }
}
