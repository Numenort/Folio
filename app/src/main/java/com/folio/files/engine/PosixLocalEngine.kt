package com.folio.files.engine

import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * High-speed local POSIX/NIO engine for shared internal storage and directly writable SD cards.
 * Uses Files.newDirectoryStream + BasicFileAttributes to minimize stat syscalls,
 * FileChannel.transferTo for zero-copy file transfers, and atomic rename when on same mount point.
 */
class PosixLocalEngine(
    private val backendTag: StorageBackend = StorageBackend.LOCAL_POSIX
) : FileEngine {

    override suspend fun listDirectory(path: String, showHidden: Boolean): DirectoryListing =
        withContext(Dispatchers.IO) {
            val normalized = PathRouter.normalize(path)
            val dirPath = Paths.get(normalized)
            if (!Files.exists(dirPath)) {
                return@withContext DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.ERROR,
                    backend = backendTag,
                    message = "目录不存在"
                )
            }
            if (!Files.isReadable(dirPath)) {
                return@withContext DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.ERROR,
                    backend = backendTag,
                    message = "无权限读取该目录"
                )
            }

            val items = ArrayList<FileNode>(64)
            try {
                Files.newDirectoryStream(dirPath).use { stream ->
                    for (entry in stream) {
                        coroutineContext.ensureActive()
                        val name = entry.fileName?.toString() ?: continue
                        val hidden = name.startsWith(".")
                        if (!showHidden && hidden) continue
                        val node = pathToNode(entry, normalized, name, hidden)
                        if (node != null) items.add(node)
                    }
                }
                DirectoryListing(
                    path = normalized,
                    items = items,
                    accessState = DirectoryAccessState.ACCESSIBLE,
                    backend = backendTag
                )
            } catch (e: SecurityException) {
                DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.ERROR,
                    backend = backendTag,
                    message = e.message ?: "访问被拒绝"
                )
            } catch (e: IOException) {
                DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.ERROR,
                    backend = backendTag,
                    message = e.message ?: "读取目录失败"
                )
            }
        }

    override suspend fun stat(path: String): FileNode? = withContext(Dispatchers.IO) {
        val normalized = PathRouter.normalize(path)
        val p = Paths.get(normalized)
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return@withContext null
        val name = p.fileName?.toString() ?: normalized
        val parent = p.parent?.toString().orEmpty()
        pathToNode(p, parent, name, name.startsWith("."))
    }

    override suspend fun mkdirs(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Files.createDirectories(Paths.get(PathRouter.normalize(path)))
            Unit
        }
    }

    override suspend fun createFile(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val target = Paths.get(PathRouter.normalize(path))
            target.parent?.let { Files.createDirectories(it) }
            Files.createFile(target)
            Unit
        }
    }

    override suspend fun rename(path: String, newName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val src = Paths.get(PathRouter.normalize(path))
            val dst = src.resolveSibling(newName.trim())
            if (Files.exists(dst, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("目标名称已存在")
            }
            Files.move(src, dst)
            dst.toString()
        }
    }

    override suspend fun delete(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = Paths.get(PathRouter.normalize(path))
            if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return@runCatching
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                Files.deleteIfExists(root)
            } else {
                Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        Files.deleteIfExists(file)
                        return FileVisitResult.CONTINUE
                    }

                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                        Files.deleteIfExists(dir)
                        return FileVisitResult.CONTINUE
                    }
                })
            }
        }
    }

    override suspend fun copy(
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val src = Paths.get(PathRouter.normalize(sourcePath))
            val destDir = Paths.get(PathRouter.normalize(destDirPath))
            Files.createDirectories(destDir)
            val isDir = Files.isDirectory(src)
            val finalName = resolveUniqueName(destDir, targetName ?: src.fileName.toString(), isDir)
            val dst = destDir.resolve(finalName)

            if (!isDir) {
                copyFileZeroCopy(src, dst, onProgress)
            } else {
                if (dst.normalize().startsWith(src.normalize())) {
                    throw IOException("不能将文件夹复制到其自身子目录中")
                }
                Files.walkFileTree(src, object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val rel = src.relativize(dir)
                        Files.createDirectories(dst.resolve(rel))
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val rel = src.relativize(file)
                        copyFileZeroCopyBlocking(file, dst.resolve(rel), onProgress)
                        return FileVisitResult.CONTINUE
                    }
                })
            }
            dst.toString()
        }
    }

    override suspend fun move(
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val src = Paths.get(PathRouter.normalize(sourcePath))
            val destDir = Paths.get(PathRouter.normalize(destDirPath))
            Files.createDirectories(destDir)
            val isDir = Files.isDirectory(src)
            val finalName = resolveUniqueName(destDir, targetName ?: src.fileName.toString(), isDir)
            val dst = destDir.resolve(finalName)

            if (isDir && dst.normalize().startsWith(src.normalize())) {
                throw IOException("不能将文件夹移动到其自身子目录中")
            }

            try {
                // Fast path: atomic instant rename on the same filesystem mount
                Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE)
                val size = if (!isDir && Files.exists(dst)) Files.size(dst) else 0L
                onProgress?.invoke(size, finalName)
                dst.toString()
            } catch (_: IOException) {
                // Fallback for cross-volume move: copy + delete
                val copied = copy(sourcePath, destDirPath, finalName, onProgress).getOrThrow()
                delete(sourcePath).getOrThrow()
                copied
            }
        }
    }

    override suspend fun search(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int
    ): List<FileNode> = withContext(Dispatchers.IO) {
        val normalized = PathRouter.normalize(rootPath)
        val root = Paths.get(normalized)
        if (!Files.exists(root) || !Files.isDirectory(root)) return@withContext emptyList()
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return@withContext emptyList()

        val results = ArrayList<FileNode>(minOf(maxResults, 64))
        try {
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (results.size >= maxResults) return FileVisitResult.TERMINATE
                    if (dir == root) return FileVisitResult.CONTINUE
                    val name = dir.fileName?.toString() ?: return FileVisitResult.CONTINUE
                    val hidden = name.startsWith(".")
                    if (!showHidden && hidden) return FileVisitResult.SKIP_SUBTREE
                    if (name.lowercase().contains(needle)) {
                        results.add(
                            FileNode(
                                path = dir.toString(),
                                name = name,
                                parentPath = dir.parent?.toString().orEmpty(),
                                isDirectory = true,
                                size = -1L,
                                lastModified = attrs.lastModifiedTime().toMillis(),
                                extension = "",
                                isHidden = hidden,
                                isSymlink = attrs.isSymbolicLink,
                                backend = backendTag
                            )
                        )
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (results.size >= maxResults) return FileVisitResult.TERMINATE
                    val name = file.fileName?.toString() ?: return FileVisitResult.CONTINUE
                    val hidden = name.startsWith(".")
                    if (!showHidden && hidden) return FileVisitResult.CONTINUE
                    if (name.lowercase().contains(needle)) {
                        results.add(
                            FileNode(
                                path = file.toString(),
                                name = name,
                                parentPath = file.parent?.toString().orEmpty(),
                                isDirectory = false,
                                size = attrs.size(),
                                lastModified = attrs.lastModifiedTime().toMillis(),
                                extension = PathRouter.extensionOf(name, false),
                                isHidden = hidden,
                                isSymlink = attrs.isSymbolicLink,
                                backend = backendTag
                            )
                        )
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (_: Exception) {
            // Return partial matches on cancellation or IO issue
        }
        results
    }

    override suspend fun readTextChunk(path: String, offset: Long, maxBytes: Int): Result<TextChunk> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(PathRouter.normalize(path))
                RandomAccessFile(file, "r").use { raf ->
                    val total = raf.length()
                    val safeOffset = offset.coerceIn(0L, total)
                    raf.seek(safeOffset)
                    val toRead = minOf(maxBytes.toLong(), total - safeOffset).toInt()
                    val buf = ByteArray(toRead)
                    var readTotal = 0
                    while (readTotal < toRead) {
                        val n = raf.read(buf, readTotal, toRead - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    val actualEnd = safeOffset + readTotal
                    TextChunk(
                        text = String(buf, 0, readTotal, StandardCharsets.UTF_8),
                        nextOffset = actualEnd,
                        totalBytes = total,
                        hasMore = actualEnd < total
                    )
                }
            }
        }

    override suspend fun openInputStream(path: String): Result<InputStream> = withContext(Dispatchers.IO) {
        runCatching { FileInputStream(File(PathRouter.normalize(path))) }
    }

    override suspend fun openOutputStream(path: String): Result<OutputStream> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(PathRouter.normalize(path))
            file.parentFile?.mkdirs()
            FileOutputStream(file)
        }
    }

    override suspend fun calculateSize(path: String): Long = withContext(Dispatchers.IO) {
        val root = Paths.get(PathRouter.normalize(path))
        if (!Files.exists(root)) return@withContext 0L
        if (!Files.isDirectory(root)) return@withContext Files.size(root)
        var total = 0L
        try {
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (_: Exception) {
            // Keep partial total
        }
        total
    }

    override suspend fun computeChecksums(path: String): Result<ChecksumResult> = withContext(Dispatchers.IO) {
        runCatching {
            val md5 = MessageDigest.getInstance("MD5")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(128 * 1024)
            FileInputStream(File(PathRouter.normalize(path))).use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n <= 0) break
                    md5.update(buffer, 0, n)
                    sha256.update(buffer, 0, n)
                }
            }
            ChecksumResult(
                md5 = md5.digest().joinToString("") { "%02x".format(it) },
                sha256 = sha256.digest().joinToString("") { "%02x".format(it) }
            )
        }
    }

    fun isDirectlyReadable(path: String): Boolean {
        val p = Paths.get(PathRouter.normalize(path))
        if (!Files.exists(p) || !Files.isDirectory(p) || !Files.isReadable(p)) return false
        return try {
            Files.newDirectoryStream(p).use { true }
        } catch (_: Exception) {
            false
        }
    }

    fun isDirectlyWritable(path: String): Boolean {
        val dir = File(PathRouter.normalize(path))
        return dir.exists() && dir.canWrite()
    }

    private fun pathToNode(entry: Path, parentPath: String, name: String, isHidden: Boolean): FileNode? {
        return try {
            val attrs = Files.readAttributes(
                entry,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS
            )
            val isSymlink = attrs.isSymbolicLink
            val isDir = if (isSymlink) Files.isDirectory(entry) else attrs.isDirectory
            FileNode(
                path = entry.toString(),
                name = name,
                parentPath = parentPath,
                isDirectory = isDir,
                size = if (isDir) -1L else attrs.size(),
                lastModified = attrs.lastModifiedTime().toMillis(),
                extension = PathRouter.extensionOf(name, isDir),
                isHidden = isHidden,
                isSymlink = isSymlink,
                backend = backendTag
            )
        } catch (_: Exception) {
            // Android 13-15 FUSE can reject lstat/readAttributes on /Android/data and /Android/obb.
            // Preserve the directory entry instead of silently hiding it from /Android listings.
            val fullPath = PathRouter.normalize(entry.toString())
            if (parentPath.endsWith("/Android") && (name == "data" || name == "obb")) {
                FileNode(
                    path = fullPath,
                    name = name,
                    parentPath = parentPath,
                    isDirectory = true,
                    size = -1L,
                    lastModified = 0L,
                    extension = "",
                    isHidden = isHidden,
                    isSymlink = false,
                    backend = backendTag
                )
            } else {
                null
            }
        }
    }

    private suspend fun copyFileZeroCopy(
        src: Path,
        dst: Path,
        onProgress: TransferProgressCallback?
    ) {
        coroutineContext.ensureActive()
        copyFileZeroCopyBlocking(src, dst, onProgress)
    }

    private fun copyFileZeroCopyBlocking(
        src: Path,
        dst: Path,
        onProgress: TransferProgressCallback?
    ) {
        val fileName = src.fileName?.toString().orEmpty()
        FileInputStream(src.toFile()).channel.use { inChannel ->
            FileOutputStream(dst.toFile()).channel.use { outChannel ->
                val size = inChannel.size()
                var position = 0L
                val chunkSize = 2L * 1024L * 1024L
                while (position < size) {
                    val transferred = inChannel.transferTo(position, minOf(chunkSize, size - position), outChannel)
                    if (transferred <= 0L) break
                    position += transferred
                    onProgress?.invoke(transferred, fileName)
                }
                if (size == 0L) {
                    onProgress?.invoke(0L, fileName)
                }
            }
        }
    }

    private fun resolveUniqueName(destDir: Path, desiredName: String, isDirectory: Boolean): String {
        if (!Files.exists(destDir.resolve(desiredName), LinkOption.NOFOLLOW_LINKS)) {
            return desiredName
        }
        val existing = HashSet<String>()
        try {
            Files.newDirectoryStream(destDir).use { stream ->
                for (child in stream) {
                    child.fileName?.toString()?.let { existing.add(it) }
                }
            }
        } catch (_: Exception) {
            // Fall through with empty set
        }
        return PathRouter.generateNonConflictingName(existing, desiredName, isDirectory)
    }
}
