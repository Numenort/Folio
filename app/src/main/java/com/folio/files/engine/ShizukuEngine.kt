package com.folio.files.engine

import android.os.ParcelFileDescriptor
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import com.folio.files.shizuku.ShizukuFileEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * FileEngine backed by the Shizuku UserService Binder IPC.
 * Provides near-native POSIX speed for /Android/data and /Android/obb when Shizuku is active.
 */
class ShizukuEngine(
    private val controller: ShizukuController
) : FileEngine {

    fun isReady(): Boolean = controller.getService() != null

    override suspend fun listDirectory(path: String, showHidden: Boolean): DirectoryListing =
        withContext(Dispatchers.IO) {
            val normalized = PathRouter.normalize(path)
            val svc = controller.getService()
                ?: return@withContext DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.NEEDS_RESTRICTED_ACCESS,
                    backend = StorageBackend.SHIZUKU,
                    message = "Shizuku 服务未就绪"
                )
            try {
                // Fast pipe streaming avoids Binder 1MB TransactionTooLargeException on huge folders
                val pfd = runCatching { svc.openDirectoryStream(normalized, showHidden) }.getOrNull()
                val items = if (pfd != null) {
                    readEntriesFromPipe(pfd, normalized)
                } else {
                    svc.listDirectory(normalized, showHidden).orEmpty().map { it.toFileNode() }
                }
                DirectoryListing(
                    path = normalized,
                    items = items,
                    accessState = DirectoryAccessState.ACCESSIBLE,
                    backend = StorageBackend.SHIZUKU
                )
            } catch (e: Exception) {
                DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.ERROR,
                    backend = StorageBackend.SHIZUKU,
                    message = e.message ?: "Shizuku 读取失败"
                )
            }
        }

    override suspend fun stat(path: String): FileNode? = withContext(Dispatchers.IO) {
        val svc = controller.getService() ?: return@withContext null
        runCatching { svc.stat(PathRouter.normalize(path))?.toFileNode() }.getOrNull()
    }

    override suspend fun mkdirs(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            if (!svc.mkdirs(PathRouter.normalize(path))) throw IOException("创建目录失败")
        }
    }

    override suspend fun createFile(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            if (!svc.createFile(PathRouter.normalize(path))) throw IOException("创建文件失败")
        }
    }

    override suspend fun rename(path: String, newName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            val norm = PathRouter.normalize(path)
            val target = PathRouter.resolveChild(norm.substringBeforeLast('/'), newName.trim())
            if (!svc.rename(norm, target)) throw IOException("重命名失败")
            target
        }
    }

    override suspend fun delete(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            if (!svc.deleteRecursively(PathRouter.normalize(path))) throw IOException("删除失败")
        }
    }

    override suspend fun copy(
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            val normSrc = PathRouter.normalize(sourcePath)
            val srcStat = svc.stat(normSrc) ?: throw IOException("源文件不存在")
            val existing = svc.listDirectory(PathRouter.normalize(destDirPath), true)
                .orEmpty()
                .map { it.name }
                .toSet()
            val finalName = PathRouter.generateNonConflictingName(
                existing,
                targetName ?: srcStat.name,
                srcStat.isDirectory
            )
            val dst = PathRouter.resolveChild(destDirPath, finalName)
            if (!svc.copy(normSrc, dst, false)) throw IOException("复制失败")
            onProgress?.invoke(srcStat.size.coerceAtLeast(0L), finalName)
            dst
        }
    }

    override suspend fun move(
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            val normSrc = PathRouter.normalize(sourcePath)
            val srcStat = svc.stat(normSrc) ?: throw IOException("源文件不存在")
            val existing = svc.listDirectory(PathRouter.normalize(destDirPath), true)
                .orEmpty()
                .map { it.name }
                .toSet()
            val finalName = PathRouter.generateNonConflictingName(
                existing,
                targetName ?: srcStat.name,
                srcStat.isDirectory
            )
            val dst = PathRouter.resolveChild(destDirPath, finalName)
            if (!svc.move(normSrc, dst, false)) throw IOException("移动失败")
            onProgress?.invoke(srcStat.size.coerceAtLeast(0L), finalName)
            dst
        }
    }

    override suspend fun search(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int
    ): List<FileNode> = withContext(Dispatchers.IO) {
        val svc = controller.getService() ?: return@withContext emptyList()
        runCatching {
            svc.search(PathRouter.normalize(rootPath), query, showHidden, maxResults)
                .orEmpty()
                .map { it.toFileNode() }
        }.getOrDefault(emptyList())
    }

    override suspend fun readTextChunk(path: String, offset: Long, maxBytes: Int): Result<TextChunk> =
        withContext(Dispatchers.IO) {
            runCatching {
                val svc = requireService()
                val norm = PathRouter.normalize(path)
                val total = svc.stat(norm)?.size?.coerceAtLeast(0L) ?: 0L
                val bytes = svc.readBytes(norm, offset, maxBytes) ?: ByteArray(0)
                val nextOff = offset + bytes.size
                TextChunk(
                    text = String(bytes, StandardCharsets.UTF_8),
                    nextOffset = nextOff,
                    totalBytes = maxOf(total, nextOff),
                    hasMore = nextOff < total
                )
            }
        }

    override suspend fun openInputStream(path: String): Result<InputStream> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            val pfd = svc.openRead(PathRouter.normalize(path))
                ?: throw IOException("无法打开 Shizuku 文件流")
            ParcelFileDescriptor.AutoCloseInputStream(pfd)
        }
    }

    override suspend fun openOutputStream(path: String): Result<OutputStream> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = requireService()
            val pfd = svc.openWrite(PathRouter.normalize(path), true)
                ?: throw IOException("无法打开 Shizuku 写入流")
            ParcelFileDescriptor.AutoCloseOutputStream(pfd)
        }
    }

    override suspend fun calculateSize(path: String): Long = withContext(Dispatchers.IO) {
        val svc = controller.getService() ?: return@withContext 0L
        runCatching { svc.calculateSize(PathRouter.normalize(path)) }.getOrDefault(0L)
    }

    fun invalidateSizeCache(path: String? = null) {
        val svc = controller.getService() ?: return
        runCatching { svc.invalidateSizeCache(path) }
    }

    private suspend fun readEntriesFromPipe(
        pfd: ParcelFileDescriptor,
        parentPath: String
    ): List<FileNode> {
        val result = ArrayList<FileNode>(64)
        DataInputStream(
            BufferedInputStream(ParcelFileDescriptor.AutoCloseInputStream(pfd), 64 * 1024)
        ).use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val tag = input.read()
                if (tag <= 0) break
                val name = input.readUTF()
                val isDir = input.readBoolean()
                val size = input.readLong()
                val lastMod = input.readLong()
                val isSymlink = input.readBoolean()
                result.add(
                    FileNode(
                        path = PathRouter.resolveChild(parentPath, name),
                        name = name,
                        parentPath = parentPath,
                        isDirectory = isDir,
                        size = size,
                        lastModified = lastMod,
                        extension = PathRouter.extensionOf(name, isDir),
                        isHidden = name.startsWith("."),
                        isSymlink = isSymlink,
                        backend = StorageBackend.SHIZUKU
                    )
                )
            }
        }
        return result
    }

    override suspend fun computeChecksums(path: String): Result<ChecksumResult> = withContext(Dispatchers.IO) {
        runCatching {
            val md5 = MessageDigest.getInstance("MD5")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(128 * 1024)
            openInputStream(path).getOrThrow().use { input ->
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

    private fun requireService() =
        controller.getService() ?: throw IOException("Shizuku 服务未连接")

    private fun ShizukuFileEntry.toFileNode(): FileNode = FileNode(
        path = path,
        name = name,
        parentPath = parentPath,
        isDirectory = isDirectory,
        size = size,
        lastModified = lastModified,
        extension = PathRouter.extensionOf(name, isDirectory),
        isHidden = name.startsWith("."),
        isSymlink = isSymlink,
        childCount = childCount,
        backend = StorageBackend.SHIZUKU
    )
}
