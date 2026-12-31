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

    @Test
    fun workstationProQrLoginKickSearchMoveCopySaveTextConflictMediaInfoAndWebDav() {
        val root = tempFolder.newFolder("lan_pro_root")
        File(root, "DCIM").mkdirs()
        File(root, "Download").mkdirs()
        val nestedDir = File(root, "Documents/2026").apply { mkdirs() }
        File(nestedDir, "report_final.md").writeText("# Initial", StandardCharsets.UTF_8)
        File(root, "existing.txt").writeText("OLD_CONTENT", StandardCharsets.UTF_8)

        val server = LanWebServer(
            deviceName = "Honor Magic5 Pro",
            webHtmlProvider = { "<html>Folio Pro</html>".toByteArray(StandardCharsets.UTF_8) },
            allowedTrashRootsProvider = { listOf(root.absolutePath) },
            mediaInfoProvider = { f ->
                if (f.name.endsWith(".md")) mapOf("kind" to "text", "dimensions" to "N/A")
                else mapOf("kind" to "video", "dimensions" to "1920 × 1080", "durationMs" to 65000L)
            }
        )

        val started = server.start(
            sharedRootPath = root.absolutePath,
            sharedRootLabel = "内部存储",
            pinEnabled = true,
            readOnly = false,
            webDavEnabled = true,
            idleTimeoutMinutes = 15,
            bindHost = "127.0.0.1",
            preferredPort = 0
        ).getOrThrow()

        try {
            val base = "http://127.0.0.1:${started.port}"

            // 1. One-time QR login mints cookie via 302 redirect and immediately consumes token
            assertTrue(started.qrAuthUrl.contains("?qr="))
            val qrResp = request(started.qrAuthUrl, "GET", extraHeaders = mapOf("User-Agent" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) Safari/605"))
            assertEquals(302, qrResp.code)
            val qrCookie = qrResp.headers["Set-Cookie"]?.firstOrNull()?.substringBefore(';') ?: ""
            assertTrue(qrCookie.startsWith("folio_sid="))
            // Reusing the same one-time QR token must NOT mint another session cookie
            val qrReplay = request(started.qrAuthUrl, "GET")
            assertEquals(200, qrReplay.code)
            assertTrue(qrReplay.headers["Set-Cookie"].isNullOrEmpty())

            // 2. Shortcuts & recursive global search
            val scResp = request("$base/api/shortcuts", "GET", cookie = qrCookie)
            assertEquals(200, scResp.code)
            assertTrue(String(scResp.body, StandardCharsets.UTF_8).contains("DCIM"))

            val searchResp = request("$base/api/search?q=report&dir=", "GET", cookie = qrCookie)
            assertEquals(200, searchResp.code)
            val searchBody = String(searchResp.body, StandardCharsets.UTF_8)
            assertTrue(searchBody.contains("Documents/2026/report_final.md"))

            // 3. Online text edit save
            val saveResp = request(
                "$base/api/save-text",
                "POST",
                cookie = qrCookie,
                body = SimpleJson.encode(mapOf("path" to "Documents/2026/report_final.md", "content" to "# Updated from Mac")).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, saveResp.code)
            assertEquals("# Updated from Mac", File(nestedDir, "report_final.md").readText(StandardCharsets.UTF_8))

            // 4. Copy & Move into another folder
            val copyResp = request(
                "$base/api/copy",
                "POST",
                cookie = qrCookie,
                body = SimpleJson.encode(mapOf("paths" to listOf("Documents/2026/report_final.md"), "destDir" to "Download")).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, copyResp.code)
            assertTrue(File(root, "Download/report_final.md").exists())

            val moveResp = request(
                "$base/api/move",
                "POST",
                cookie = qrCookie,
                body = SimpleJson.encode(mapOf("paths" to listOf("Download/report_final.md"), "destDir" to "DCIM")).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, moveResp.code)
            assertFalse(File(root, "Download/report_final.md").exists())
            assertTrue(File(root, "DCIM/report_final.md").exists())

            // 5. Conflict check + skip + overwrite upload policies
            val chkResp = request(
                "$base/api/check-conflicts",
                "POST",
                cookie = qrCookie,
                body = SimpleJson.encode(mapOf("dir" to "", "relPaths" to listOf("existing.txt", "fresh.txt"))).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, chkResp.code)
            assertTrue(String(chkResp.body, StandardCharsets.UTF_8).contains("existing.txt"))

            val skipUp = request(
                "$base/api/upload?dir=&relPath=existing.txt&conflict=skip",
                "POST",
                cookie = qrCookie,
                body = "SHOULD_NOT_WRITE".toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, skipUp.code)
            assertEquals("OLD_CONTENT", File(root, "existing.txt").readText(StandardCharsets.UTF_8))

            val overwriteUp = request(
                "$base/api/upload?dir=&relPath=existing.txt&conflict=overwrite",
                "POST",
                cookie = qrCookie,
                body = "NEW_OVERWRITTEN".toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, overwriteUp.code)
            assertEquals("NEW_OVERWRITTEN", File(root, "existing.txt").readText(StandardCharsets.UTF_8))

            // 6. Media info endpoint
            val mediaResp = request("$base/api/media-info?path=existing.txt", "GET", cookie = qrCookie)
            assertEquals(200, mediaResp.code)
            val mediaBody = String(mediaResp.body, StandardCharsets.UTF_8)
            assertTrue(mediaBody.contains("1920"))
            assertTrue(mediaBody.contains("65000"))

            // 7. Connected clients list & kickClient immediately revokes session cookie
            val clients = server.state.value.connectedClients
            assertTrue(clients.isNotEmpty())
            assertTrue(server.kickClient(clients.first().id))
            val afterKick = request("$base/api/list", "GET", cookie = qrCookie)
            assertEquals(401, afterKick.code)

            // Re-auth via PIN clears IP block for subsequent WebDAV verification
            val reAuth = request(
                "$base/api/auth",
                "POST",
                body = SimpleJson.encode(mapOf("pin" to started.pinCode)).toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(200, reAuth.code)

            // 8. Built-in WebDAV (/dav): Basic auth, OPTIONS, MKCOL, PUT, PROPFIND, GET, MOVE, LOCK, DELETE
            val davBasic = "Basic " + java.util.Base64.getEncoder()
                .encodeToString("folio:${started.pinCode}".toByteArray(StandardCharsets.UTF_8))

            val davUnauth = rawHttpRequest("127.0.0.1", started.port, "PROPFIND", "/dav/")
            assertEquals(401, davUnauth.code)
            assertTrue(davUnauth.headerText.contains("WWW-Authenticate: Basic"))

            val davOpts = rawHttpRequest("127.0.0.1", started.port, "OPTIONS", "/dav/")
            assertEquals(200, davOpts.code)
            assertTrue(davOpts.headerText.contains("DAV: 1, 2"))

            val davMkcol = rawHttpRequest("127.0.0.1", started.port, "MKCOL", "/dav/WebDavDir", mapOf("Authorization" to davBasic))
            assertEquals(201, davMkcol.code)
            assertTrue(File(root, "WebDavDir").isDirectory)

            val davPut = rawHttpRequest(
                "127.0.0.1", started.port, "PUT", "/dav/WebDavDir/note.txt",
                mapOf("Authorization" to davBasic),
                "WebDAV 中文写入成功".toByteArray(StandardCharsets.UTF_8)
            )
            assertEquals(201, davPut.code)

            val davProp = rawHttpRequest(
                "127.0.0.1", started.port, "PROPFIND", "/dav/WebDavDir",
                mapOf("Authorization" to davBasic, "Depth" to "1")
            )
            assertEquals(207, davProp.code)
            assertTrue(String(davProp.body, StandardCharsets.UTF_8).contains("/dav/WebDavDir/note.txt"))

            val davGet = rawHttpRequest("127.0.0.1", started.port, "GET", "/dav/WebDavDir/note.txt", mapOf("Authorization" to davBasic))
            assertEquals(200, davGet.code)
            assertEquals("WebDAV 中文写入成功", String(davGet.body, StandardCharsets.UTF_8))

            val davMove = rawHttpRequest(
                "127.0.0.1", started.port, "MOVE", "/dav/WebDavDir/note.txt",
                mapOf("Authorization" to davBasic, "Destination" to "$base/dav/WebDavDir/moved.txt")
            )
            assertEquals(201, davMove.code)
            assertTrue(File(root, "WebDavDir/moved.txt").exists())

            val davLock = rawHttpRequest("127.0.0.1", started.port, "LOCK", "/dav/WebDavDir/moved.txt", mapOf("Authorization" to davBasic))
            assertEquals(200, davLock.code)
            assertTrue(davLock.headerText.contains("Lock-Token:"))

            val davDel = rawHttpRequest("127.0.0.1", started.port, "DELETE", "/dav/WebDavDir/moved.txt", mapOf("Authorization" to davBasic))
            assertEquals(204, davDel.code)
            assertFalse(File(root, "WebDavDir/moved.txt").exists())
        } finally {
            server.stop()
        }
    }

    private data class RawResp(val code: Int, val headerText: String, val body: ByteArray)

    private fun rawHttpRequest(
        host: String,
        port: Int,
        method: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null
    ): RawResp {
        java.net.Socket(host, port).use { sock ->
            sock.soTimeout = 5000
            val out = sock.getOutputStream()
            val req = buildString {
                append("$method $path HTTP/1.1\r\n")
                append("Host: $host:$port\r\n")
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                if (body != null) append("Content-Length: ${body.size}\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(req.toByteArray(StandardCharsets.ISO_8859_1))
            if (body != null) out.write(body)
            out.flush()
            val allBytes = sock.getInputStream().readBytes()
            val rawStr = String(allBytes, StandardCharsets.ISO_8859_1)
            val splitIdx = rawStr.indexOf("\r\n\r\n")
            val hdrPart = if (splitIdx >= 0) rawStr.substring(0, splitIdx) else rawStr
            val bodyBytes = if (splitIdx >= 0) allBytes.copyOfRange(splitIdx + 4, allBytes.size) else ByteArray(0)
            val statusCode = hdrPart.lineSequence().firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: -1
            return RawResp(statusCode, hdrPart, bodyBytes)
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
