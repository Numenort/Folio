package com.folio.files.lan

import com.folio.files.util.SimpleJson
import com.folio.files.util.SimpleJson.str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

class LanWebServerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun endToEndPinAuthWindowsUploadRangeDownloadZipAndClipboard() {
        val root = tempFolder.newFolder("lan_root")
        File(root, "hello.txt").writeText("0123456789ABCDEFGHIJ", StandardCharsets.UTF_8)

        val fakeThumbBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        File(root, "photo.jpg").writeBytes(fakeThumbBytes)

        val server = LanWebServer(
            deviceName = "TestPhone",
            webHtmlProvider = { "<html>Folio LAN</html>".toByteArray(StandardCharsets.UTF_8) },
            allowedTrashRootsProvider = { listOf(root.absolutePath) },
            thumbnailProvider = { file, maxDim ->
                if (file.name.endsWith(".jpg") && maxDim in 64..480) fakeThumbBytes else null
            }
        )

        val started = server.start(
            sharedRootPath = root.absolutePath,
            sharedRootLabel = "测试目录",
            pinEnabled = true,
            readOnly = false,
            bindHost = "127.0.0.1",
            preferredPort = 0
        ).getOrThrow()

        try {
            val base = "http://127.0.0.1:${started.port}"

            // 1. Unauthenticated /api/list must be rejected with 401 when PIN enabled
            val unauth = request("$base/api/list", "GET")
            assertEquals(401, unauth.code)

            // 2. Authenticate with PIN and capture HttpOnly session cookie
            val authResp = request(
                "$base/api/auth",
                "POST",
                body = SimpleJson.encode(mapOf("pin" to started.pinCode)).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, authResp.code)
            val cookie = authResp.headers["Set-Cookie"]?.firstOrNull()?.substringBefore(';') ?: ""
            assertTrue(cookie.startsWith("folio_sid="))

            // 3. Upload file using Windows backslash nested path + Chinese filename
            val payload = "来自 Windows 和 Mac 浏览器的中文内容!".toByteArray(StandardCharsets.UTF_8)
            val relEncoded = LanNetworkUtils.encodeUrlComponent("Windows目录\\中文文档.txt")
            val upResp = request(
                "$base/api/upload?dir=&relPath=$relEncoded",
                "POST",
                cookie = cookie,
                body = payload
            )
            assertEquals(200, upResp.code)
            val uploadedFile = File(root, "Windows目录/中文文档.txt")
            assertTrue(uploadedFile.exists())
            assertEquals("来自 Windows 和 Mac 浏览器的中文内容!", uploadedFile.readText(StandardCharsets.UTF_8))

            // 4. Download with RFC 5987 UTF-8 filename & verify HTTP Range 206 Partial Content
            val dlPath = LanNetworkUtils.encodeUrlComponent("Windows目录/中文文档.txt")
            val dlFull = request("$base/api/download?path=$dlPath", "GET", cookie = cookie)
            assertEquals(200, dlFull.code)
            val disp = dlFull.headers["Content-Disposition"]?.firstOrNull().orEmpty()
            assertTrue("Expected RFC 5987 UTF-8 filename header, got: $disp", disp.contains("filename*=UTF-8''"))

            val dlRange = request(
                "$base/api/download?path=hello.txt",
                "GET",
                cookie = cookie,
                extraHeaders = mapOf("Range" to "bytes=5-14")
            )
            assertEquals(206, dlRange.code)
            assertEquals("56789ABCDE", String(dlRange.body, StandardCharsets.UTF_8))

            // 5. Batch streaming ZIP download (zero disk temp files!)
            val zipResp = request(
                "$base/api/download-zip",
                "POST",
                cookie = cookie,
                body = SimpleJson.encode(mapOf("paths" to listOf("hello.txt", "Windows目录"))).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, zipResp.code)
            val zipEntryNames = mutableListOf<String>()
            ZipInputStream(ByteArrayInputStream(zipResp.body), StandardCharsets.UTF_8).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    zipEntryNames.add(e.name)
                }
            }
            assertTrue("hello.txt" in zipEntryNames)
            assertTrue("Windows目录/中文文档.txt" in zipEntryNames)

            // 6. Path traversal attack MUST be blocked with 403
            val evil = request("$base/api/download?path=../../etc/passwd", "GET", cookie = cookie)
            assertEquals(403, evil.code)

            // 6b. Thumbnail endpoint returns cached JPEG for images and blocks traversal
            val thumbUnauth = request("$base/api/thumb?path=photo.jpg&size=240", "GET")
            assertEquals(401, thumbUnauth.code)
            val thumbOk = request("$base/api/thumb?path=photo.jpg&size=240", "GET", cookie = cookie)
            assertEquals(200, thumbOk.code)
            assertEquals("image/jpeg", thumbOk.headers["Content-Type"]?.firstOrNull())
            assertTrue(thumbOk.headers["Cache-Control"]?.firstOrNull().orEmpty().contains("max-age=600"))
            assertEquals(fakeThumbBytes.size, thumbOk.body.size)
            val thumbEvil = request("$base/api/thumb?path=../../etc/passwd", "GET", cookie = cookie)
            assertEquals(403, thumbEvil.code)
            val thumbNonImage = request("$base/api/thumb?path=hello.txt", "GET", cookie = cookie)
            assertEquals(404, thumbNonImage.code)

            // 7. Bidirectional clipboard sync
            val clipPost = request(
                "$base/api/clipboard",
                "POST",
                cookie = cookie,
                body = SimpleJson.encode(mapOf("text" to "https://folio.local/test")).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, clipPost.code)
            val clipGet = request("$base/api/clipboard", "GET", cookie = cookie)
            val clipObj = SimpleJson.parseObject(String(clipGet.body, StandardCharsets.UTF_8))
            assertEquals("https://folio.local/test", clipObj?.str("text"))

            // 8. Safe move to phone Recycle Bin from Web UI
            val trashResp = request(
                "$base/api/trash",
                "POST",
                cookie = cookie,
                body = SimpleJson.encode(mapOf("paths" to listOf("hello.txt"))).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, trashResp.code)
            assertFalse(File(root, "hello.txt").exists())
        } finally {
            server.stop()
        }
    }

    private data class HttpResp(
        val code: Int,
        val headers: Map<String, List<String>>,
        val body: ByteArray
    )

    private fun request(
        urlStr: String,
        method: String,
        cookie: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        body: ByteArray? = null
    ): HttpResp {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 5000
            instanceFollowRedirects = false
            if (cookie != null) setRequestProperty("Cookie", cookie)
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
                outputStream.use { it.write(body) }
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..399) conn.inputStream else conn.errorStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        return HttpResp(code, conn.headerFields, bytes)
    }
}
