package com.folio.files.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.folio.files.util.SimpleJson
import com.folio.files.util.SimpleJson.bool
import com.folio.files.util.SimpleJson.longVal
import com.folio.files.util.SimpleJson.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import kotlin.math.roundToLong

enum class VersionRelation {
    NEWER,
    CURRENT,
    OLDER
}

@Immutable
data class ReleaseApkAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val downloadCount: Long = 0L,
    val isUnsigned: Boolean = false
)

@Immutable
data class GitHubReleaseItem(
    val id: Long,
    val tagName: String,
    val versionName: String,
    val title: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val isPrerelease: Boolean,
    val releaseApk: ReleaseApkAsset?,
    val assetChecked: Boolean = true
)

data class ReleaseFetchResult(
    val releases: List<GitHubReleaseItem>,
    val sourceLabel: String
)

/**
 * Pure-Kotlin zero-dependency GitHub Releases updater engine (Release APKs only).
 *
 * Uses a 3-tier rate-limit-free fetch pipeline so shared proxy/VPN IPs NEVER hit `api.github.com`'s
 * strict 60 req/hr HTTP 403 rate limit:
 * 1. Primary: `github.com/Numenort/Folio/releases.atom` + `expanded_assets/<tag>` (same web host as browser, ZERO API quota!)
 * 2. Fallback 1: `github.com/Numenort/Folio/releases` HTML page + `expanded_assets/<tag>`
 * 3. Fallback 2: `api.github.com/repos/Numenort/Folio/releases?per_page=30` JSON API
 */
object GitHubUpdateEngine {

    const val REPO_OWNER = "Numenort"
    const val REPO_NAME = "Folio"
    const val GITHUB_HOST = "https://github.com"
    const val RELEASES_PAGE_URL = "$GITHUB_HOST/$REPO_OWNER/$REPO_NAME/releases"
    const val ATOM_FEED_URL = "$RELEASES_PAGE_URL.atom"
    const val EXPANDED_ASSETS_PREFIX = "$RELEASES_PAGE_URL/expanded_assets/"
    const val DEFAULT_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=30"

    private const val MAX_REDIRECTS = 6
    private const val EAGER_ASSET_ENRICH_COUNT = 5

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V")
    }

    /**
     * Semantic version comparator supporting numeric dotted segments and optional `-prerelease` suffixes.
     * Examples: `v1.9.10 > v1.9.5 > v1.9.4 > v1.9.4-beta.1 > v1.9.3`.
     */
    fun compareSemVer(a: String, b: String): Int {
        val normA = normalizeVersion(a)
        val normB = normalizeVersion(b)
        val mainA = normA.substringBefore('-').substringBefore('+')
        val mainB = normB.substringBefore('-').substringBefore('+')
        val preA = normA.substringAfter('-', "").substringBefore('+')
        val preB = normB.substringAfter('-', "").substringBefore('+')

        val partsA = mainA.split('.').map { it.toIntOrNull() ?: 0 }
        val partsB = mainB.split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        // Stable release > prerelease of same numeric version
        if (preA.isEmpty() && preB.isNotEmpty()) return 1
        if (preA.isNotEmpty() && preB.isEmpty()) return -1
        return preA.compareTo(preB, ignoreCase = true)
    }

    fun relationToCurrent(releaseVersion: String, currentVersion: String): VersionRelation {
        val cmp = compareSemVer(releaseVersion, currentVersion)
        return when {
            cmp > 0 -> VersionRelation.NEWER
            cmp == 0 -> VersionRelation.CURRENT
            else -> VersionRelation.OLDER
        }
    }

    fun formatPublishedDate(iso8601: String): String {
        val tIdx = iso8601.indexOf('T')
        return if (tIdx >= 10) iso8601.substring(0, 10) else iso8601.take(10)
    }

    /**
     * Parses GitHub's official `releases.atom` XML feed (immune to `api.github.com` 403 rate limits).
     */
    fun parseReleasesAtomXml(
        xml: String,
        repoPageBase: String = RELEASES_PAGE_URL
    ): List<GitHubReleaseItem> {
        val entryRegex = Regex("<entry\\b[^>]*>(.*?)</entry>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val linkHrefRegex = Regex("<link\\b[^>]*href\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
        val tagFromHrefRegex = Regex("/releases/tag/([^/?#\"<]+)")
        val idRegex = Regex("<id\\b[^>]*>(.*?)</id>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val titleRegex = Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val updatedRegex = Regex("<updated\\b[^>]*>(.*?)</updated>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val contentRegex = Regex("<content\\b[^>]*>(.*?)</content>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        val seenTags = HashSet<String>()
        val result = ArrayList<GitHubReleaseItem>()

        for (match in entryRegex.findAll(xml)) {
            val block = match.groupValues[1]
            val href = linkHrefRegex.find(block)?.groupValues?.get(1)?.let(::decodeHtmlEntities).orEmpty()
            val idText = idRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            val tag = tagFromHrefRegex.find(href)?.groupValues?.get(1)
                ?: idText.substringAfterLast('/', "").trim()
            if (tag.isBlank() || !seenTags.add(tag)) continue

            val title = titleRegex.find(block)?.groupValues?.get(1)
                ?.let(::decodeHtmlEntities)
                ?.trim()
                .orEmpty()
                .ifBlank { tag }
            val updated = updatedRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            val rawContent = contentRegex.find(block)?.groupValues?.get(1).orEmpty()
            val cleanBody = htmlToReadableText(decodeHtmlEntities(rawContent))
            val htmlUrl = href.ifBlank { "$repoPageBase/tag/$tag" }
            val isPre = tag.contains("-", ignoreCase = true)

            result.add(
                GitHubReleaseItem(
                    id = tag.hashCode().toLong(),
                    tagName = tag,
                    versionName = normalizeVersion(tag),
                    title = title,
                    body = cleanBody,
                    htmlUrl = htmlUrl,
                    publishedAt = updated,
                    isPrerelease = isPre,
                    releaseApk = null,
                    assetChecked = false
                )
            )
        }

        return result.sortedWith { a, b ->
            val cmp = compareSemVer(b.versionName, a.versionName)
            if (cmp != 0) cmp else b.publishedAt.compareTo(a.publishedAt)
        }
    }

    /**
     * Fallback parser for GitHub's normal web page `https://github.com/Numenort/Folio/releases`.
     */
    fun parseReleasesHtmlPage(
        html: String,
        repoPageBase: String = RELEASES_PAGE_URL
    ): List<GitHubReleaseItem> {
        val tagRegex = Regex("href\\s*=\\s*\"[^\"]*/releases/tag/([^\"/?#<>]+)\"", RegexOption.IGNORE_CASE)
        val seenTags = LinkedHashSet<String>()
        for (m in tagRegex.findAll(html)) {
            val tag = decodeHtmlEntities(m.groupValues[1]).trim()
            if (tag.isNotBlank() && (tag.startsWith("v", ignoreCase = true) || tag.first().isDigit())) {
                seenTags.add(tag)
            }
        }
        if (seenTags.isEmpty()) return emptyList()

        return seenTags.map { tag ->
            GitHubReleaseItem(
                id = tag.hashCode().toLong(),
                tagName = tag,
                versionName = normalizeVersion(tag),
                title = tag,
                body = "",
                htmlUrl = "$repoPageBase/tag/$tag",
                publishedAt = "",
                isPrerelease = tag.contains("-"),
                releaseApk = null,
                assetChecked = false
            )
        }.sortedWith { a, b -> compareSemVer(b.versionName, a.versionName) }
    }

    /**
     * Parses GitHub's lightweight `releases/expanded_assets/<tag>` HTML fragment to extract
     * ONLY the signed Release `.apk` asset (completely excluding Debug APKs) and its approximate size.
     */
    fun parseExpandedAssetsHtml(
        html: String,
        baseHost: String = GITHUB_HOST
    ): ReleaseApkAsset? {
        val normalizedHost = baseHost.trimEnd('/')
        val liRegex = Regex("<li\\b[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val apkHrefRegex = Regex(
            "href\\s*=\\s*\"([^\"]*/releases/download/[^\"]+\\.apk(?:\\?[^\"]*)?)\"",
            RegexOption.IGNORE_CASE
        )

        val candidates = ArrayList<ReleaseApkAsset>()

        fun collectFromBlock(block: String) {
            val hrefMatch = apkHrefRegex.find(block) ?: return
            val rawHref = decodeHtmlEntities(hrefMatch.groupValues[1]).trim()
            val fullUrl = when {
                rawHref.startsWith("http://", ignoreCase = true) ||
                    rawHref.startsWith("https://", ignoreCase = true) -> rawHref
                rawHref.startsWith("/") -> "$normalizedHost$rawHref"
                else -> "$normalizedHost/$rawHref"
            }
            val fileName = fullUrl.substringBefore('?').substringAfterLast('/').trim()
            if (!fileName.endsWith(".apk", ignoreCase = true)) return
            val lower = fileName.lowercase()
            if (lower.contains("debug")) return

            val parsedSize = parseHumanSizeBytes(block)
            candidates.add(
                ReleaseApkAsset(
                    name = fileName,
                    downloadUrl = fullUrl,
                    sizeBytes = parsedSize,
                    isUnsigned = lower.contains("unsigned")
                )
            )
        }

        val liMatches = liRegex.findAll(html).toList()
        if (liMatches.isNotEmpty()) {
            liMatches.forEach { collectFromBlock(it.groupValues[1]) }
        }
        if (candidates.isEmpty()) {
            for (m in apkHrefRegex.findAll(html)) {
                val start = (m.range.first - 64).coerceAtLeast(0)
                val end = (m.range.last + 320).coerceAtMost(html.length)
                collectFromBlock(html.substring(start, end))
            }
        }

        return candidates.sortedWith(
            compareBy<ReleaseApkAsset>(
                { it.isUnsigned },
                { !it.name.lowercase().contains("release") },
                { it.name.lowercase() }
            )
        ).firstOrNull()
    }

    @Suppress("UNCHECKED_CAST")
    fun parseReleasesJson(json: String): List<GitHubReleaseItem> {
        val array = SimpleJson.parseArray(json) ?: return emptyList()
        val parsed = ArrayList<GitHubReleaseItem>(array.size)
        for (rawItem in array) {
            val obj = rawItem as? Map<String, Any?> ?: continue
            if (obj.bool("draft", false)) continue

            val tag = obj.str("tag_name").trim()
            if (tag.isEmpty()) continue
            val version = normalizeVersion(tag)
            val title = obj.str("name").trim().ifBlank { tag }
            val body = obj.str("body").trim()
            val htmlUrl = obj.str("html_url").ifBlank { "$RELEASES_PAGE_URL/tag/$tag" }
            val publishedAt = obj.str("published_at").ifBlank { obj.str("created_at") }
            val prerelease = obj.bool("prerelease", false)
            val id = obj.longVal("id", tag.hashCode().toLong())

            val rawAssets = obj["assets"] as? List<*> ?: emptyList<Any?>()
            // Exclude all Debug APKs — only keep Release APKs (signed preferred over unsigned)
            val releaseApk = rawAssets.mapNotNull { assetAny ->
                val a = assetAny as? Map<String, Any?> ?: return@mapNotNull null
                val name = a.str("name").trim()
                val dlUrl = a.str("browser_download_url").trim()
                if (!name.endsWith(".apk", ignoreCase = true) || dlUrl.isEmpty()) return@mapNotNull null
                val lower = name.lowercase()
                if (lower.contains("debug")) return@mapNotNull null
                ReleaseApkAsset(
                    name = name,
                    downloadUrl = dlUrl,
                    sizeBytes = a.longVal("size", 0L).coerceAtLeast(0L),
                    downloadCount = a.longVal("download_count", 0L).coerceAtLeast(0L),
                    isUnsigned = lower.contains("unsigned")
                )
            }.sortedWith(
                compareBy<ReleaseApkAsset>(
                    { it.isUnsigned },
                    { !it.name.lowercase().contains("release") },
                    { it.name.lowercase() }
                )
            ).firstOrNull()

            parsed.add(
                GitHubReleaseItem(
                    id = id,
                    tagName = tag,
                    versionName = version,
                    title = title,
                    body = body,
                    htmlUrl = htmlUrl,
                    publishedAt = publishedAt,
                    isPrerelease = prerelease,
                    releaseApk = releaseApk,
                    assetChecked = true
                )
            )
        }

        return parsed.sortedWith { a, b ->
            val cmp = compareSemVer(b.versionName, a.versionName)
            if (cmp != 0) cmp else b.publishedAt.compareTo(a.publishedAt)
        }
    }

    /**
     * Multi-source zero-rate-limit release fetcher:
     * 1. `releases.atom` + parallel `expanded_assets/<tag>` (same web host as browser, ZERO 60/hr API limit!)
     * 2. `github.com/.../releases` HTML page + parallel `expanded_assets/<tag>`
     * 3. `api.github.com` JSON API as final fallback
     */
    suspend fun fetchReleasesSmart(
        atomUrl: String = ATOM_FEED_URL,
        releasesHtmlUrl: String = RELEASES_PAGE_URL,
        expandedAssetsPrefix: String = EXPANDED_ASSETS_PREFIX,
        apiUrl: String = DEFAULT_API_URL,
        baseHost: String = GITHUB_HOST,
        userAgent: String = "Folio-Android",
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 12_000
    ): Result<ReleaseFetchResult> = withContext(Dispatchers.IO) {
        val errors = ArrayList<String>(3)

        // Tier 1: GitHub Web Atom Feed (ZERO API rate limit!)
        val atomAttempt = runCatching {
            val xml = fetchText(
                urlStr = atomUrl,
                headers = mapOf(
                    "Accept" to "application/atom+xml, application/xml, text/xml, */*",
                    "User-Agent" to BROWSER_USER_AGENT
                ),
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            val parsed = parseReleasesAtomXml(xml, repoPageBase = releasesHtmlUrl)
            if (parsed.isEmpty()) throw IOException("Atom 订阅未解析到版本记录")
            val enriched = enrichTopReleaseAssets(
                releases = parsed,
                expandedAssetsPrefix = expandedAssetsPrefix,
                baseHost = baseHost,
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            ReleaseFetchResult(releases = enriched, sourceLabel = "GitHub 主站 · 免限流")
        }
        if (atomAttempt.isSuccess) return@withContext atomAttempt
        errors.add("Atom: ${atomAttempt.exceptionOrNull()?.message ?: "失败"}")

        // Tier 2: GitHub Web Releases HTML page (same exact page opened by browser!)
        val htmlAttempt = runCatching {
            val html = fetchText(
                urlStr = releasesHtmlUrl,
                headers = mapOf(
                    "Accept" to "text/html,application/xhtml+xml,*/*",
                    "User-Agent" to BROWSER_USER_AGENT
                ),
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            val parsed = parseReleasesHtmlPage(html, repoPageBase = releasesHtmlUrl)
            if (parsed.isEmpty()) throw IOException("网页未解析到版本标签")
            val enriched = enrichTopReleaseAssets(
                releases = parsed,
                expandedAssetsPrefix = expandedAssetsPrefix,
                baseHost = baseHost,
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            ReleaseFetchResult(releases = enriched, sourceLabel = "GitHub 网页 · 免限流")
        }
        if (htmlAttempt.isSuccess) return@withContext htmlAttempt
        errors.add("Web: ${htmlAttempt.exceptionOrNull()?.message ?: "失败"}")

        // Tier 3: GitHub REST API JSON fallback
        val apiAttempt = fetchReleases(
            apiUrl = apiUrl,
            userAgent = userAgent,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        ).map { ReleaseFetchResult(releases = it, sourceLabel = "GitHub API") }
        if (apiAttempt.isSuccess) return@withContext apiAttempt
        errors.add("API: ${apiAttempt.exceptionOrNull()?.message ?: "失败"}")

        Result.failure(
            IOException("无法连接 GitHub 获取版本列表，请确认当前处于可访问 GitHub 的外网环境。（${errors.first()}）")
        )
    }

    /**
     * Fetches the exact Release `.apk` asset for a single tag via GitHub's lightweight
     * `expanded_assets/<tag>` web endpoint (zero API rate limit!), with direct `Folio-release.apk`
     * HEAD probe fallback.
     */
    suspend fun fetchReleaseAssetForTag(
        tagName: String,
        expandedAssetsPrefix: String = EXPANDED_ASSETS_PREFIX,
        baseHost: String = GITHUB_HOST,
        connectTimeoutMs: Int = 7_000,
        readTimeoutMs: Int = 10_000
    ): ReleaseApkAsset? = withContext(Dispatchers.IO) {
        val url = "${expandedAssetsPrefix.trimEnd('/')}/$tagName"
        val fromExpanded = runCatching {
            val html = fetchText(
                urlStr = url,
                headers = mapOf(
                    "Accept" to "text/html, */*",
                    "X-Requested-With" to "XMLHttpRequest",
                    "User-Agent" to BROWSER_USER_AGENT
                ),
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            parseExpandedAssetsHtml(html, baseHost = baseHost)
        }.getOrNull()

        if (fromExpanded != null) return@withContext fromExpanded

        // Lightweight HEAD fallback on Folio's canonical signed Release APK path
        val canonicalUrl = "${baseHost.trimEnd('/')}/$REPO_OWNER/$REPO_NAME/releases/download/$tagName/Folio-release.apk"
        runCatching {
            val conn = openWithRedirects(
                urlStr = canonicalUrl,
                method = "HEAD",
                headers = mapOf("User-Agent" to BROWSER_USER_AGENT),
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            try {
                if (conn.responseCode in 200..299) {
                    ReleaseApkAsset(
                        name = "Folio-release.apk",
                        downloadUrl = canonicalUrl,
                        sizeBytes = conn.contentLengthLong.coerceAtLeast(0L),
                        isUnsigned = false
                    )
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private suspend fun enrichTopReleaseAssets(
        releases: List<GitHubReleaseItem>,
        expandedAssetsPrefix: String,
        baseHost: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): List<GitHubReleaseItem> = coroutineScope {
        val headCount = minOf(EAGER_ASSET_ENRICH_COUNT, releases.size)
        val enrichedHead = releases.take(headCount).map { rel ->
            async(Dispatchers.IO) {
                val asset = fetchReleaseAssetForTag(
                    tagName = rel.tagName,
                    expandedAssetsPrefix = expandedAssetsPrefix,
                    baseHost = baseHost,
                    connectTimeoutMs = connectTimeoutMs,
                    readTimeoutMs = readTimeoutMs
                )
                rel.copy(releaseApk = asset, assetChecked = true)
            }
        }.awaitAll()
        enrichedHead + releases.drop(headCount)
    }

    suspend fun fetchReleases(
        apiUrl: String = DEFAULT_API_URL,
        userAgent: String = "Folio-Android",
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 12_000
    ): Result<List<GitHubReleaseItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openWithRedirects(
                urlStr = apiUrl,
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "X-GitHub-Api-Version" to "2022-11-28",
                    "User-Agent" to userAgent
                ),
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            try {
                val code = conn.responseCode
                if (code == 403 || code == 429) {
                    throw IOException("GitHub API 访问频率受限 (HTTP $code)")
                }
                if (code !in 200..299) {
                    throw IOException("GitHub 返回异常状态码 HTTP $code")
                }
                val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                parseReleasesJson(body)
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadApk(
        url: String,
        targetFile: File,
        expectedSize: Long = 0L,
        userAgent: String = BROWSER_USER_AGENT,
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 25_000,
        isCancelled: () -> Boolean = { false },
        onProgress: (downloadedBytes: Long, totalBytes: Long, bytesPerSec: Long) -> Unit = { _, _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        runCatching {
            targetFile.parentFile?.mkdirs()
            if (partFile.exists()) partFile.delete()

            val conn = openWithRedirects(
                urlStr = url,
                headers = mapOf(
                    "Accept" to "application/octet-stream, */*",
                    "User-Agent" to userAgent
                ),
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IOException("下载失败 (HTTP $code)，请检查外网连接")
                }
                val serverContentLen = conn.contentLengthLong.takeIf { it > 0L }
                val displayTotal = serverContentLen ?: expectedSize.coerceAtLeast(0L)
                var downloaded = 0L
                var windowBytes = 0L
                var windowStartMs = System.currentTimeMillis()
                var lastReportMs = 0L
                var speedBps = 0L
                val headerBytes = ByteArray(4)
                var headerRead = 0

                BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (isCancelled()) {
                                throw IOException("已取消下载")
                            }
                            val read = input.read(buf)
                            if (read <= 0) break
                            if (headerRead < 4) {
                                val take = minOf(4 - headerRead, read)
                                System.arraycopy(buf, 0, headerBytes, headerRead, take)
                                headerRead += take
                            }
                            output.write(buf, 0, read)
                            downloaded += read
                            windowBytes += read

                            val now = System.currentTimeMillis()
                            val elapsed = now - windowStartMs
                            if (elapsed >= 250L) {
                                val instantBps = (windowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                speedBps = if (speedBps == 0L) instantBps else ((speedBps * 65L + instantBps * 35L) / 100L)
                                windowBytes = 0L
                                windowStartMs = now
                            }
                            // 30Hz fine-grained progress reports for 120Hz silky UI interpolation
                            if (now - lastReportMs >= 33L || (displayTotal > 0L && downloaded >= displayTotal)) {
                                lastReportMs = now
                                onProgress(downloaded, displayTotal, speedBps)
                            }
                        }
                        output.flush()
                    }
                }

                if (isCancelled()) throw IOException("已取消下载")

                // Validate APK/ZIP local file header (`PK\x03\x04`) so captive-portal HTML pages never slip through
                val isValidApkMagic = headerRead == 4 &&
                    headerBytes[0] == 0x50.toByte() &&
                    headerBytes[1] == 0x4B.toByte() &&
                    headerBytes[2] == 0x03.toByte() &&
                    headerBytes[3] == 0x04.toByte()
                if (!isValidApkMagic) {
                    throw IOException("下载的文件不是有效的 APK 安装包（可能被网络拦截，请检查外网代理）")
                }
                // Check exact Content-Length when reported by the CDN server (safe even when HTML size was rounded)
                if (serverContentLen != null && downloaded < serverContentLen) {
                    throw IOException("安装包下载不完整（仅收到 $downloaded / $serverContentLen 字节）")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(downloaded, serverContentLen ?: downloaded, speedBps)
                targetFile
            } finally {
                conn.disconnect()
            }
        }.onFailure {
            runCatching { partFile.delete() }
        }
    }

    private fun fetchText(
        urlStr: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): String {
        val conn = openWithRedirects(
            urlStr = urlStr,
            headers = headers,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun openWithRedirects(
        urlStr: String,
        method: String = "GET",
        headers: Map<String, String>,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection {
        var currentUrl = urlStr
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                useCaches = false
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) {
                    throw IOException("重定向缺少目标地址 (HTTP $code)")
                }
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        throw IOException("重定向次数过多")
    }

    private fun parseHumanSizeBytes(text: String): Long {
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*(GB|MB|KB|Bytes|B)\\b", RegexOption.IGNORE_CASE).find(text)
            ?: return 0L
        val value = m.groupValues[1].toDoubleOrNull() ?: return 0L
        val unit = m.groupValues[2].uppercase()
        return when (unit) {
            "GB" -> (value * 1024.0 * 1024.0 * 1024.0).roundToLong()
            "MB" -> (value * 1024.0 * 1024.0).roundToLong()
            "KB" -> (value * 1024.0).roundToLong()
            else -> value.roundToLong()
        }
    }

    private fun decodeHtmlEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        var s = raw
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
        s = Regex("&#(\\d+);").replace(s) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
        s = Regex("&#x([0-9a-fA-F]+);").replace(s) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
        return s.replace("&amp;", "&")
    }

    private fun htmlToReadableText(html: String): String {
        if (html.isBlank()) return ""
        val stripped = html
            .replace(Regex("<li[^>]*>", RegexOption.IGNORE_CASE), "\n• ")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div|h[1-6]|ul|ol|li)>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
        return decodeHtmlEntities(stripped)
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}

object ApkInstallerHelper {

    fun updateCacheDir(context: Context): File = File(context.cacheDir, "updates").apply { mkdirs() }

    fun pruneOldCachedApks(context: Context, maxAgeMs: Long = 24L * 60L * 60L * 1000L) {
        val dir = File(context.cacheDir, "updates")
        if (!dir.isDirectory) return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".part") || f.lastModified() < cutoff) {
                runCatching { f.delete() }
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun openUnknownSourcesSettings(context: Context): Result<Unit> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun launchApkInstall(context: Context, apkFile: File): Result<Unit> = runCatching {
        require(apkFile.exists() && apkFile.length() > 0L) { "安装包不存在，请重新下载" }
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openUrlInBrowser(context: Context, url: String): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    suspend fun copyApkToDownloads(apkFile: File, desiredFileName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(apkFile.exists() && apkFile.length() > 0L) { "安装包不存在" }
                val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    .apply { mkdirs() }
                val cleanName = desiredFileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                val target = File(downloadDir, cleanName)
                apkFile.copyTo(target, overwrite = true)
                target
            }
        }
}
