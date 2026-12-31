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

    @Test
    fun parseAtomFeedAndExpandedAssetsHtmlExcludeDebugAndParseSizes() {
        val atomXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>tag:github.com,2008:Repository/999/v1.9.3</id>
                <updated>2026-12-31T11:15:00Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/Numenort/Folio/releases/tag/v1.9.3"/>
                <title>v1.9.3</title>
                <content type="html">&lt;h2&gt;What's Changed&lt;/h2&gt;&lt;ul&gt;&lt;li&gt;H.264 60FPS screen mirror&lt;/li&gt;&lt;/ul&gt;</content>
              </entry>
              <entry>
                <id>tag:github.com,2008:Repository/999/v1.9.5</id>
                <updated>2026-12-31T13:05:00Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/Numenort/Folio/releases/tag/v1.9.5"/>
                <title>v1.9.5 Zero-Rate-Limit Updater</title>
                <content type="html">&lt;p&gt;Bypass GitHub API 403 rate limit via Atom &amp;amp; Web.&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()

        val atomReleases = GitHubUpdateEngine.parseReleasesAtomXml(atomXml)
        assertEquals(2, atomReleases.size)
        assertEquals("v1.9.5", atomReleases[0].tagName)
        assertEquals("v1.9.3", atomReleases[1].tagName)
        assertTrue(atomReleases[0].body.contains("Atom & Web"))
        assertTrue(atomReleases[1].body.contains("H.264 60FPS"))
        assertFalse(atomReleases[0].assetChecked)

        val expandedHtml = """
            <ul>
              <li class="Box-row">
                <a href="/Numenort/Folio/releases/download/v1.9.5/Folio-debug.apk">Folio-debug.apk</a>
                <span>20.1 MB</span>
              </li>
              <li class="Box-row">
                <a href="/Numenort/Folio/releases/download/v1.9.5/Folio-release-unsigned.apk">Folio-release-unsigned.apk</a>
                <span>2.74 MB</span>
              </li>
              <li class="Box-row">
                <a href="/Numenort/Folio/releases/download/v1.9.5/Folio-release.apk">Folio-release.apk</a>
                <span>2.78 MB</span>
              </li>
            </ul>
        """.trimIndent()

        val asset = GitHubUpdateEngine.parseExpandedAssetsHtml(expandedHtml)
        assertNotNull(asset)
        assertEquals("Folio-release.apk", asset!!.name)
        assertEquals("https://github.com/Numenort/Folio/releases/download/v1.9.5/Folio-release.apk", asset.downloadUrl)
        assertFalse(asset.isUnsigned)
        assertTrue(asset.sizeBytes in 2_800_000L..3_000_000L)
    }

    @Test
    fun parseReleasesHtmlPageExtractsUniqueSortedVersionTags() {
        val html = """
            <div>
              <a href="/Numenort/Folio/releases/tag/v1.9.2">v1.9.2</a>
              <a href="/Numenort/Folio/releases/tag/v1.9.5">v1.9.5</a>
              <a href="/Numenort/Folio/releases/tag/v1.9.5">duplicate</a>
              <a href="/Numenort/Folio/releases/tag/v1.9.4">v1.9.4</a>
            </div>
        """.trimIndent()
        val parsed = GitHubUpdateEngine.parseReleasesHtmlPage(html)
        assertEquals(listOf("v1.9.5", "v1.9.4", "v1.9.2"), parsed.map { it.tagName })
    }

    @Test
    fun fetchReleasesSmartSucceedsViaAtomAndHtmlEvenWhenApiReturns403() = runBlocking {
        val fakeApk = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(2048) { 7 }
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
                        "/api/releases" -> {
                            val err = """{"message":"API rate limit exceeded"}""".toByteArray(StandardCharsets.UTF_8)
                            out.write(
                                "HTTP/1.1 403 Forbidden\r\nContent-Type: application/json\r\nContent-Length: ${err.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(err)
                        }
                        "/releases.atom" -> {
                            val xml = """
                                <feed xmlns="http://www.w3.org/2005/Atom">
                                  <entry>
                                    <id>tag:github.com,2008:Repository/1/v1.9.9</id>
                                    <updated>2026-12-31T14:00:00Z</updated>
                                    <link href="http://127.0.0.1:$port/releases/tag/v1.9.9"/>
                                    <title>v1.9.9 Atom Release</title>
                                    <content type="html">&lt;p&gt;Works with 403 API!&lt;/p&gt;</content>
                                  </entry>
                                </feed>
                            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: application/atom+xml\r\nContent-Length: ${xml.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(xml)
                        }
                        "/releases" -> {
                            val html = """<a href="/Numenort/Folio/releases/tag/v1.9.9">v1.9.9</a>""".toByteArray(StandardCharsets.UTF_8)
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${html.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(html)
                        }
                        "/expanded_assets/v1.9.9" -> {
                            val html = """
                                <ul>
                                  <li><a href="/Numenort/Folio/releases/download/v1.9.9/Folio-debug.apk">Folio-debug.apk</a><span>20 MB</span></li>
                                  <li><a href="/Numenort/Folio/releases/download/v1.9.9/Folio-release.apk">Folio-release.apk</a><span>2.78 MB</span></li>
                                </ul>
                            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${html.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(html)
                        }
                        "/Numenort/Folio/releases/download/v1.9.9/Folio-release.apk" -> {
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${fakeApk.size}\r\nConnection: close\r\n\r\n"
                                    .toByteArray(StandardCharsets.ISO_8859_1)
                            )
                            out.write(fakeApk)
                        }
                        else -> {
                            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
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
            val base = "http://127.0.0.1:$port"
            // Primary Atom path succeeds even when API is 403!
            val res = GitHubUpdateEngine.fetchReleasesSmart(
                atomUrl = "$base/releases.atom",
                releasesHtmlUrl = "$base/releases",
                expandedAssetsPrefix = "$base/expanded_assets",
                apiUrl = "$base/api/releases",
                baseHost = base
            ).getOrThrow()

            assertEquals(1, res.releases.size)
            val rel = res.releases.first()
            assertEquals("v1.9.9", rel.tagName)
            assertNotNull(rel.releaseApk)
            assertEquals("Folio-release.apk", rel.releaseApk!!.name)

            // Download succeeds even though HTML size (2.78 MB) differs from actual Content-Length (2052 bytes)!
            val outFile = File(tempFolder.newFolder("smart"), "Folio-release.apk")
            val dl = GitHubUpdateEngine.downloadApk(
                url = rel.releaseApk!!.downloadUrl,
                targetFile = outFile,
                expectedSize = rel.releaseApk!!.sizeBytes
            ).getOrThrow()
            assertEquals(fakeApk.size.toLong(), dl.length())

            // When Atom fails (404), seamlessly falls back to HTML page + expanded_assets!
            val htmlFallback = GitHubUpdateEngine.fetchReleasesSmart(
                atomUrl = "$base/missing.atom",
                releasesHtmlUrl = "$base/releases",
                expandedAssetsPrefix = "$base/expanded_assets",
                apiUrl = "$base/api/releases",
                baseHost = base
            ).getOrThrow()
            assertEquals(1, htmlFallback.releases.size)
            assertEquals("Folio-release.apk", htmlFallback.releases.first().releaseApk?.name)
        } finally {
            running.set(false)
            runCatching { server.close() }
            serverThread.join(500)
        }
    }
}
