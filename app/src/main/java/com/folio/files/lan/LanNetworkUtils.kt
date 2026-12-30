package com.folio.files.lan

import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Pure JDK LAN networking & cross-platform (macOS + Windows) HTTP helpers.
 */
object LanNetworkUtils {

    /**
     * Discovers reachable LAN IPv4 addresses on Wi-Fi, Hotspot AP, or Ethernet interfaces,
     * excluding loopback, link-local (169.254.x.x), VPN tunnels, and cellular interfaces.
     */
    fun discoverLanIpv4Addresses(): List<String> {
        data class Candidate(val ip: String, val priority: Int)
        val candidates = ArrayList<Candidate>()

        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase()
                if (name.startsWith("rmnet") ||
                    name.startsWith("ccmni") ||
                    name.startsWith("pdp") ||
                    name.startsWith("tun") ||
                    name.startsWith("ppp") ||
                    name.startsWith("dummy")
                ) {
                    continue
                }
                val priority = when {
                    name.startsWith("wlan") || name.startsWith("wifi") -> 0
                    name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 1
                    name.startsWith("eth") || name.startsWith("en") -> 2
                    name.startsWith("rndis") || name.startsWith("usb") -> 3
                    else -> 4
                }
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        candidates.add(Candidate(ip, priority))
                    }
                }
            }
        }

        return candidates
            .sortedWith(compareBy<Candidate> { it.priority }.thenBy { it.ip })
            .map { it.ip }
            .distinct()
    }

    /**
     * Builds an RFC 5987 Content-Disposition header that renders Chinese, Emoji, and special
     * characters cleanly on macOS Safari/Chrome AND Windows Edge/Chrome/Firefox.
     */
    fun buildContentDisposition(fileName: String, inline: Boolean): String {
        val type = if (inline) "inline" else "attachment"
        val asciiFallback = buildString(fileName.length) {
            for (ch in fileName) {
                if (ch.code in 0x20..0x7E && ch != '"' && ch != '\\' && ch != ';') {
                    append(ch)
                } else {
                    append('_')
                }
            }
        }.ifBlank { "download" }
        val rfc5987 = encodeRfc5987(fileName)
        return "$type; filename=\"$asciiFallback\"; filename*=UTF-8''$rfc5987"
    }

    fun encodeRfc5987(value: String): String {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isAttrChar = (c in 'a'.code..'z'.code) ||
                (c in 'A'.code..'Z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
            if (isAttrChar) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append("0123456789ABCDEF"[c ushr 4])
                sb.append("0123456789ABCDEF"[c and 0x0F])
            }
        }
        return sb.toString()
    }

    /**
     * Sanitizes a relative path sent by macOS or Windows browsers (normalizes `\` -> `/`,
     * strips control characters & Windows-illegal filename chars, and rejects `..` traversal).
     * Returns null if path traversal (`..`) is detected.
     */
    fun sanitizeRelativePath(raw: String): String? {
        val unified = raw.replace('\\', '/').trim()
        if (unified.isEmpty() || unified == "/") return ""
        val segments = unified.split('/')
        val clean = ArrayList<String>(segments.size)
        for (seg in segments) {
            if (seg.isEmpty() || seg == ".") continue
            if (seg == "..") return null
            val safeSeg = sanitizeFileNameSegment(seg)
            if (safeSeg.isEmpty() || safeSeg == "." || safeSeg == "..") return null
            clean.add(safeSeg)
        }
        return clean.joinToString("/")
    }

    fun sanitizeFileNameSegment(segment: String): String {
        val sb = StringBuilder(segment.length)
        for (ch in segment) {
            val bad = ch.code < 0x20 || ch == '<' || ch == '>' || ch == ':' ||
                ch == '"' || ch == '/' || ch == '\\' || ch == '|' || ch == '?' || ch == '*'
            if (!bad) sb.append(ch) else sb.append('_')
        }
        return sb.toString().trim().trimEnd('.')
    }

    /**
     * Resolves a relative path strictly inside [rootDir], guarding against path traversal
     * and symlink escapes via canonical path verification.
     */
    fun resolveSafeChild(rootDir: File, rawRelativePath: String): File? {
        val cleanRel = sanitizeRelativePath(rawRelativePath) ?: return null
        val canonicalRoot = runCatching { rootDir.canonicalFile }.getOrNull() ?: return null
        val candidate = if (cleanRel.isEmpty()) canonicalRoot else File(canonicalRoot, cleanRel)
        val canonicalTarget = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val rootPath = canonicalRoot.path
        val targetPath = canonicalTarget.path
        return if (targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)) {
            canonicalTarget
        } else {
            null
        }
    }

    fun mimeTypeFor(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "js", "mjs" -> "application/javascript; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "txt", "log", "md", "markdown", "csv", "ini", "cfg", "conf", "yml", "yaml",
            "kt", "java", "py", "sh", "c", "cpp", "h", "ts", "tsx", "jsx", "gradle", "properties" -> "text/plain; charset=utf-8"
            "xml" -> "application/xml; charset=utf-8"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "heic", "heif" -> "image/heic"
            "avif" -> "image/avif"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a", "aac" -> "audio/mp4"
            "flac" -> "audio/flac"
            "ogg", "opus" -> "audio/ogg"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "gz" -> "application/gzip"
            "7z" -> "application/x-7z-compressed"
            "rar" -> "application/vnd.rar"
            "apk" -> "application/vnd.android.package-archive"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> "application/octet-stream"
        }
    }

    fun parseQueryParams(query: String?): Map<String, String> {
        if (query.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
            val rawVal = if (eq >= 0) pair.substring(eq + 1) else ""
            val key = decodeUrlComponent(rawKey)
            val value = decodeUrlComponent(rawVal)
            map[key] = value
        }
        return map
    }

    fun decodeUrlComponent(raw: String): String {
        return runCatching {
            java.net.URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)
    }

    fun encodeUrlComponent(raw: String): String {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }
}
