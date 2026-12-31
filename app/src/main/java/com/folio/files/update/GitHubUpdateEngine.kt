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
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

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
    val releaseApk: ReleaseApkAsset?
)

/**
 * Pure-Kotlin zero-dependency GitHub Releases updater engine:
 * - Queries `api.github.com/repos/Numenort/Folio/releases` via standard `HttpURLConnection`
 * - Parses JSON with [SimpleJson], compares semantic versions accurately, and lets users pick ANY release
 * - Streams APK downloads with manual multi-hop redirect handling, ZIP/APK magic verification, progress & cancel
 */
object GitHubUpdateEngine {

    const val REPO_OWNER = "Numenort"
    const val REPO_NAME = "Folio"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    const val DEFAULT_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=30"

    private const val MAX_REDIRECTS = 6

    fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V")
    }

    /**
     * Semantic version comparator supporting numeric dotted segments and optional `-prerelease` suffixes.
     * Examples: `v1.9.10 > v1.9.4 > v1.9.3 > v1.9.3-beta.1 > v1.9.2`.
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
                    releaseApk = releaseApk
                )
            )
        }

        return parsed.sortedWith { a, b ->
            val cmp = compareSemVer(b.versionName, a.versionName)
            if (cmp != 0) cmp else b.publishedAt.compareTo(a.publishedAt)
        }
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
                    throw IOException("GitHub API 访问频率受限 (HTTP $code)，请稍后重试或点击右上角用浏览器打开")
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
        userAgent: String = "Folio-Android",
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
                    "Accept" to "application/octet-stream",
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
                val contentLen = conn.contentLengthLong.takeIf { it > 0L } ?: expectedSize.coerceAtLeast(0L)
                var downloaded = 0L
                var windowBytes = 0L
                var windowStartMs = System.currentTimeMillis()
                var lastReportMs = 0L
                var speedBps = 0L
                val headerBytes = ByteArray(4)
                var headerRead = 0

                BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(64 * 1024)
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
                            if (elapsed >= 500L) {
                                speedBps = (windowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                windowBytes = 0L
                                windowStartMs = now
                            }
                            if (now - lastReportMs >= 160L || (contentLen > 0L && downloaded >= contentLen)) {
                                lastReportMs = now
                                onProgress(downloaded, contentLen, speedBps)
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
                if (expectedSize > 0L && downloaded < expectedSize) {
                    throw IOException("安装包下载不完整（仅收到 $downloaded / $expectedSize 字节）")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(downloaded, if (contentLen > 0L) contentLen else downloaded, speedBps)
                targetFile
            } finally {
                conn.disconnect()
            }
        }.onFailure {
            runCatching { partFile.delete() }
        }
    }

    private fun openWithRedirects(
        urlStr: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection {
        var currentUrl = urlStr
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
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
