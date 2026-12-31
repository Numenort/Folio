package com.folio.files.lan

import com.folio.files.engine.PathRouter
import com.folio.files.engine.TrashManager
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.runBlocking
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Lightweight, pure-JDK RFC 4918 WebDAV handler mounted at `/dav`.
 *
 * Compatible with:
 * - macOS Finder (`Cmd + K` -> `http://<ip>:<port>/dav`) including LOCK/UNLOCK/PROPPATCH for R/W mount
 * - Windows Explorer ("Map Network Drive" / WebClient Mini-Redirector)
 * - Linux GNOME Files / Dolphin / rclone / Cyberduck
 */
internal class LanWebDavHandler(
    private val rootDirProvider: () -> File,
    private val isReadOnly: () -> Boolean,
    private val isRunning: () -> Boolean,
    private val allowedTrashRootsProvider: () -> List<String>,
    private val onFilesChanged: (String) -> Unit,
    private val onBeginTransfer: () -> Unit,
    private val onEndTransfer: () -> Unit,
    private val onSentBytes: (Long) -> Unit,
    private val onReceivedBytes: (Long) -> Unit,
    private val onLog: (LanTransferDirection, String, String, String) -> Unit,
    private val copyChunkedInput: (InputStream, OutputStream, ByteArray, (Long) -> Unit) -> Long
) {
    fun handle(
        method: String,
        rawPath: String,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream,
        clientIp: String
    ) {
        val relPath = extractDavRelPath(rawPath)
        when (method) {
            "OPTIONS" -> handleOptions(output)
            "PROPFIND" -> handlePropfind(relPath, headers, input, output)
            "PROPPATCH" -> handleProppatch(rawPath, headers, input, output)
            "GET", "HEAD" -> handleGet(relPath, headers, output, clientIp, headOnly = method == "HEAD")
            "PUT" -> handlePut(relPath, headers, input, output, clientIp)
            "MKCOL" -> handleMkcol(relPath, output, clientIp)
            "DELETE" -> handleDelete(relPath, output, clientIp)
            "MOVE" -> handleMoveOrCopy(relPath, headers, output, clientIp, isMove = true)
            "COPY" -> handleMoveOrCopy(relPath, headers, output, clientIp, isMove = false)
            "LOCK" -> handleLock(headers, input, output)
            "UNLOCK" -> sendEmpty(output, 204, "No Content")
            else -> sendEmpty(output, 405, "Method Not Allowed")
        }
    }

    private fun extractDavRelPath(rawPath: String): String {
        val stripped = when {
            rawPath == "/dav" || rawPath == "/dav/" -> ""
            rawPath.startsWith("/dav/") -> rawPath.substring(5)
            else -> ""
        }
        return stripped.split('/')
            .filter { it.isNotEmpty() }
            .joinToString("/") { LanNetworkUtils.decodeUrlComponent(it) }
    }

    private fun handleOptions(output: OutputStream) {
        val hdr = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("DAV: 1, 2\r\n")
            append("MS-Author-Via: DAV\r\n")
            append("Allow: OPTIONS, GET, HEAD, PUT, DELETE, PROPFIND, PROPPATCH, MKCOL, COPY, MOVE, LOCK, UNLOCK\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()
    }

    private fun handlePropfind(
        relPath: String,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream
    ) {
        drainSmallBody(input, headers)
        val rootDir = rootDirProvider()
        val target = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (target == null) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        if (!target.exists()) {
            sendEmpty(output, 404, "Not Found")
            return
        }

        val depth = headers["depth"]?.trim()?.lowercase() ?: "1"
        val entries = ArrayList<Pair<File, String>>()
        val cleanRel = relativeFromRoot(rootDir, target)
        entries.add(target to cleanRel)

        if (target.isDirectory && depth != "0") {
            val children = target.listFiles().orEmpty()
                .filter { it.name != TrashManager.TRASH_DIR_NAME && it.name != ".nomedia" }
                .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            for (c in children) {
                val childRel = if (cleanRel.isEmpty()) c.name else "$cleanRel/${c.name}"
                entries.add(c to childRel)
            }
        }

        val xml = buildString(entries.size * 380 + 128) {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
            append("<d:multistatus xmlns:d=\"DAV:\">\n")
            for ((file, itemRel) in entries) {
                val href = buildDavHref(itemRel, file.isDirectory)
                val displayName = if (itemRel.isEmpty()) "Folio" else file.name
                val lastMod = formatRfc1123(file.lastModified())
                val etag = "\"${file.lastModified()}-${if (file.isDirectory) 0L else file.length()}\""
                append("  <d:response>\n")
                append("    <d:href>").append(xmlEscape(href)).append("</d:href>\n")
                append("    <d:propstat>\n")
                append("      <d:prop>\n")
                append("        <d:displayname>").append(xmlEscape(displayName)).append("</d:displayname>\n")
                append("        <d:getlastmodified>").append(lastMod).append("</d:getlastmodified>\n")
                append("        <d:getetag>").append(etag).append("</d:getetag>\n")
                if (file.isDirectory) {
                    append("        <d:resourcetype><d:collection/></d:resourcetype>\n")
                } else {
                    append("        <d:resourcetype/>\n")
                    append("        <d:getcontentlength>").append(file.length().coerceAtLeast(0L)).append("</d:getcontentlength>\n")
                    append("        <d:getcontenttype>").append(xmlEscape(LanNetworkUtils.mimeTypeFor(file.name))).append("</d:getcontenttype>\n")
                }
                append("      </d:prop>\n")
                append("      <d:status>HTTP/1.1 200 OK</d:status>\n")
                append("    </d:propstat>\n")
                append("  </d:response>\n")
            }
            append("</d:multistatus>\n")
        }
        sendBytes(output, 207, "Multi-Status", "application/xml; charset=utf-8", xml.toByteArray(StandardCharsets.UTF_8))
    }

    private fun handleProppatch(
        rawPath: String,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream
    ) {
        drainSmallBody(input, headers)
        if (isReadOnly()) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:">
  <d:response>
    <d:href>${xmlEscape(rawPath)}</d:href>
    <d:propstat>
      <d:prop/>
      <d:status>HTTP/1.1 200 OK</d:status>
    </d:propstat>
  </d:response>
</d:multistatus>"""
        sendBytes(output, 207, "Multi-Status", "application/xml; charset=utf-8", xml.toByteArray(StandardCharsets.UTF_8))
    }

    private fun handleLock(
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream
    ) {
        drainSmallBody(input, headers)
        if (isReadOnly()) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        val token = "urn:uuid:${UUID.randomUUID()}"
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<d:prop xmlns:d="DAV:">
  <d:lockdiscovery>
    <d:activelock>
      <d:locktype><d:write/></d:locktype>
      <d:lockscope><d:exclusive/></d:lockscope>
      <d:depth>0</d:depth>
      <d:timeout>Second-1800</d:timeout>
      <d:locktoken><d:href>$token</d:href></d:locktoken>
    </d:activelock>
  </d:lockdiscovery>
</d:prop>"""
        sendBytes(
            output = output,
            code = 200,
            reason = "OK",
            contentType = "application/xml; charset=utf-8",
            data = xml.toByteArray(StandardCharsets.UTF_8),
            extraHeaders = mapOf("Lock-Token" to "<$token>")
        )
    }

    private fun handleGet(
        relPath: String,
        headers: Map<String, String>,
        output: OutputStream,
        clientIp: String,
        headOnly: Boolean
    ) {
        val rootDir = rootDirProvider()
        val file = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (file == null) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        if (!file.exists()) {
            sendEmpty(output, 404, "Not Found")
            return
        }
        if (file.isDirectory) {
            sendEmpty(output, 200, "OK")
            return
        }

        val fileLen = file.length().coerceAtLeast(0L)
        val mime = LanNetworkUtils.mimeTypeFor(file.name)
        val etag = "\"${file.lastModified()}-$fileLen\""
        val rangeHeader = headers["range"]
        var start = 0L
        var end = (fileLen - 1L).coerceAtLeast(0L)
        var partial = false

        if (rangeHeader != null && rangeHeader.startsWith("bytes=", ignoreCase = true) && fileLen > 0L) {
            val spec = rangeHeader.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val s = spec.substring(0, dash).trim().toLongOrNull()
                val e = spec.substring(dash + 1).trim().toLongOrNull()
                if (s != null) {
                    start = s
                    end = (e ?: (fileLen - 1L)).coerceAtMost(fileLen - 1L)
                    partial = true
                }
            }
            if (partial && (start < 0L || start >= fileLen || start > end)) {
                sendEmpty(output, 416, "Range Not Satisfiable")
                return
            }
        }

        val contentLength = if (fileLen == 0L) 0L else (end - start + 1L)
        val hdr = buildString {
            append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("ETag: $etag\r\n")
            append("Last-Modified: ${formatRfc1123(file.lastModified())}\r\n")
            if (partial) append("Content-Range: bytes $start-$end/$fileLen\r\n")
            append("Content-Length: $contentLength\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()
        if (headOnly || contentLength == 0L) return

        onBeginTransfer()
        try {
            val buf = ByteArray(256 * 1024)
            RandomAccessFile(file, "r").use { raf ->
                if (start > 0L) raf.seek(start)
                var rem = contentLength
                while (rem > 0L && isRunning()) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    rem -= n
                    onSentBytes(n.toLong())
                }
            }
            output.flush()
            if (!file.name.startsWith("._") && file.name != ".DS_Store" && (!partial || start == 0L)) {
                onLog(LanTransferDirection.DOWNLOAD, "WebDAV 读取 ${file.name}", "${fileLen} B", clientIp)
            }
        } finally {
            onEndTransfer()
        }
    }

    private fun handlePut(
        relPath: String,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream,
        clientIp: String
    ) {
        if (isReadOnly()) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        val rootDir = rootDirProvider()
        val target = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (target == null || target == rootDir) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        val parent = target.parentFile
        if (parent == null || !parent.exists() || !parent.isDirectory) {
            sendEmpty(output, 409, "Conflict")
            return
        }

        val existed = target.exists()
        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
        if (contentLength < 0L && !isChunked) {
            sendEmpty(output, 411, "Length Required")
            return
        }

        val tempFile = File(parent, ".folio_dav_${UUID.randomUUID().toString().take(8)}.part")
        onBeginTransfer()
        var written = 0L
        var ok = false
        try {
            val buf = ByteArray(256 * 1024)
            BufferedOutputStream(FileOutputStream(tempFile), 256 * 1024).use { fos ->
                if (isChunked) {
                    written = copyChunkedInput(input, fos, buf, onReceivedBytes)
                } else {
                    var rem = contentLength
                    while (rem > 0L && isRunning()) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                        rem -= n
                        written += n
                        onReceivedBytes(n.toLong())
                    }
                    if (rem != 0L) throw IOException("WebDAV PUT 流中断")
                }
                fos.flush()
            }
            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            ok = true
            onFilesChanged(parent.absolutePath)
            if (!target.name.startsWith("._") && target.name != ".DS_Store") {
                onLog(LanTransferDirection.UPLOAD, "WebDAV 写入 ${target.name}", "$written B", clientIp)
            }
            if (existed) sendEmpty(output, 204, "No Content") else sendEmpty(output, 201, "Created")
        } catch (_: Exception) {
            sendEmpty(output, 500, "Internal Server Error")
        } finally {
            if (!ok) runCatching { tempFile.delete() }
            onEndTransfer()
        }
    }

    private fun handleMkcol(relPath: String, output: OutputStream, clientIp: String) {
        if (isReadOnly()) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        val rootDir = rootDirProvider()
        val target = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (target == null || target == rootDir) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        if (target.exists()) {
            sendEmpty(output, 405, "Method Not Allowed")
            return
        }
        val parent = target.parentFile
        if (parent == null || !parent.exists()) {
            sendEmpty(output, 409, "Conflict")
            return
        }
        if (target.mkdir()) {
            onFilesChanged(parent.absolutePath)
            onLog(LanTransferDirection.ACTION, "WebDAV 新建目录 ${target.name}", relPath, clientIp)
            sendEmpty(output, 201, "Created")
        } else {
            sendEmpty(output, 500, "Internal Server Error")
        }
    }

    private fun handleDelete(relPath: String, output: OutputStream, clientIp: String) {
        if (isReadOnly()) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        val rootDir = rootDirProvider()
        val target = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (target == null || target == rootDir) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        if (!target.exists()) {
            sendEmpty(output, 404, "Not Found")
            return
        }
        val parentPath = target.parent.orEmpty()
        // Delete macOS AppleDouble / Finder metadata files directly; move real user files safely to Trash
        if (target.name.startsWith("._") || target.name == ".DS_Store") {
            val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
            if (deleted) sendEmpty(output, 204, "No Content") else sendEmpty(output, 500, "Internal Server Error")
            return
        }
        val node = FileNode(
            path = target.absolutePath,
            name = target.name,
            parentPath = parentPath,
            isDirectory = target.isDirectory,
            size = if (target.isDirectory) -1L else target.length(),
            lastModified = target.lastModified(),
            extension = PathRouter.extensionOf(target.name, target.isDirectory),
            isHidden = target.name.startsWith("."),
            backend = StorageBackend.LOCAL_POSIX
        )
        val roots = allowedTrashRootsProvider().ifEmpty { listOf(rootDir.absolutePath) }
        val res = runBlocking { TrashManager.moveToTrash(listOf(node), roots) }
        if (res.trashedCount > 0) {
            onFilesChanged(parentPath)
            onLog(LanTransferDirection.ACTION, "WebDAV 移入回收站 ${target.name}", relPath, clientIp)
            sendEmpty(output, 204, "No Content")
        } else {
            val fallback = if (target.isDirectory) target.deleteRecursively() else target.delete()
            if (fallback) {
                onFilesChanged(parentPath)
                sendEmpty(output, 204, "No Content")
            } else {
                sendEmpty(output, 500, "Internal Server Error")
            }
        }
    }

    private fun handleMoveOrCopy(
        relPath: String,
        headers: Map<String, String>,
        output: OutputStream,
        clientIp: String,
        isMove: Boolean
    ) {
        if (isReadOnly()) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        val rootDir = rootDirProvider()
        val src = LanNetworkUtils.resolveSafeChild(rootDir, relPath)
        if (src == null || src == rootDir || !src.exists()) {
            sendEmpty(output, 404, "Not Found")
            return
        }
        val destHeader = headers["destination"]?.trim().orEmpty()
        if (destHeader.isEmpty()) {
            sendEmpty(output, 400, "Bad Request")
            return
        }
        val destRawPath = runCatching {
            if (destHeader.startsWith("http://", true) || destHeader.startsWith("https://", true)) {
                java.net.URI(destHeader).rawPath.orEmpty()
            } else {
                destHeader
            }
        }.getOrDefault(destHeader)

        val destRel = extractDavRelPath(destRawPath)
        val dst = LanNetworkUtils.resolveSafeChild(rootDir, destRel)
        if (dst == null || dst == rootDir) {
            sendEmpty(output, 403, "Forbidden")
            return
        }
        if (src.isDirectory && (dst.canonicalPath == src.canonicalPath || dst.canonicalPath.startsWith(src.canonicalPath + File.separator))) {
            sendEmpty(output, 409, "Conflict")
            return
        }
        val dstParent = dst.parentFile
        if (dstParent == null || !dstParent.exists()) {
            sendEmpty(output, 409, "Conflict")
            return
        }

        val overwrite = !headers["overwrite"].equals("F", ignoreCase = true)
        val existed = dst.exists()
        if (existed && !overwrite) {
            sendEmpty(output, 412, "Precondition Failed")
            return
        }
        if (existed) {
            if (dst.isDirectory) dst.deleteRecursively() else dst.delete()
        }

        val ok = if (isMove) {
            src.renameTo(dst) || (copyRecursive(src, dst) && (if (src.isDirectory) src.deleteRecursively() else src.delete()))
        } else {
            copyRecursive(src, dst)
        }
        if (ok) {
            src.parent?.let(onFilesChanged)
            onFilesChanged(dstParent.absolutePath)
            val verb = if (isMove) "WebDAV 移动" else "WebDAV 复制"
            onLog(LanTransferDirection.ACTION, "$verb ${src.name}", "→ ${dst.name}", clientIp)
            if (existed) sendEmpty(output, 204, "No Content") else sendEmpty(output, 201, "Created")
        } else {
            sendEmpty(output, 500, "Internal Server Error")
        }
    }

    private fun copyRecursive(src: File, dst: File): Boolean {
        return runCatching {
            if (src.isDirectory) {
                dst.mkdirs()
                for (child in src.listFiles().orEmpty()) {
                    if (!copyRecursive(child, File(dst, child.name))) return false
                }
            } else {
                FileInputStream(src).use { fis ->
                    FileOutputStream(dst).use { fos ->
                        fis.copyTo(fos, 128 * 1024)
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun buildDavHref(relPath: String, isDir: Boolean): String {
        if (relPath.isEmpty()) return "/dav/"
        val encoded = relPath.split('/')
            .filter { it.isNotEmpty() }
            .joinToString("/") { LanNetworkUtils.encodeRfc5987(it) }
        return if (isDir) "/dav/$encoded/" else "/dav/$encoded"
    }

    private fun relativeFromRoot(rootDir: File, file: File): String {
        val r = rootDir.canonicalPath
        val f = file.canonicalPath
        if (f == r) return ""
        return f.removePrefix(r).trimStart(File.separatorChar).replace(File.separatorChar, '/')
    }

    private fun drainSmallBody(input: InputStream, headers: Map<String, String>) {
        val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 64 * 1024) ?: 0
        if (len <= 0) return
        val buf = ByteArray(minOf(len, 4096))
        var rem = len
        while (rem > 0) {
            val n = input.read(buf, 0, minOf(buf.size, rem))
            if (n <= 0) break
            rem -= n
        }
    }

    private fun formatRfc1123(epochMs: Long): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("GMT")
        return fmt.format(Date(epochMs.coerceAtLeast(0L)))
    }

    private fun xmlEscape(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(c)
            }
        }
    }

    private fun sendBytes(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        data: ByteArray,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val sb = StringBuilder(256)
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(data.size).append("\r\n")
        for ((k, v) in extraHeaders) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("Connection: close\r\n\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        if (data.isNotEmpty()) output.write(data)
        output.flush()
    }

    private fun sendEmpty(output: OutputStream, code: Int, reason: String) {
        val hdr = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        output.write(hdr.toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()
    }
}
