package com.folio.files.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

class GitHubUpdateEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun semVerComparatorOrdersVersionsAndPrereleasesAccurately() {
        assertTrue(GitHubUpdateEngine.compareSemVer("v1.9.10", "v1.9.4") > 0)
        assertTrue(GitHubUpdateEngine.compareSemVer("v1.9.4", "1.9.3") > 0)
        assertTrue(GitHubUpdateEngine.compareSemVer("2.0", "1.9.9") > 0)
        assertTrue(GitHubUpdateEngine.compareSemVer("1.9.4", "1.9.4-beta.1") > 0)
        assertEquals(0, GitHubUpdateEngine.compareSemVer("v1.9.4", "1.9.4"))

        assertEquals(VersionRelation.NEWER, GitHubUpdateEngine.relationToCurrent("v1.9.5", "1.9.4"))
        assertEquals(VersionRelation.CURRENT, GitHubUpdateEngine.relationToCurrent("v1.9.4", "1.9.4"))
        assertEquals(VersionRelation.OLDER, GitHubUpdateEngine.relationToCurrent("v1.9.2", "1.9.4"))
        assertEquals("2026-12-31", GitHubUpdateEngine.formatPublishedDate("2026-12-31T11:20:00Z"))
    }

    @Test
    fun parseReleasesJsonFiltersOutDraftsAndDebugApksAndPrefersSignedRelease() {
        val sampleJson = """
            [
              {
                "id": 100,
                "tag_name": "v1.9.2",
                "name": "v1.9.2 Multi-Page Tabs",
                "body": "### What's Changed\n- Browser style tab switcher",
                "html_url": "https://github.com/Numenort/Folio/releases/tag/v1.9.2",
                "published_at": "2026-12-30T10:00:00Z",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "Folio-debug.apk",
                    "browser_download_url": "https://example.com/Folio-debug.apk",
                    "size": 20000000,
                    "download_count": 3
                  },
                  {
                    "name": "Folio-release-unsigned.apk",
                    "browser_download_url": "https://example.com/Folio-release-unsigned.apk",
                    "size": 2800000,
                    "download_count": 1
                  },
                  {
                    "name": "Folio-release.apk",
                    "browser_download_url": "https://example.com/Folio-release.apk",
                    "size": 2850000,
                    "download_count": 12
                  }
                ]
              },
              {
                "id": 101,
                "tag_name": "v1.9.5-draft",
                "name": "Draft",
                "draft": true,
                "prerelease": false,
                "assets": []
              },
              {
                "id": 102,
                "tag_name": "v1.9.4",
                "name": "v1.9.4 In-App Updater",
                "body": "- Selectable releases",
                "html_url": "https://github.com/Numenort/Folio/releases/tag/v1.9.4",
                "published_at": "2026-12-31T12:00:00Z",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "Folio-debug.apk",
                    "browser_download_url": "https://example.com/debug-only.apk",
                    "size": 20100000
                  }
                ]
              }
            ]
        """.trimIndent()

        val releases = GitHubUpdateEngine.parseReleasesJson(sampleJson)
        assertEquals(2, releases.size)
        // Sorted newest-first
        assertEquals("v1.9.4", releases[0].tagName)
        assertEquals("v1.9.2", releases[1].tagName)

        // Release with only Debug APK must have releaseApk == null (debug completely excluded!)
        assertNull(releases[0].releaseApk)

        // Release with Debug + Unsigned + Signed Release must select signed Folio-release.apk!
        val relApk = releases[1].releaseApk
        assertNotNull(relApk)
        assertEquals("Folio-release.apk", relApk!!.name)
        assertFalse(relApk.isUnsigned)
        assertEquals(2850000L, relApk.sizeBytes)
    }

    @Test
    fun fetchReleasesAndDownloadApkFollowRedirectsAndValidateApkMagic() = runBlocking {
        val fakeApkPayload = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(4096) { (it % 127).toByte() }
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val running = AtomicBoolean(true)

        val serverThread = Thread {
            while (running.get()) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                try {
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.ISO_8859_1))
                    val reqLine = reader.readLine().orEmpty()
                    while (true) {
                        val h = reader.readLine()
                        if (h.isNullOrEmpty()) break
                    }
                    val path = reqLine.split(' ').getOrNull(1).orEmpty()
                    val out = sock.getOutputStream()
                    when (path) {
                        "/releases" -> {
                            val json = """
                                [{
                                  "id": 9,
                                  "tag_name": "v1.9.9",
                                  "name": "v1.9.9 Test",
                                  "body": "Test release",
                                  "published_at": "2026-12-31T12:00:00Z",
                                  "draft": false,
                                  "prerelease": false,
                                  "assets": [{
                                    "name": "Folio-release.apk",
                                    "browser_download_url": "http://127.0.0.1:$port/dl/Folio-release.apk",
                                    "size": ${fakeApkPayload.size}
                                  }]
                                }]
                            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${json.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(json)
                        }
                        "/dl/Folio-release.apk" -> {
                            out.write(
                                "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:$port/cdn/Folio-release.apk\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                        }
                        "/cdn/Folio-release.apk" -> {
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${fakeApkPayload.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(fakeApkPayload)
                        }
                        "/bad.apk" -> {
                            val html = "<html>Blocked captive portal</html>".toByteArray(StandardCharsets.UTF_8)
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${html.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(html)
                        }
                    }
                    out.flush()
                } catch (_: Throwable) {
                } finally {
                    runCatching { sock.close() }
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val fetched = GitHubUpdateEngine.fetchReleases("http://127.0.0.1:$port/releases").getOrThrow()
            assertEquals(1, fetched.size)
            val rel = fetched.first()
            assertEquals("v1.9.9", rel.tagName)
            assertNotNull(rel.releaseApk)

            val outFile = File(tempFolder.newFolder("upd"), "Folio-release.apk")
            var lastDl = 0L
            val downloaded = GitHubUpdateEngine.downloadApk(
                url = rel.releaseApk!!.downloadUrl,
                targetFile = outFile,
                expectedSize = rel.releaseApk!!.sizeBytes,
                onProgress = { dl, _, _ -> lastDl = dl }
            ).getOrThrow()
            assertTrue(downloaded.exists())
            assertEquals(fakeApkPayload.size.toLong(), downloaded.length())
            assertEquals(fakeApkPayload.size.toLong(), lastDl)

            // Reject non-ZIP/APK captive portal HTML cleanly
            val badFile = File(outFile.parentFile, "bad.apk")
            val badRes = GitHubUpdateEngine.downloadApk(
                url = "http://127.0.0.1:$port/bad.apk",
                targetFile = badFile
            )
            assertTrue(badRes.isFailure)
            assertFalse(badFile.exists())
            assertFalse(File(outFile.parentFile, "bad.apk.part").exists())
        } finally {
            running.set(false)
            runCatching { server.close() }
            serverThread.join(500)
        }
    }
}
