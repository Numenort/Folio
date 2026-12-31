package com.folio.files.engine

import androidx.compose.runtime.Immutable
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

@Immutable
data class ZipVirtualItem(
    val entryPath: String, // Normalized path inside archive without leading/trailing slash
    val name: String,
    val isDirectory: Boolean,
    val uncompressedSize: Long,
    val compressedSize: Long,
    val lastModified: Long,
    val extension: String = PathRouter.extensionOf(name, isDirectory),
    val category: FileCategory = FileCategory.from(extension, isDirectory),
    val isEncrypted: Boolean = false
) {
    val isImage: Boolean get() = category == FileCategory.IMAGE
    val isPdf: Boolean get() = category == FileCategory.PDF
    val isTextPreviewable: Boolean get() = !isDirectory && FileCategory.isTextPreviewable(extension)
}

data class ZipArchiveIndex(
    val zipFilePath: String,
    val charsetName: String,
    val allEntries: List<ZipVirtualItem>,
    val totalUncompressedBytes: Long,
    val totalFileCount: Int,
    val formatLabel: String = "ZIP",
    val isEncrypted: Boolean = false
)

/**
 * Pure JDK ZIP engine (zero external library bloat) supporting:
 * 1. Automatic UTF-8 / GBK charset detection so Windows-created Chinese ZIPs never garble.
 * 2. Pure in-memory virtual directory browsing and text/image preview (ZERO extra disk usage!).
 * 3. Zip-Slip protected extraction (full archive or selected paths) and recursive compression.
 */
object ZipArchiveEngine {

    private val GBK_CHARSET: Charset by lazy {
        runCatching { Charset.forName("GBK") }.getOrDefault(StandardCharsets.UTF_8)
    }

    /**
     * Detects whether a ZIP file uses UTF-8 or GBK filenames by checking Central Directory
     * General Purpose Bit 11 (UTF-8 flag) and validating raw filename byte sequences.
     */
    fun detectZipCharset(file: File): Charset {
        // First try strict UTF-8 open; if ZipFile throws IllegalArgumentException (MALFORMED), it's GBK.
        val utf8Result = runCatching {
            ZipFile(file, StandardCharsets.UTF_8).use { zf ->
                var sawReplacement = false
                var sawHighAsciiWithoutUtf8 = false
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.name.indexOf('\uFFFD') >= 0) {
                        sawReplacement = true
                        break
                    }
                }
                if (sawReplacement) {
                    GBK_CHARSET
                } else {
                    // Inspect central directory bit-11 + raw bytes directly for edge cases where
                    // GBK bytes happen not to throw but fail strict UTF-8 decoding
                    if (hasInvalidUtf8EntryNamesInRawCentralDir(file)) {
                        sawHighAsciiWithoutUtf8 = true
                    }
                    if (sawHighAsciiWithoutUtf8) GBK_CHARSET else StandardCharsets.UTF_8
                }
            }
        }
        return utf8Result.getOrElse { GBK_CHARSET }
    }

    private fun hasInvalidUtf8EntryNamesInRawCentralDir(file: File): Boolean {
        return runCatching {
            val len = file.length()
            if (len < 22L) return false
            java.io.RandomAccessFile(file, "r").use { raf ->
                val searchLen = minOf(len, 65_557L).toInt()
                val tail = ByteArray(searchLen)
                raf.seek(len - searchLen)
                raf.readFully(tail)

                // Find End of Central Directory signature 0x06054b50
                var eocdPos = -1
                for (i in searchLen - 22 downTo 0) {
                    if (tail[i] == 0x50.toByte() &&
                        tail[i + 1] == 0x4b.toByte() &&
                        tail[i + 2] == 0x05.toByte() &&
                        tail[i + 3] == 0x06.toByte()
                    ) {
                        eocdPos = i
                        break
                    }
                }
                if (eocdPos < 0) return false
                val cdSize = readUInt32LE(tail, eocdPos + 12)
                val cdOffset = readUInt32LE(tail, eocdPos + 16)
                if (cdSize <= 0L || cdSize > 16L * 1024L * 1024L || cdOffset < 0L || cdOffset + cdSize > len) {
                    return false
                }

                val cd = ByteArray(cdSize.toInt())
                raf.seek(cdOffset)
                raf.readFully(cd)

                val strictUtf8 = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)

                var pos = 0
                while (pos + 46 <= cd.size) {
                    if (cd[pos] != 0x50.toByte() ||
                        cd[pos + 1] != 0x4b.toByte() ||
                        cd[pos + 2] != 0x01.toByte() ||
                        cd[pos + 3] != 0x02.toByte()
                    ) break
                    val flags = readUInt16LE(cd, pos + 8)
                    val nameLen = readUInt16LE(cd, pos + 28)
                    val extraLen = readUInt16LE(cd, pos + 30)
                    val commentLen = readUInt16LE(cd, pos + 32)
                    val nameStart = pos + 46
                    if (nameStart + nameLen > cd.size) break

                    val isUtf8FlagSet = (flags and 0x0800) != 0
                    if (!isUtf8FlagSet && nameLen > 0) {
                        var hasNonAscii = false
                        for (k in 0 until nameLen) {
                            if ((cd[nameStart + k].toInt() and 0x80) != 0) {
                                hasNonAscii = true
                                break
                            }
                        }
                        if (hasNonAscii) {
                            try {
                                strictUtf8.reset()
                                strictUtf8.decode(ByteBuffer.wrap(cd, nameStart, nameLen))
                            } catch (_: CharacterCodingException) {
                                return true
                            }
                        }
                    }
                    pos = nameStart + nameLen + extraLen + commentLen
                }
                false
            }
        }.getOrDefault(false)
    }

    private fun readUInt16LE(buf: ByteArray, offset: Int): Int {
        return (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readUInt32LE(buf: ByteArray, offset: Int): Long {
        return (buf[offset].toLong() and 0xFFL) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 24)
    }

    suspend fun indexArchive(zipFile: File): Result<ZipArchiveIndex> = withContext(Dispatchers.IO) {
        runCatching {
            val charset = detectZipCharset(zipFile)
            val items = ArrayList<ZipVirtualItem>(64)
            var totalUncompressed = 0L
            var totalFiles = 0

            ZipFile(zipFile, charset).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    coroutineContext.ensureActive()
                    val entry = entries.nextElement()
                    val rawNormalizedSlashes = entry.name.replace('\\', '/')
                    // Strict Zip-Slip guard before normalizing path segments
                    if (rawNormalizedSlashes.startsWith("/") ||
                        rawNormalizedSlashes.split('/').any { it == ".." }
                    ) {
                        throw SecurityException("检测到不安全的压缩包路径: ${entry.name}")
                    }
                    val norm = normalizeEntryPath(entry.name)
                    if (norm.isEmpty()) continue
                    val isDir = entry.isDirectory
                    val name = norm.substringAfterLast('/')
                    val size = entry.size.coerceAtLeast(0L)
                    if (!isDir) {
                        totalUncompressed += size
                        totalFiles++
                    }
                    items.add(
                        ZipVirtualItem(
                            entryPath = norm,
                            name = name,
                            isDirectory = isDir,
                            uncompressedSize = if (isDir) -1L else size,
                            compressedSize = entry.compressedSize.coerceAtLeast(0L),
                            lastModified = entry.time.coerceAtLeast(0L)
                        )
                    )
                }
            }
            ZipArchiveIndex(
                zipFilePath = zipFile.absolutePath,
                charsetName = charset.name(),
                allEntries = items,
                totalUncompressedBytes = totalUncompressed,
                totalFileCount = totalFiles
            )
        }
    }

    /**
     * Builds direct children for a virtual directory inside the indexed archive (pure in-memory,
     * synthesizes implicit parent directories when a ZIP only stores file paths).
     */
    fun listVirtualDirectory(index: ZipArchiveIndex, currentSubPath: String): List<ZipVirtualItem> {
        val normDir = normalizeEntryPath(currentSubPath)
        val prefix = if (normDir.isEmpty()) "" else "$normDir/"
        val children = LinkedHashMap<String, ZipVirtualItem>()

        for (item in index.allEntries) {
            if (prefix.isNotEmpty() && !item.entryPath.startsWith(prefix)) continue
            val remainder = if (prefix.isEmpty()) item.entryPath else item.entryPath.removePrefix(prefix)
            if (remainder.isEmpty()) continue
            val slashIdx = remainder.indexOf('/')
            if (slashIdx < 0) {
                val existing = children[remainder]
                if (existing == null || !item.isDirectory) {
                    children[remainder] = item
                }
            } else {
                val dirName = remainder.substring(0, slashIdx)
                val dirPath = if (prefix.isEmpty()) dirName else "$prefix$dirName"
                if (!children.containsKey(dirName)) {
                    children[dirName] = ZipVirtualItem(
                        entryPath = dirPath,
                        name = dirName,
                        isDirectory = true,
                        uncompressedSize = -1L,
                        compressedSize = 0L,
                        lastModified = item.lastModified
                    )
                }
            }
        }

        return children.values.sortedWith(
            compareByDescending<ZipVirtualItem> { it.isDirectory }
                .thenComparator { a, b -> NaturalSortComparator.compareNatural(a.name, b.name) }
        )
    }

    /**
     * Reads up to [maxBytes] of an entry directly into memory (ZERO temp files on disk!).
     */
    suspend fun readEntryBytesInMemory(
        zipFile: File,
        charsetName: String,
        entryPath: String,
        maxBytes: Int = 8 * 1024 * 1024
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(StandardCharsets.UTF_8)
            val targetNorm = normalizeEntryPath(entryPath)
            ZipFile(zipFile, charset).use { zf ->
                val entry = findEntry(zf, targetNorm) ?: throw IOException("压缩包中找不到条目: $entryPath")
                zf.getInputStream(entry).use { input ->
                    val out = ByteArrayOutputStream(minOf(entry.size.coerceAtLeast(1024L), maxBytes.toLong()).toInt())
                    val buf = ByteArray(64 * 1024)
                    var remaining = maxBytes
                    while (remaining > 0) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf, 0, minOf(buf.size, remaining))
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        remaining -= n
                    }
                    out.toByteArray()
                }
            }
        }
    }

    /**
     * Reads a text chunk from a ZIP entry directly in memory (zero disk extraction).
     */
    suspend fun readEntryTextInMemory(
        zipFile: File,
        charsetName: String,
        entryPath: String,
        maxBytes: Int = 256 * 1024
    ): Result<TextChunk> = withContext(Dispatchers.IO) {
        runCatching {
            val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(StandardCharsets.UTF_8)
            val targetNorm = normalizeEntryPath(entryPath)
            ZipFile(zipFile, charset).use { zf ->
                val entry = findEntry(zf, targetNorm) ?: throw IOException("压缩包中找不到条目: $entryPath")
                val total = entry.size.coerceAtLeast(0L)
                val bytes = readEntryBytesInMemory(zipFile, charsetName, entryPath, maxBytes).getOrThrow()
                val text = decodeTextAutoUtf8OrGbk(bytes)
                TextChunk(
                    text = text,
                    nextOffset = bytes.size.toLong(),
                    totalBytes = maxOf(total, bytes.size.toLong()),
                    hasMore = total > bytes.size
                )
            }
        }
    }

    /**
     * Extracts a single entry into an ephemeral cache file (for PdfRenderer or external apps).
     * Callers MUST delete the cache directory when closing the ZIP browser so zero space remains used!
     */
    suspend fun extractSingleEntryEphemeral(
        zipFile: File,
        charsetName: String,
        entryPath: String,
        ephemeralDir: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            ephemeralDir.mkdirs()
            val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(StandardCharsets.UTF_8)
            val targetNorm = normalizeEntryPath(entryPath)
            val safeName = "${targetNorm.hashCode().toUInt()}_${targetNorm.substringAfterLast('/')}"
            val outFile = File(ephemeralDir, safeName)
            ZipFile(zipFile, charset).use { zf ->
                val entry = findEntry(zf, targetNorm) ?: throw IOException("找不到压缩包条目")
                zf.getInputStream(entry).use { input ->
                    BufferedOutputStream(FileOutputStream(outFile), 128 * 1024).use { output ->
                        input.copyTo(output, bufferSize = 128 * 1024)
                    }
                }
            }
            outFile
        }
    }

    /**
     * Extracts all entries (or only [onlyEntryPrefixes]) into [destDir] with Zip-Slip path protection
     * and automatic UTF-8/GBK Chinese filename preservation.
     */
    suspend fun extractArchive(
        zipFile: File,
        destDir: File,
        charsetName: String? = null,
        onlyEntryPrefixes: Set<String>? = null,
        onProgress: ((extractedFiles: Int, currentName: String) -> Unit)? = null
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            destDir.mkdirs()
            val canonicalDest = destDir.canonicalPath
            val charset = if (charsetName != null) {
                runCatching { Charset.forName(charsetName) }.getOrDefault(detectZipCharset(zipFile))
            } else {
                detectZipCharset(zipFile)
            }
            var count = 0
            val buffer = ByteArray(256 * 1024)

            ZipFile(zipFile, charset).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    coroutineContext.ensureActive()
                    val entry = entries.nextElement()
                    val rawNormalizedSlashes = entry.name.replace('\\', '/')
                    // Strict Zip-Slip guard before normalizing path segments
                    if (rawNormalizedSlashes.startsWith("/") ||
                        rawNormalizedSlashes.split('/').any { it == ".." }
                    ) {
                        throw SecurityException("检测到不安全的压缩包路径: ${entry.name}")
                    }
                    val norm = normalizeEntryPath(entry.name)
                    if (norm.isEmpty()) continue
                    if (onlyEntryPrefixes != null && onlyEntryPrefixes.none { p ->
                            val np = normalizeEntryPath(p)
                            norm == np || norm.startsWith("$np/")
                        }
                    ) {
                        continue
                    }

                    val target = File(destDir, norm)
                    val canonicalTarget = target.canonicalPath
                    // Strict Zip-Slip guard
                    if (canonicalTarget != canonicalDest &&
                        !canonicalTarget.startsWith(canonicalDest + File.separator)
                    ) {
                        throw SecurityException("检测到不安全的压缩包路径: ${entry.name}")
                    }

                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        zf.getInputStream(entry).use { input ->
                            BufferedOutputStream(FileOutputStream(target), 256 * 1024).use { output ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val n = input.read(buffer)
                                    if (n <= 0) break
                                    output.write(buffer, 0, n)
                                }
                            }
                        }
                        if (entry.time > 0L) {
                            runCatching { target.setLastModified(entry.time) }
                        }
                        count++
                        onProgress?.invoke(count, norm.substringAfterLast('/'))
                    }
                }
            }
            count
        }
    }

    /**
     * Compresses [sourceNodes] into a standard UTF-8 ZIP archive at [outputZipFile].
     */
    suspend fun compressToZip(
        engine: UnifiedFileEngine,
        sourceNodes: List<FileNode>,
        outputZipFile: File,
        password: String? = null,
        encryptionMode: ZipEncryptionMode = ZipEncryptionMode.NONE,
        onProgress: ((packedFiles: Int, currentName: String) -> Unit)? = null
    ): Result<File> {
        if (!password.isNullOrEmpty() && encryptionMode != ZipEncryptionMode.NONE) {
            return EncryptedZipCodec.createEncryptedZip(
                engine = engine,
                sourceNodes = sourceNodes,
                outputZipFile = outputZipFile,
                password = password,
                mode = encryptionMode,
                onProgress = onProgress
            )
        }
        return compressToPlainZip(engine, sourceNodes, outputZipFile, onProgress)
    }

    private suspend fun compressToPlainZip(
        engine: UnifiedFileEngine,
        sourceNodes: List<FileNode>,
        outputZipFile: File,
        onProgress: ((packedFiles: Int, currentName: String) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceNodes.isNotEmpty()) { "未选择需要打包的文件" }
            outputZipFile.parentFile?.mkdirs()
            val buffer = ByteArray(256 * 1024)
            var packed = 0

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZipFile), 256 * 1024), StandardCharsets.UTF_8).use { zos ->
                zos.setLevel(Deflater.DEFAULT_COMPRESSION)

                suspend fun addNodeRecursive(node: FileNode, zipRelativePath: String) {
                    coroutineContext.ensureActive()
                    if (node.isDirectory) {
                        val dirEntryName = zipRelativePath.trimEnd('/') + "/"
                        val children = engine.listDirectory(node.path, showHidden = true).items
                        if (children.isEmpty()) {
                            zos.putNextEntry(ZipEntry(dirEntryName).apply { time = node.lastModified })
                            zos.closeEntry()
                        } else {
                            for (child in children) {
                                addNodeRecursive(child, "$dirEntryName${child.name}")
                            }
                        }
                    } else {
                        // Avoid recursively packing the output archive into itself
                        if (PathRouter.normalize(node.path) == PathRouter.normalize(outputZipFile.absolutePath)) {
                            return
                        }
                        val entry = ZipEntry(zipRelativePath).apply {
                            if (node.lastModified > 0L) time = node.lastModified
                        }
                        zos.putNextEntry(entry)
                        engine.openInputStream(node.path).getOrThrow().use { raw ->
                            BufferedInputStream(raw, 256 * 1024).use { input ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val n = input.read(buffer)
                                    if (n <= 0) break
                                    zos.write(buffer, 0, n)
                                }
                            }
                        }
                        zos.closeEntry()
                        packed++
                        onProgress?.invoke(packed, node.name)
                    }
                }

                for (node in sourceNodes) {
                    addNodeRecursive(node, node.name)
                }
            }
            outputZipFile
        }
    }

    internal fun decodeTextAutoUtf8OrGbk(bytes: ByteArray): String {
        val strictUtf8 = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, GBK_CHARSET)
        }
    }

    fun normalizeEntryPath(raw: String): String {
        val cleaned = raw.replace('\\', '/').trim('/')
        if (cleaned.isEmpty()) return ""
        val parts = ArrayDeque<String>()
        for (seg in cleaned.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun findEntry(zf: ZipFile, normalizedPath: String): ZipEntry? {
        zf.getEntry(normalizedPath)?.let { return it }
        val entries = zf.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (normalizeEntryPath(e.name) == normalizedPath) return e
        }
        return null
    }
}
