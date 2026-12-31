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

    @Test
    fun webSocketRfc6455HandshakeAndFastTouchPathWorkCleanly() {
        // Official RFC 6455 Section 1.3 handshake vector
        assertEquals(
            "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            LanWebServer.computeWebSocketAcceptKey("dGhlIHNhbXBsZSBub25jZQ==")
        )

        val fake = FakeShizukuService()
        val rc = LanRemoteControlEngine(
            context = null,
            shizukuServiceProvider = { fake },
            displayDimensionsProvider = { 1000 to 2000 }
        )
        assertTrue(rc.executeFastTouch('d', 0.25, 0.5).first)
        assertTrue(rc.executeFastTouch('m', 0.30, 0.45).first)
        assertTrue(rc.executeFastTouch('u', 0.30, 0.45).first)
        assertEquals(3, fake.touchLog.size)
        assertEquals(MotionEvent.ACTION_DOWN, fake.touchLog[0].first)
        assertEquals(MotionEvent.ACTION_MOVE, fake.touchLog[1].first)
        assertEquals(MotionEvent.ACTION_UP, fake.touchLog[2].first)
    }

    @Test
    fun webSocketEndpointUpgradesAndHandlesMaskedFrames() {
        val fake = FakeShizukuService()
        val mirror = LanScreenMirrorEngine()
        val rc = LanRemoteControlEngine(
            context = null,
            shizukuServiceProvider = { fake },
            displayDimensionsProvider = { 1312 to 2848 }
        )
        val root = tempFolder.newFolder("ws_root")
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
            java.net.Socket("127.0.0.1", started.port).use { sock ->
                sock.soTimeout = 3000
                val out = sock.getOutputStream()
                val inp = sock.getInputStream()
                val req = (
                    "GET /api/screen/ws HTTP/1.1\r\n" +
                        "Host: 127.0.0.1:${started.port}\r\n" +
                        "Upgrade: websocket\r\n" +
                        "Connection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                        "Sec-WebSocket-Version: 13\r\n\r\n"
                    ).toByteArray(StandardCharsets.ISO_8859_1)
                out.write(req)
                out.flush()

                // Read HTTP 101 Switching Protocols response headers
                val respBuf = ByteArray(512)
                var total = 0
                var respText = ""
                while (total < respBuf.size) {
                    val n = inp.read(respBuf, total, respBuf.size - total)
                    if (n <= 0) break
                    total += n
                    respText = String(respBuf, 0, total, StandardCharsets.ISO_8859_1)
                    if (respText.contains("\r\n\r\n")) break
                }
                assertTrue(respText.startsWith("HTTP/1.1 101"))
                assertTrue(respText.contains("Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo="))

                // Send a masked RFC 6455 Ping (opcode 0x9) and verify Pong (opcode 0xA)
                val mask = byteArrayOf(0x12, 0x34, 0x56, 0x78)
                val pingPayload = "hi".toByteArray(StandardCharsets.UTF_8)
                val maskedPing = ByteArray(pingPayload.size) { i -> (pingPayload[i].toInt() xor mask[i and 3].toInt()).toByte() }
                out.write(byteArrayOf(0x89.toByte(), (0x80 or pingPayload.size).toByte()) + mask + maskedPing)
                out.flush()

                val b0 = inp.read()
                val b1 = inp.read()
                assertEquals(0x8A, b0) // FIN + Pong
                assertEquals(2, b1)
                val pong = ByteArray(2)
                assertEquals(2, inp.read(pong))
                assertEquals("hi", String(pong, StandardCharsets.UTF_8))
            }
        } finally {
            server.stop()
            mirror.stop()
        }
    }

    @Test
    fun requestControlAuthEndpointInvokesTriggerAndRespectsReadOnly() {
        val dir = java.nio.file.Files.createTempDirectory("lan_auth_trigger").toFile()
        val mirror = LanScreenMirrorEngine()
        val rc = LanRemoteControlEngine(displayDimensionsProvider = { 1080 to 2400 })
        var triggeredCount = 0
        val server = LanWebServer(
            deviceName = "TestPhone",
            webHtmlProvider = { "<html></html>".toByteArray() },
            allowedTrashRootsProvider = { listOf(dir.absolutePath) },
            screenMirror = mirror,
            remoteControl = rc,
            onRequestRemoteControlAuth = {
                triggeredCount++
                true to "ok-opened"
            }
        )
        try {
            val st = server.start(dir.absolutePath, "Root", pinEnabled = false, readOnly = false).getOrThrow()

            // Normal mode -> triggers 1-tap auth callback and returns 200
            val conn1 = (java.net.URL("http://127.0.0.1:${st.port}/api/screen/request-control-auth").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            assertEquals(200, conn1.responseCode)
            assertEquals(1, triggeredCount)
            conn1.disconnect()

            // Read-only mode -> refuses with 403 and does not trigger
            server.updateSettings(readOnly = true)
            val conn2 = (java.net.URL("http://127.0.0.1:${st.port}/api/screen/request-control-auth").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
            }
            assertEquals(403, conn2.responseCode)
            assertEquals(1, triggeredCount)
            conn2.disconnect()
        } finally {
            server.stop()
            mirror.stop()
            dir.deleteRecursively()
        }
    }
}
