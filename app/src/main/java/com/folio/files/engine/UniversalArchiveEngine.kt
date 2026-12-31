package com.folio.files.engine

import com.github.junrar.Archive
import com.github.junrar.exception.UnsupportedRarV5Exception
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import kotlin.coroutines.coroutineContext

enum class ArchiveFormat(val label: String) {
    ZIP("ZIP"),
    SEVEN_Z("7Z"),
    RAR("RAR"),
    RAR5("RAR5"),
    TAR("TAR"),
    TAR_GZ("TAR.GZ"),
    TAR_BZ2("TAR.BZ2"),
    TAR_XZ("TAR.XZ"),
    GZIP("GZ")
}

/**
 * Unified pure-JVM archive engine supporting ZIP (UTF-8/GBK), 7z (LZMA/LZMA2/Deflate/BZip2),
 * TAR / TAR.GZ / TGZ / TAR.BZ2 / TAR.XZ / GZ, and RAR (full RAR4 + RAR5 directory browsing).
 *
 * Maintains Folio's zero-disk-residue browsing guarantee:
 * - Browsing directories and previewing images/text decodes straight into RAM.
 * - Extraction enforces strict Zip-Slip canonical path validation on every format.
 */
object UniversalArchiveEngine {

    private val RAR5_MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

    fun isSupportedArchive(fileName: String): Boolean = detectFormat(fileName, null) != null

    fun stripArchiveExtension(fileName: String): String {
        val lower = fileName.lowercase()
        val suffixes = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".txz", ".zip", ".7z", ".rar", ".tar", ".gz")
        for (s in suffixes) {
            if (lower.endsWith(s) && fileName.length > s.length) {
                return fileName.substring(0, fileName.length - s.length)
            }
        }
        return fileName.substringBeforeLast('.').ifBlank { "extracted" }
    }

    fun detectFormat(fileName: String, file: File? = null): ArchiveFormat? {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> ArchiveFormat.TAR_GZ
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> ArchiveFormat.TAR_BZ2
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> ArchiveFormat.TAR_XZ
            lower.endsWith(".zip") -> ArchiveFormat.ZIP
            lower.endsWith(".7z") -> ArchiveFormat.SEVEN_Z
            lower.endsWith(".rar") -> {
                if (file != null && isRar5File(file)) ArchiveFormat.RAR5 else ArchiveFormat.RAR
            }
            lower.endsWith(".tar") -> ArchiveFormat.TAR
            lower.endsWith(".gz") -> ArchiveFormat.GZIP
            else -> null
        }
    }

    suspend fun indexArchive(file: File, password: String? = null): Result<ZipArchiveIndex> = withContext(Dispatchers.IO) {
        val fmt = detectFormat(file.name, file)
            ?: return@withContext Result.failure(IllegalArgumentException("不支持的压缩包格式: ${file.name}"))

        when (fmt) {
            ArchiveFormat.ZIP -> EncryptedZipCodec.indexZip(file)
                .recoverCatching { ZipArchiveEngine.indexArchive(file).getOrThrow().copy(formatLabel = "ZIP") }
            ArchiveFormat.SEVEN_Z -> index7z(file, password)
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ -> indexTar(file, fmt)
            ArchiveFormat.GZIP -> indexSingleGzip(file)
            ArchiveFormat.RAR -> indexRar4(file, password)
            ArchiveFormat.RAR5 -> indexRar5(file)
        }
    }

    fun listVirtualDirectory(index: ZipArchiveIndex, currentSubPath: String): List<ZipVirtualItem> {
        return ZipArchiveEngine.listVirtualDirectory(index, currentSubPath)
    }

    suspend fun readEntryBytesInMemory(
        file: File,
        charsetName: String,
        entryPath: String,
        maxBytes: Int = 12 * 1024 * 1024,
        password: String? = null
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val fmt = detectFormat(file.name, file)
            ?: return@withContext Result.failure(IllegalArgumentException("不支持的压缩包格式"))

        when (fmt) {
            ArchiveFormat.ZIP -> {
                if (!password.isNullOrEmpty() || isZipEncrypted(file)) {
                    EncryptedZipCodec.readEntryBytesInMemory(file, entryPath, password, charsetName, maxBytes)
                } else {
                    ZipArchiveEngine.readEntryBytesInMemory(file, charsetName, entryPath, maxBytes)
                }
            }
            ArchiveFormat.SEVEN_Z -> read7zEntryBytes(file, entryPath, maxBytes, password)
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ ->
                readTarEntryBytes(file, fmt, entryPath, maxBytes)
            ArchiveFormat.GZIP -> readSingleGzipBytes(file, maxBytes)
            ArchiveFormat.RAR -> readRar4EntryBytes(file, entryPath, maxBytes, password)
            ArchiveFormat.RAR5 -> readRar5StoredEntryBytes(file, entryPath, maxBytes)
        }
    }

    suspend fun readEntryTextInMemory(
        file: File,
        charsetName: String,
        entryPath: String,
        maxBytes: Int = 256 * 1024,
        password: String? = null
    ): Result<TextChunk> = withContext(Dispatchers.IO) {
        val fmt = detectFormat(file.name, file)
            ?: return@withContext Result.failure(IllegalArgumentException("不支持的压缩包格式"))
        if (fmt == ArchiveFormat.ZIP && password.isNullOrEmpty() && !isZipEncrypted(file)) {
            return@withContext ZipArchiveEngine.readEntryTextInMemory(file, charsetName, entryPath, maxBytes)
        }
        readEntryBytesInMemory(file, charsetName, entryPath, maxBytes, password).map { bytes ->
            TextChunk(
                text = ZipArchiveEngine.decodeTextAutoUtf8OrGbk(bytes),
                nextOffset = bytes.size.toLong(),
                totalBytes = bytes.size.toLong(),
                hasMore = bytes.size >= maxBytes
            )
        }
    }

    suspend fun extractSingleEntryEphemeral(
        file: File,
        charsetName: String,
        entryPath: String,
        ephemeralDir: File,
        password: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val fmt = detectFormat(file.name, file)
            ?: return@withContext Result.failure(IllegalArgumentException("不支持的压缩包格式"))
        if (fmt == ArchiveFormat.ZIP && password.isNullOrEmpty() && !isZipEncrypted(file)) {
            return@withContext ZipArchiveEngine.extractSingleEntryEphemeral(file, charsetName, entryPath, ephemeralDir)
        }
        runCatching {
            ephemeralDir.mkdirs()
            val norm = ZipArchiveEngine.normalizeEntryPath(entryPath)
            val safeName = "${norm.hashCode().toUInt()}_${norm.substringAfterLast('/')}"
            val outFile = File(ephemeralDir, safeName)
            val bytes = readEntryBytesInMemory(file, charsetName, entryPath, maxBytes = 64 * 1024 * 1024, password = password).getOrThrow()
            outFile.writeBytes(bytes)
            outFile
        }
    }

    suspend fun extractArchive(
        file: File,
        destDir: File,
        charsetName: String? = null,
        onlyEntryPrefixes: Set<String>? = null,
        password: String? = null,
        onProgress: ((extractedFiles: Int, currentName: String) -> Unit)? = null
    ): Result<Int> = withContext(Dispatchers.IO) {
        val fmt = detectFormat(file.name, file)
            ?: return@withContext Result.failure(IllegalArgumentException("不支持的压缩包格式: ${file.name}"))

        when (fmt) {
            ArchiveFormat.ZIP -> {
                if (!password.isNullOrEmpty() || isZipEncrypted(file)) {
                    EncryptedZipCodec.extractZip(file, destDir, password, charsetName, onlyEntryPrefixes, onProgress)
                } else {
                    ZipArchiveEngine.extractArchive(file, destDir, charsetName, onlyEntryPrefixes, onProgress)
                }
            }
            ArchiveFormat.SEVEN_Z -> extract7z(file, destDir, onlyEntryPrefixes, password, onProgress)
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ ->
                extractTar(file, fmt, destDir, onlyEntryPrefixes, onProgress)
            ArchiveFormat.GZIP -> extractSingleGzip(file, destDir, onProgress)
            ArchiveFormat.RAR -> extractRar4(file, destDir, onlyEntryPrefixes, password, onProgress)
            ArchiveFormat.RAR5 -> extractRar5Stored(file, destDir, onlyEntryPrefixes, onProgress)
        }
    }

    private fun isZipEncrypted(file: File): Boolean {
        return runCatching { EncryptedZipCodec.parseCentralDirectory(file).hasEncryptedEntries }.getOrDefault(false)
    }

    // --- 7Z (with full AES-256 password support) ---

    private fun openSevenZ(file: File, password: String?): SevenZFile {
        return try {
            val builder = SevenZFile.builder().setFile(file)
            if (!password.isNullOrEmpty()) {
                builder.setPassword(password.toCharArray())
            }
            builder.get()
        } catch (ex: PasswordRequiredException) {
            throw ArchivePasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
        } catch (ex: IOException) {
            val msg = ex.message.orEmpty().lowercase()
            if (msg.contains("password") || msg.contains("corrupted") || msg.contains("crc") || msg.contains("padding")) {
                throw ArchivePasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
            }
            throw ex
        }
    }

    private suspend fun index7z(file: File, password: String?): Result<ZipArchiveIndex> = runCatching {
        val items = ArrayList<ZipVirtualItem>(64)
        var totalBytes = 0L
        var fileCount = 0
        var anyEncrypted = !password.isNullOrEmpty()
        openSevenZ(file, password).use { sz ->
            for (entry in sz.entries) {
                coroutineContext.ensureActive()
                val norm = ZipArchiveEngine.normalizeEntryPath(entry.name.orEmpty())
                if (norm.isEmpty()) continue
                val isDir = entry.isDirectory
                val size = entry.size.coerceAtLeast(0L)
                if (!isDir) {
                    totalBytes += size
                    fileCount++
                }
                val entryEncrypted = entry.contentMethods?.any {
                    it.method?.name?.contains("AES", ignoreCase = true) == true
                } == true
                if (entryEncrypted) anyEncrypted = true
                val mtime = if (entry.hasLastModifiedDate) entry.lastModifiedDate.time else 0L
                items.add(
                    ZipVirtualItem(
                        entryPath = norm,
                        name = norm.substringAfterLast('/'),
                        isDirectory = isDir,
                        uncompressedSize = if (isDir) -1L else size,
                        compressedSize = 0L,
                        lastModified = mtime,
                        isEncrypted = entryEncrypted
                    )
                )
            }
        }
        ZipArchiveIndex(
            zipFilePath = file.absolutePath,
            charsetName = StandardCharsets.UTF_8.name(),
            allEntries = items,
            totalUncompressedBytes = totalBytes,
            totalFileCount = fileCount,
            formatLabel = if (anyEncrypted) "7Z (加密)" else ArchiveFormat.SEVEN_Z.label,
            isEncrypted = anyEncrypted
        )
    }

    private suspend fun read7zEntryBytes(
        file: File,
        entryPath: String,
        maxBytes: Int,
        password: String?
    ): Result<ByteArray> = runCatching {
        val targetNorm = ZipArchiveEngine.normalizeEntryPath(entryPath)
        try {
            openSevenZ(file, password).use { sz ->
                while (true) {
                    coroutineContext.ensureActive()
                    val entry = sz.nextEntry ?: break
                    if (entry.isDirectory) continue
                    if (ZipArchiveEngine.normalizeEntryPath(entry.name.orEmpty()) == targetNorm) {
                        val out = ByteArrayOutputStream(minOf(entry.size.coerceAtLeast(1024L), maxBytes.toLong()).toInt())
                        val buf = ByteArray(64 * 1024)
                        var rem = maxBytes
                        while (rem > 0) {
                            coroutineContext.ensureActive()
                            val n = sz.read(buf, 0, minOf(buf.size, rem))
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            rem -= n
                        }
                        return@runCatching out.toByteArray()
                    }
                }
                throw IOException("7z 压缩包中找不到条目: $entryPath")
            }
        } catch (ex: PasswordRequiredException) {
            throw ArchivePasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
        } catch (ex: IOException) {
            if (ex is ArchivePasswordRequiredException) throw ex
            val msg = ex.message.orEmpty().lowercase()
            if (msg.contains("password") || msg.contains("crc") || msg.contains("corrupted")) {
                throw ArchivePasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
            }
            throw ex
        }
    }

    private suspend fun extract7z(
        file: File,
        destDir: File,
        onlyPrefixes: Set<String>?,
        password: String?,
        onProgress: ((Int, String) -> Unit)?
    ): Result<Int> = runCatching {
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath
        var count = 0
        val buf = ByteArray(128 * 1024)
        try {
            openSevenZ(file, password).use { sz ->
                while (true) {
                    coroutineContext.ensureActive()
                    val entry = sz.nextEntry ?: break
                    val rawName = entry.name.orEmpty()
                    val target = resolveSafeExtractTarget(rawName, destDir, canonicalDest) ?: continue
                    val norm = ZipArchiveEngine.normalizeEntryPath(rawName)
                    if (!matchesPrefixes(norm, onlyPrefixes)) continue

                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        try {
                            BufferedOutputStream(FileOutputStream(target), 128 * 1024).use { out ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val n = sz.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                }
                            }
                        } catch (writeEx: Throwable) {
                            runCatching { target.delete() }
                            throw writeEx
                        }
                        if (entry.hasLastModifiedDate) {
                            runCatching { target.setLastModified(entry.lastModifiedDate.time) }
                        }
                        count++
                        onProgress?.invoke(count, target.name)
                    }
                }
            }
        } catch (ex: PasswordRequiredException) {
            throw ArchivePasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
        } catch (ex: IOException) {
            if (ex is ArchivePasswordRequiredException) throw ex
            val msg = ex.message.orEmpty().lowercase()
            if (msg.contains("password") || msg.contains("crc") || msg.contains("corrupted")) {
                throw ArchivePasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
            }
            throw ex
        }
        count
    }

    // --- TAR / TAR.GZ / TAR.BZ2 / TAR.XZ ---

    private fun openTarStream(file: File, fmt: ArchiveFormat): TarArchiveInputStream {
        val raw: InputStream = BufferedInputStream(FileInputStream(file), 128 * 1024)
        val decompressed: InputStream = when (fmt) {
            ArchiveFormat.TAR_GZ -> GzipCompressorInputStream(raw, true)
            ArchiveFormat.TAR_BZ2 -> BZip2CompressorInputStream(raw, true)
            ArchiveFormat.TAR_XZ -> XZCompressorInputStream(raw, true)
            else -> raw
        }
        return TarArchiveInputStream(decompressed, StandardCharsets.UTF_8.name())
    }

    private suspend fun indexTar(file: File, fmt: ArchiveFormat): Result<ZipArchiveIndex> = runCatching {
        val items = ArrayList<ZipVirtualItem>(64)
        var totalBytes = 0L
        var fileCount = 0
        openTarStream(file, fmt).use { tis ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = tis.nextEntry ?: break
                val norm = ZipArchiveEngine.normalizeEntryPath(entry.name.orEmpty())
                if (norm.isEmpty()) continue
                val isDir = entry.isDirectory
                val size = entry.size.coerceAtLeast(0L)
                if (!isDir) {
                    totalBytes += size
                    fileCount++
                }
                items.add(
                    ZipVirtualItem(
                        entryPath = norm,
                        name = norm.substringAfterLast('/'),
                        isDirectory = isDir,
                        uncompressedSize = if (isDir) -1L else size,
                        compressedSize = 0L,
                        lastModified = entry.lastModifiedDate?.time ?: 0L
                    )
                )
            }
        }
        ZipArchiveIndex(
            zipFilePath = file.absolutePath,
            charsetName = StandardCharsets.UTF_8.name(),
            allEntries = items,
            totalUncompressedBytes = totalBytes,
            totalFileCount = fileCount,
            formatLabel = fmt.label
        )
    }

    private suspend fun readTarEntryBytes(
        file: File,
        fmt: ArchiveFormat,
        entryPath: String,
        maxBytes: Int
    ): Result<ByteArray> = runCatching {
        val targetNorm = ZipArchiveEngine.normalizeEntryPath(entryPath)
        openTarStream(file, fmt).use { tis ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = tis.nextEntry ?: break
                if (entry.isDirectory) continue
                if (ZipArchiveEngine.normalizeEntryPath(entry.name.orEmpty()) == targetNorm) {
                    return@runCatching readLimitedBytes(tis, maxBytes)
                }
            }
            throw IOException("归档中找不到条目: $entryPath")
        }
    }

    private suspend fun extractTar(
        file: File,
        fmt: ArchiveFormat,
        destDir: File,
        onlyPrefixes: Set<String>?,
        onProgress: ((Int, String) -> Unit)?
    ): Result<Int> = runCatching {
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath
        var count = 0
        val buf = ByteArray(128 * 1024)
        openTarStream(file, fmt).use { tis ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = tis.nextEntry ?: break
                val rawName = entry.name.orEmpty()
                val target = resolveSafeExtractTarget(rawName, destDir, canonicalDest) ?: continue
                val norm = ZipArchiveEngine.normalizeEntryPath(rawName)
                if (!matchesPrefixes(norm, onlyPrefixes)) continue

                if (entry.isDirectory) {
                    target.mkdirs()
                } else if (entry.isFile) {
                    target.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(target), 128 * 1024).use { out ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = tis.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    entry.lastModifiedDate?.let { runCatching { target.setLastModified(it.time) } }
                    count++
                    onProgress?.invoke(count, target.name)
                }
            }
        }
        count
    }

    // --- Single .gz ---

    private fun indexSingleGzip(file: File): Result<ZipArchiveIndex> = runCatching {
        val innerName = stripArchiveExtension(file.name).ifBlank { "content" }
        val item = ZipVirtualItem(
            entryPath = innerName,
            name = innerName,
            isDirectory = false,
            uncompressedSize = file.length(),
            compressedSize = file.length(),
            lastModified = file.lastModified()
        )
        ZipArchiveIndex(
            zipFilePath = file.absolutePath,
            charsetName = StandardCharsets.UTF_8.name(),
            allEntries = listOf(item),
            totalUncompressedBytes = file.length(),
            totalFileCount = 1,
            formatLabel = ArchiveFormat.GZIP.label
        )
    }

    private suspend fun readSingleGzipBytes(file: File, maxBytes: Int): Result<ByteArray> = runCatching {
        GzipCompressorInputStream(BufferedInputStream(FileInputStream(file), 64 * 1024), true).use { gis ->
            readLimitedBytes(gis, maxBytes)
        }
    }

    private suspend fun extractSingleGzip(
        file: File,
        destDir: File,
        onProgress: ((Int, String) -> Unit)?
    ): Result<Int> = runCatching {
        destDir.mkdirs()
        val innerName = stripArchiveExtension(file.name).ifBlank { "content" }
        val target = resolveSafeExtractTarget(innerName, destDir, destDir.canonicalPath)
            ?: throw SecurityException("文件名不安全")
        val buf = ByteArray(128 * 1024)
        GzipCompressorInputStream(BufferedInputStream(FileInputStream(file), 128 * 1024), true).use { gis ->
            BufferedOutputStream(FileOutputStream(target), 128 * 1024).use { out ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = gis.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
        }
        onProgress?.invoke(1, target.name)
        1
    }

    // --- RAR4 (junrar with full password decryption) ---

    private fun openRar4(file: File, password: String?): Archive {
        return try {
            if (!password.isNullOrEmpty()) Archive(file, password) else Archive(file)
        } catch (ex: UnsupportedRarV5Exception) {
            throw ex
        } catch (ex: Throwable) {
            val msg = ex.message.orEmpty().lowercase()
            if (msg.contains("password") || msg.contains("encrypt") || msg.contains("crc") || msg.contains("bad")) {
                throw ArchivePasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
            }
            throw ex
        }
    }

    private suspend fun indexRar4(file: File, password: String?): Result<ZipArchiveIndex> = runCatching {
        val items = ArrayList<ZipVirtualItem>(64)
        var totalBytes = 0L
        var fileCount = 0
        var anyEncrypted = false
        try {
            openRar4(file, password).use { archive ->
                if (archive.isEncrypted || archive.isPasswordProtected) {
                    anyEncrypted = true
                }
                if (archive.mainHeader?.isEncrypted == true && password.isNullOrEmpty()) {
                    throw ArchivePasswordRequiredException(wrongPassword = false)
                }
                for (hdr in archive.fileHeaders) {
                    coroutineContext.ensureActive()
                    val rawName = hdr.fileName.orEmpty()
                    val norm = ZipArchiveEngine.normalizeEntryPath(rawName)
                    if (norm.isEmpty()) continue
                    val isDir = hdr.isDirectory
                    val size = hdr.fullUnpackSize.coerceAtLeast(0L)
                    if (hdr.isEncrypted) anyEncrypted = true
                    if (!isDir) {
                        totalBytes += size
                        fileCount++
                    }
                    items.add(
                        ZipVirtualItem(
                            entryPath = norm,
                            name = norm.substringAfterLast('/'),
                            isDirectory = isDir,
                            uncompressedSize = if (isDir) -1L else size,
                            compressedSize = hdr.fullPackSize.coerceAtLeast(0L),
                            lastModified = hdr.mTime?.time ?: 0L,
                            isEncrypted = hdr.isEncrypted
                        )
                    )
                }
            }
        } catch (_: UnsupportedRarV5Exception) {
            return indexRar5(file)
        }
        ZipArchiveIndex(
            zipFilePath = file.absolutePath,
            charsetName = StandardCharsets.UTF_8.name(),
            allEntries = items,
            totalUncompressedBytes = totalBytes,
            totalFileCount = fileCount,
            formatLabel = if (anyEncrypted) "RAR (加密)" else ArchiveFormat.RAR.label,
            isEncrypted = anyEncrypted
        )
    }

    private suspend fun readRar4EntryBytes(
        file: File,
        entryPath: String,
        maxBytes: Int,
        password: String?
    ): Result<ByteArray> = runCatching {
        val targetNorm = ZipArchiveEngine.normalizeEntryPath(entryPath)
        openRar4(file, password).use { archive ->
            val hdr = archive.fileHeaders.firstOrNull {
                !it.isDirectory && ZipArchiveEngine.normalizeEntryPath(it.fileName.orEmpty()) == targetNorm
            } ?: throw IOException("RAR 压缩包中找不到条目: $entryPath")
            if (hdr.isEncrypted && password.isNullOrEmpty()) {
                throw ArchivePasswordRequiredException(wrongPassword = false)
            }
            if (hdr.fullUnpackSize > maxBytes) throw IOException("条目过大，请先解压后再查看")
            val out = ByteArrayOutputStream(hdr.fullUnpackSize.coerceIn(1024L, maxBytes.toLong()).toInt())
            try {
                archive.extractFile(hdr, out)
            } catch (ex: Throwable) {
                if (hdr.isEncrypted || !password.isNullOrEmpty()) {
                    throw ArchivePasswordRequiredException(wrongPassword = true)
                }
                throw ex
            }
            out.toByteArray()
        }
    }

    private suspend fun extractRar4(
        file: File,
        destDir: File,
        onlyPrefixes: Set<String>?,
        password: String?,
        onProgress: ((Int, String) -> Unit)?
    ): Result<Int> = runCatching {
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath
        var count = 0
        openRar4(file, password).use { archive ->
            if (archive.mainHeader?.isEncrypted == true && password.isNullOrEmpty()) {
                throw ArchivePasswordRequiredException(wrongPassword = false)
            }
            val headers = archive.fileHeaders
            if (headers.any { it.isEncrypted && !it.isDirectory } && password.isNullOrEmpty()) {
                throw ArchivePasswordRequiredException(wrongPassword = false)
            }
            for (hdr in headers) {
                coroutineContext.ensureActive()
                val rawName = hdr.fileName.orEmpty()
                val target = resolveSafeExtractTarget(rawName, destDir, canonicalDest) ?: continue
                val norm = ZipArchiveEngine.normalizeEntryPath(rawName)
                if (!matchesPrefixes(norm, onlyPrefixes)) continue

                if (hdr.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    try {
                        BufferedOutputStream(FileOutputStream(target), 128 * 1024).use { out ->
                            archive.extractFile(hdr, out)
                        }
                    } catch (ex: Throwable) {
                        runCatching { target.delete() }
                        if (hdr.isEncrypted || !password.isNullOrEmpty()) {
                            throw ArchivePasswordRequiredException(wrongPassword = true)
                        }
                        throw ex
                    }
                    hdr.mTime?.let { runCatching { target.setLastModified(it.time) } }
                    count++
                    onProgress?.invoke(count, target.name)
                }
            }
        }
        count
    }

    // --- RAR5 Pure-Kotlin Header Parser (directory browsing + stored-entry preview/extract) ---

    private data class Rar5EntryMeta(
        val item: ZipVirtualItem,
        val dataOffset: Long,
        val dataSize: Long,
        val compressionMethod: Int
    )

    private fun isRar5File(file: File): Boolean {
        if (!file.exists() || file.length() < RAR5_MAGIC.size) return false
        return runCatching {
            val sig = ByteArray(RAR5_MAGIC.size)
            FileInputStream(file).use { it.read(sig) }
            sig.contentEquals(RAR5_MAGIC)
        }.getOrDefault(false)
    }

    private suspend fun parseRar5Entries(file: File): List<Rar5EntryMeta> {
        val list = ArrayList<Rar5EntryMeta>()
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < 16L) return emptyList()
            raf.seek(8L) // skip 8-byte RAR5 signature

            while (raf.filePointer + 7L <= fileLen) {
                coroutineContext.ensureActive()
                raf.skipBytes(4) // header CRC32
                val headerSize = readRar5Vint(raf) ?: break
                val headerBodyStart = raf.filePointer
                if (headerSize <= 0L || headerBodyStart + headerSize > fileLen) break

                val headerType = readRar5Vint(raf)?.toInt() ?: break
                val headerFlags = readRar5Vint(raf) ?: break
                val hasExtraArea = (headerFlags and 0x0001L) != 0L
                val hasDataArea = (headerFlags and 0x0002L) != 0L
                if (hasExtraArea) readRar5Vint(raf) // extraSize
                val dataSize = if (hasDataArea) (readRar5Vint(raf) ?: 0L) else 0L

                val dataStart = headerBodyStart + headerSize
                if (headerType == 2) { // File Header
                    val fileFlags = readRar5Vint(raf) ?: 0L
                    val isDir = (fileFlags and 0x0001L) != 0L
                    val hasUnixTime = (fileFlags and 0x0002L) != 0L
                    val hasCrc32 = (fileFlags and 0x0004L) != 0L
                    val unpackedSize = readRar5Vint(raf) ?: 0L
                    readRar5Vint(raf) // attributes
                    val mtimeMs = if (hasUnixTime) (readUInt32LE(raf) * 1000L) else 0L
                    if (hasCrc32) raf.skipBytes(4)
                    val compInfo = readRar5Vint(raf) ?: 0L
                    val compMethod = ((compInfo ushr 7) and 0x07L).toInt()
                    readRar5Vint(raf) // hostOS
                    val nameLen = (readRar5Vint(raf) ?: 0L).toInt().coerceIn(0, 4096)
                    val nameBytes = ByteArray(nameLen)
                    raf.readFully(nameBytes)
                    val rawName = String(nameBytes, StandardCharsets.UTF_8)
                    val norm = ZipArchiveEngine.normalizeEntryPath(rawName)
                    if (norm.isNotEmpty()) {
                        list.add(
                            Rar5EntryMeta(
                                item = ZipVirtualItem(
                                    entryPath = norm,
                                    name = norm.substringAfterLast('/'),
                                    isDirectory = isDir,
                                    uncompressedSize = if (isDir) -1L else unpackedSize,
                                    compressedSize = dataSize,
                                    lastModified = mtimeMs
                                ),
                                dataOffset = dataStart,
                                dataSize = dataSize,
                                compressionMethod = compMethod
                            )
                        )
                    }
                } else if (headerType == 5) { // End of Archive
                    break
                }

                val nextPos = dataStart + dataSize
                if (nextPos <= headerBodyStart || nextPos > fileLen) break
                raf.seek(nextPos)
            }
        }
        return list
    }

    private suspend fun indexRar5(file: File): Result<ZipArchiveIndex> = runCatching {
        val entries = parseRar5Entries(file)
        val items = entries.map { it.item }
        ZipArchiveIndex(
            zipFilePath = file.absolutePath,
            charsetName = StandardCharsets.UTF_8.name(),
            allEntries = items,
            totalUncompressedBytes = items.filterNot { it.isDirectory }.sumOf { it.uncompressedSize.coerceAtLeast(0L) },
            totalFileCount = items.count { !it.isDirectory },
            formatLabel = ArchiveFormat.RAR5.label
        )
    }

    private suspend fun readRar5StoredEntryBytes(file: File, entryPath: String, maxBytes: Int): Result<ByteArray> = runCatching {
        val targetNorm = ZipArchiveEngine.normalizeEntryPath(entryPath)
        val meta = parseRar5Entries(file).firstOrNull { !it.item.isDirectory && it.item.entryPath == targetNorm }
            ?: throw IOException("RAR5 压缩包中找不到条目")
        if (meta.compressionMethod != 0) {
            throw IOException("此 RAR5 条目使用了专有 RAR5 压缩算法，当前仅支持目录浏览与存储模式提取（RAR4 / 7z / ZIP / TAR.GZ 支持全量解压）")
        }
        val toRead = minOf(meta.dataSize, maxBytes.toLong()).toInt()
        val buf = ByteArray(toRead)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(meta.dataOffset)
            raf.readFully(buf)
        }
        buf
    }

    private suspend fun extractRar5Stored(
        file: File,
        destDir: File,
        onlyPrefixes: Set<String>?,
        onProgress: ((Int, String) -> Unit)?
    ): Result<Int> = runCatching {
        val entries = parseRar5Entries(file)
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath
        var count = 0
        val buf = ByteArray(128 * 1024)
        RandomAccessFile(file, "r").use { raf ->
            for (meta in entries) {
                coroutineContext.ensureActive()
                if (!matchesPrefixes(meta.item.entryPath, onlyPrefixes)) continue
                val target = resolveSafeExtractTarget(meta.item.entryPath, destDir, canonicalDest) ?: continue
                if (meta.item.isDirectory) {
                    target.mkdirs()
                } else {
                    if (meta.compressionMethod != 0) {
                        throw IOException("检测到 RAR5 专有压缩条目「${meta.item.name}」：当前支持免解压查看 RAR5 目录列表及解压 RAR4 / 7z / ZIP / TAR.GZ")
                    }
                    target.parentFile?.mkdirs()
                    raf.seek(meta.dataOffset)
                    BufferedOutputStream(FileOutputStream(target), 128 * 1024).use { out ->
                        var rem = meta.dataSize
                        while (rem > 0L) {
                            coroutineContext.ensureActive()
                            val n = raf.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            rem -= n
                        }
                    }
                    count++
                    onProgress?.invoke(count, target.name)
                }
            }
        }
        count
    }

    private fun readRar5Vint(raf: RandomAccessFile): Long? {
        var result = 0L
        var shift = 0
        for (i in 0 until 10) {
            val b = raf.read()
            if (b < 0) return null
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        return result
    }

    private fun readUInt32LE(raf: RandomAccessFile): Long {
        val b0 = raf.read().toLong() and 0xFFL
        val b1 = raf.read().toLong() and 0xFFL
        val b2 = raf.read().toLong() and 0xFFL
        val b3 = raf.read().toLong() and 0xFFL
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    // --- Shared Security & Stream Helpers ---

    private fun resolveSafeExtractTarget(rawEntryName: String, destDir: File, canonicalDest: String): File? {
        val unified = rawEntryName.replace('\\', '/')
        if (unified.startsWith("/") || unified.split('/').any { it == ".." }) {
            throw SecurityException("检测到不安全的压缩包路径: $rawEntryName")
        }
        val norm = ZipArchiveEngine.normalizeEntryPath(rawEntryName)
        if (norm.isEmpty()) return null
        val target = File(destDir, norm)
        val canonicalTarget = target.canonicalPath
        if (canonicalTarget != canonicalDest && !canonicalTarget.startsWith(canonicalDest + File.separator)) {
            throw SecurityException("检测到不安全的压缩包路径: $rawEntryName")
        }
        return target
    }

    private fun matchesPrefixes(normPath: String, onlyPrefixes: Set<String>?): Boolean {
        if (onlyPrefixes == null) return true
        return onlyPrefixes.any { p ->
            val np = ZipArchiveEngine.normalizeEntryPath(p)
            normPath == np || normPath.startsWith("$np/")
        }
    }

    private suspend fun readLimitedBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buf = ByteArray(64 * 1024)
        var rem = maxBytes
        while (rem > 0) {
            coroutineContext.ensureActive()
            val n = input.read(buf, 0, minOf(buf.size, rem))
            if (n <= 0) break
            out.write(buf, 0, n)
            rem -= n
        }
        return out.toByteArray()
    }
}
