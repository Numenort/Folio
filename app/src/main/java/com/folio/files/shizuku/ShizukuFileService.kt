package com.folio.files.shizuku

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import kotlin.system.exitProcess

/**
 * Shizuku UserService running in a privileged shell (UID 2000) process.
 * Executes direct Java NIO file operations with zero shell-fork overhead.
 */
@Keep
class ShizukuFileService : IShizukuFileService.Stub {

    @Keep
    constructor() : super()

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun destroy() {
        exitProcess(0)
    }

    override fun exit() {
        destroy()
    }

    override fun ping(): Boolean = true

    override fun listDirectory(path: String, showHidden: Boolean): List<ShizukuFileEntry> {
        val dirPath = Paths.get(path)
        if (!Files.exists(dirPath) || !Files.isDirectory(dirPath)) return emptyList()
        val result = ArrayList<ShizukuFileEntry>(64)
        Files.newDirectoryStream(dirPath).use { stream ->
            for (child in stream) {
                val name = child.fileName?.toString() ?: continue
                if (!showHidden && name.startsWith(".")) continue
                try {
                    val attrs = Files.readAttributes(
                        child,
                        BasicFileAttributes::class.java,
                        LinkOption.NOFOLLOW_LINKS
                    )
                    val isSymlink = attrs.isSymbolicLink
                    val isDir = if (isSymlink) Files.isDirectory(child) else attrs.isDirectory
                    result.add(
                        ShizukuFileEntry(
                            path = child.toString(),
                            name = name,
                            parentPath = path,
                            isDirectory = isDir,
                            size = if (isDir) -1L else attrs.size(),
                            lastModified = attrs.lastModifiedTime().toMillis(),
                            isSymlink = isSymlink,
                            childCount = -1
                        )
                    )
                } catch (_: Exception) {
                    // Skip unreadable entries gracefully
                }
            }
        }
        return result
    }

    override fun stat(path: String): ShizukuFileEntry? {
        val target = Paths.get(path)
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return null
        return try {
            val attrs = Files.readAttributes(
                target,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS
            )
            val isSymlink = attrs.isSymbolicLink
            val isDir = if (isSymlink) Files.isDirectory(target) else attrs.isDirectory
            ShizukuFileEntry(
                path = target.toString(),
                name = target.fileName?.toString() ?: path,
                parentPath = target.parent?.toString().orEmpty(),
                isDirectory = isDir,
                size = if (isDir) -1L else attrs.size(),
                lastModified = attrs.lastModifiedTime().toMillis(),
                isSymlink = isSymlink,
                childCount = -1
            )
        } catch (_: Exception) {
            null
        }
    }

    override fun mkdirs(path: String): Boolean {
        return try {
            Files.createDirectories(Paths.get(path))
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun createFile(path: String): Boolean {
        return try {
            val p = Paths.get(path)
            p.parent?.let { Files.createDirectories(it) }
            Files.createFile(p)
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun rename(fromPath: String, toPath: String): Boolean {
        return try {
            Files.move(Paths.get(fromPath), Paths.get(toPath))
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun deleteRecursively(path: String): Boolean {
        val root = Paths.get(path)
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return true
        return try {
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                Files.deleteIfExists(root)
            } else {
                Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        Files.deleteIfExists(file)
                        return FileVisitResult.CONTINUE
                    }

                    override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                        Files.deleteIfExists(dir)
                        return FileVisitResult.CONTINUE
                    }
                })
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    override fun copy(fromPath: String, toPath: String, overwrite: Boolean): Boolean {
        val src = Paths.get(fromPath)
        val dst = Paths.get(toPath)
        return try {
            if (!Files.isDirectory(src)) {
                dst.parent?.let { Files.createDirectories(it) }
                if (overwrite) {
                    Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING)
                } else {
                    Files.copy(src, dst)
                }
            } else {
                Files.walkFileTree(src, object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val rel = src.relativize(dir)
                        Files.createDirectories(dst.resolve(rel))
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val rel = src.relativize(file)
                        val targetFile = dst.resolve(rel)
                        if (overwrite) {
                            Files.copy(file, targetFile, StandardCopyOption.REPLACE_EXISTING)
                        } else {
                            Files.copy(file, targetFile)
                        }
                        return FileVisitResult.CONTINUE
                    }
                })
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun move(fromPath: String, toPath: String, overwrite: Boolean): Boolean {
        return try {
            val src = Paths.get(fromPath)
            val dst = Paths.get(toPath)
            dst.parent?.let { Files.createDirectories(it) }
            if (overwrite) {
                Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING)
            } else {
                Files.move(src, dst)
            }
            true
        } catch (_: Exception) {
            // Cross-device move fallback: copy then delete
            if (copy(fromPath, toPath, overwrite)) {
                deleteRecursively(fromPath)
            } else {
                false
            }
        }
    }

    override fun readBytes(path: String, offset: Long, length: Int): ByteArray {
        val safeLen = length.coerceIn(0, 512 * 1024)
        return try {
            RandomAccessFile(File(path), "r").use { raf ->
                if (offset >= raf.length()) return ByteArray(0)
                raf.seek(offset.coerceAtLeast(0L))
                val buffer = ByteArray(safeLen)
                val read = raf.read(buffer)
                if (read <= 0) ByteArray(0)
                else if (read == safeLen) buffer
                else buffer.copyOf(read)
            }
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    override fun openRead(path: String): ParcelFileDescriptor? {
        return try {
            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (_: Exception) {
            null
        }
    }

    override fun openWrite(path: String, truncate: Boolean): ParcelFileDescriptor? {
        return try {
            val file = File(path)
            file.parentFile?.mkdirs()
            val mode = ParcelFileDescriptor.MODE_WRITE_ONLY or
                ParcelFileDescriptor.MODE_CREATE or
                if (truncate) ParcelFileDescriptor.MODE_TRUNCATE else 0
            ParcelFileDescriptor.open(file, mode)
        } catch (_: Exception) {
            null
        }
    }

    override fun calculateSize(path: String): Long {
        val root = Paths.get(path)
        if (!Files.exists(root)) return 0L
        if (!Files.isDirectory(root)) return Files.size(root)
        var total = 0L
        try {
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (_: Exception) {
            // Return partial accumulated size
        }
        return total
    }

    override fun search(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int
    ): List<ShizukuFileEntry> {
        val root = Paths.get(rootPath)
        if (!Files.exists(root) || !Files.isDirectory(root)) return emptyList()
        val needle = query.lowercase()
        val cap = maxResults.coerceIn(1, 500)
        val results = ArrayList<ShizukuFileEntry>(minOf(cap, 64))
        try {
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (results.size >= cap) return FileVisitResult.TERMINATE
                    if (dir == root) return FileVisitResult.CONTINUE
                    val name = dir.fileName?.toString() ?: return FileVisitResult.CONTINUE
                    if (!showHidden && name.startsWith(".")) return FileVisitResult.SKIP_SUBTREE
                    if (name.lowercase().contains(needle)) {
                        results.add(
                            ShizukuFileEntry(
                                path = dir.toString(),
                                name = name,
                                parentPath = dir.parent?.toString().orEmpty(),
                                isDirectory = true,
                                size = -1L,
                                lastModified = attrs.lastModifiedTime().toMillis(),
                                isSymlink = attrs.isSymbolicLink,
                                childCount = -1
                            )
                        )
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (results.size >= cap) return FileVisitResult.TERMINATE
                    val name = file.fileName?.toString() ?: return FileVisitResult.CONTINUE
                    if (!showHidden && name.startsWith(".")) return FileVisitResult.CONTINUE
                    if (name.lowercase().contains(needle)) {
                        results.add(
                            ShizukuFileEntry(
                                path = file.toString(),
                                name = name,
                                parentPath = file.parent?.toString().orEmpty(),
                                isDirectory = false,
                                size = attrs.size(),
                                lastModified = attrs.lastModifiedTime().toMillis(),
                                isSymlink = attrs.isSymbolicLink,
                                childCount = -1
                            )
                        )
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (_: Exception) {
            // Return whatever was collected before error
        }
        return results
    }
}
