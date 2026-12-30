package com.folio.files.engine

import androidx.compose.runtime.Immutable
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import com.folio.files.util.SimpleJson
import com.folio.files.util.SimpleJson.bool
import com.folio.files.util.SimpleJson.longVal
import com.folio.files.util.SimpleJson.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

@Immutable
data class TrashedItem(
    val id: String,
    val originalPath: String,
    val originalName: String,
    val trashPath: String,
    val volumeRoot: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAtMs: Long,
    val extension: String = PathRouter.extensionOf(originalName, isDirectory),
    val category: FileCategory = FileCategory.from(extension, isDirectory)
) {
    val originalParentPath: String
        get() = originalPath.substringBeforeLast('/', volumeRoot)

    fun remainingDays(nowMs: Long = System.currentTimeMillis(), retentionDays: Int = TrashManager.DEFAULT_RETENTION_DAYS): Int {
        val elapsedDays = ((nowMs - deletedAtMs).coerceAtLeast(0L) / 86_400_000L).toInt()
        return (retentionDays - elapsedDays).coerceAtLeast(0)
    }

    fun toPreviewNode(): FileNode = FileNode(
        path = trashPath,
        name = originalName,
        parentPath = File(trashPath).parent.orEmpty(),
        isDirectory = isDirectory,
        size = sizeBytes,
        lastModified = deletedAtMs,
        extension = extension,
        isHidden = false,
        backend = StorageBackend.LOCAL_POSIX
    )
}

@Immutable
data class TrashSummary(
    val itemCount: Int = 0,
    val totalBytes: Long = 0L
)

data class TrashMoveResult(
    val trashedCount: Int,
    val failedCount: Int,
    val errorMessage: String? = null
)

data class TrashRestoreResult(
    val restoredCount: Int,
    val failedCount: Int,
    val errorMessage: String? = null
)

/**
 * Local Recycle Bin stored per volume inside `<volumeRoot>/.FolioTrash/`.
 *
 * Key design choices:
 * - Same-volume atomic rename (`Files.move` / `File.renameTo`): trashing a 4 GB video takes < 2 ms!
 * - Creates `.nomedia` inside `.FolioTrash` so deleted photos/videos do not reappear in system Gallery.
 * - Tracks original paths in a lightweight `index.json` (zero extra deps) and auto-purges items > 30 days.
 */
object TrashManager {

    const val TRASH_DIR_NAME = ".FolioTrash"
    const val DEFAULT_RETENTION_DAYS = 30
    private const val ITEMS_SUBDIR = "items"
    private const val INDEX_FILE = "index.json"

    private val indexMutex = Mutex()

    fun isInsideTrash(path: String): Boolean {
        val norm = PathRouter.normalize(path)
        return norm.contains("/$TRASH_DIR_NAME/") || norm.endsWith("/$TRASH_DIR_NAME")
    }

    fun canMoveToTrash(node: FileNode, allowedRoots: List<String>): Boolean {
        if (isInsideTrash(node.path)) return false
        if (node.backend != StorageBackend.LOCAL_POSIX && node.backend != StorageBackend.SD_CARD) {
            return false
        }
        if (PathRouter.isRestrictedAndroidPath(node.path, allowedRoots)) {
            return false
        }
        val root = findOwningVolumeRoot(node.path, allowedRoots) ?: return false
        if (PathRouter.normalize(node.path) == root) return false
        val file = File(node.path)
        return file.exists()
    }

    fun findOwningVolumeRoot(path: String, allowedRoots: List<String>): String? {
        val norm = PathRouter.normalize(path)
        val canonicalPath = runCatching { PathRouter.normalize(File(norm).canonicalPath) }.getOrDefault(norm)
        val candidates = allowedRoots.flatMap { raw ->
            val n = PathRouter.normalize(raw)
            val c = runCatching { PathRouter.normalize(File(n).canonicalPath) }.getOrDefault(n)
            if (c == n) listOf(n) else listOf(n, c)
        }.distinct().sortedByDescending { it.length }

        return candidates.firstOrNull { root ->
            norm == root || norm.startsWith("$root/") ||
                canonicalPath == root || canonicalPath.startsWith("$root/")
        }
    }

    suspend fun moveToTrash(
        nodes: List<FileNode>,
        allowedRoots: List<String>,
        nowMs: Long = System.currentTimeMillis()
    ): TrashMoveResult = withContext(Dispatchers.IO) {
        var trashed = 0
        var failed = 0
        var lastErr: String? = null

        val addedByVolume = LinkedHashMap<String, MutableList<TrashedItem>>()

        for (node in nodes) {
            currentCoroutineContext().ensureActive()
            val volumeRoot = findOwningVolumeRoot(node.path, allowedRoots)
            if (volumeRoot == null || !canMoveToTrash(node, allowedRoots)) {
                failed++
                lastErr = "「${node.name}」所在目录不支持回收站"
                continue
            }

            val srcFile = File(node.path)
            if (!srcFile.exists()) {
                failed++
                lastErr = "找不到文件 ${node.name}"
                continue
            }

            val trashRoot = ensureTrashDir(volumeRoot)
            val itemsDir = File(trashRoot, ITEMS_SUBDIR).apply { mkdirs() }
            val id = UUID.randomUUID().toString()
            val safeName = sanitizeTrashFileName(node.name)
            val dstFile = File(itemsDir, "${id}_$safeName")

            val sizeBytes = if (srcFile.isDirectory) computeDirSizeFast(srcFile) else srcFile.length().coerceAtLeast(0L)

            val moved = runCatching {
                moveAtomicOrCopy(srcFile, dstFile)
            }.onFailure { err ->
                lastErr = err.message ?: "移入回收站失败"
            }.isSuccess

            if (moved) {
                trashed++
                addedByVolume.getOrPut(volumeRoot) { ArrayList() }.add(
                    TrashedItem(
                        id = id,
                        originalPath = PathRouter.normalize(node.path),
                        originalName = node.name,
                        trashPath = dstFile.absolutePath,
                        volumeRoot = volumeRoot,
                        isDirectory = node.isDirectory,
                        sizeBytes = sizeBytes,
                        deletedAtMs = nowMs
                    )
                )
            } else {
                failed++
            }
        }

        if (addedByVolume.isNotEmpty()) {
            indexMutex.withLock {
                for ((volRoot, newEntries) in addedByVolume) {
                    val existing = readIndex(volRoot).toMutableList()
                    existing.addAll(newEntries)
                    writeIndex(volRoot, existing)
                }
            }
        }

        TrashMoveResult(trashed, failed, lastErr)
    }

    suspend fun listTrashedItems(
        allowedRoots: List<String>,
        nowMs: Long = System.currentTimeMillis(),
        retentionDays: Int = DEFAULT_RETENTION_DAYS
    ): List<TrashedItem> = withContext(Dispatchers.IO) {
        val expiryThresholdMs = nowMs - retentionDays.toLong() * 86_400_000L
        val allValid = ArrayList<TrashedItem>()

        indexMutex.withLock {
            for (rawRoot in allowedRoots.distinct()) {
                val volRoot = PathRouter.normalize(rawRoot)
                val trashDir = File(volRoot, TRASH_DIR_NAME)
                if (!trashDir.exists()) continue

                val entries = readIndex(volRoot)
                if (entries.isEmpty()) continue

                var dirty = false
                val kept = ArrayList<TrashedItem>(entries.size)
                for (item in entries) {
                    val f = File(item.trashPath)
                    if (!f.exists()) {
                        dirty = true
                        continue
                    }
                    if (item.deletedAtMs < expiryThresholdMs) {
                        runCatching { f.deleteRecursively() }
                        dirty = true
                        continue
                    }
                    kept.add(item)
                    allValid.add(item)
                }
                if (dirty) {
                    writeIndex(volRoot, kept)
                }
            }
        }

        allValid.sortedByDescending { it.deletedAtMs }
    }

    suspend fun getTrashSummary(allowedRoots: List<String>): TrashSummary {
        val items = listTrashedItems(allowedRoots)
        return TrashSummary(
            itemCount = items.size,
            totalBytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        )
    }

    suspend fun restoreItems(items: List<TrashedItem>): TrashRestoreResult = withContext(Dispatchers.IO) {
        var restored = 0
        var failed = 0
        var lastErr: String? = null
        val restoredIdsByVol = HashMap<String, MutableSet<String>>()

        for (item in items) {
            currentCoroutineContext().ensureActive()
            val src = File(item.trashPath)
            if (!src.exists()) {
                // Already gone from disk; remove stale entry
                restoredIdsByVol.getOrPut(item.volumeRoot) { HashSet() }.add(item.id)
                failed++
                lastErr = "回收站中的「${item.originalName}」文件已不存在"
                continue
            }

            val targetParent = File(item.originalParentPath)
            val ok = runCatching {
                if (!targetParent.exists()) {
                    targetParent.mkdirs()
                }
                val existingNames = targetParent.list()?.toSet().orEmpty()
                val finalName = if (item.originalName in existingNames) {
                    PathRouter.generateNonConflictingName(existingNames, item.originalName, item.isDirectory)
                } else {
                    item.originalName
                }
                val dest = File(targetParent, finalName)
                moveAtomicOrCopy(src, dest)
            }.onFailure { err ->
                lastErr = err.message ?: "恢复失败"
            }.isSuccess

            if (ok) {
                restored++
                restoredIdsByVol.getOrPut(item.volumeRoot) { HashSet() }.add(item.id)
            } else {
                failed++
            }
        }

        if (restoredIdsByVol.isNotEmpty()) {
            indexMutex.withLock {
                for ((volRoot, ids) in restoredIdsByVol) {
                    val remaining = readIndex(volRoot).filterNot { it.id in ids }
                    writeIndex(volRoot, remaining)
                }
            }
        }

        TrashRestoreResult(restored, failed, lastErr)
    }

    suspend fun permanentlyDelete(items: List<TrashedItem>): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        val removedIdsByVol = HashMap<String, MutableSet<String>>()

        for (item in items) {
            currentCoroutineContext().ensureActive()
            val file = File(item.trashPath)
            val removed = !file.exists() || runCatching { file.deleteRecursively() }.getOrDefault(false)
            if (removed) {
                deleted++
                removedIdsByVol.getOrPut(item.volumeRoot) { HashSet() }.add(item.id)
            }
        }

        if (removedIdsByVol.isNotEmpty()) {
            indexMutex.withLock {
                for ((volRoot, ids) in removedIdsByVol) {
                    val remaining = readIndex(volRoot).filterNot { it.id in ids }
                    writeIndex(volRoot, remaining)
                }
            }
        }
        deleted
    }

    suspend fun emptyTrash(allowedRoots: List<String>): Int {
        val items = listTrashedItems(allowedRoots)
        val count = permanentlyDelete(items)
        // Also sweep any leftover orphan files inside .FolioTrash/items
        withContext(Dispatchers.IO) {
            indexMutex.withLock {
                for (rawRoot in allowedRoots.distinct()) {
                    val itemsDir = File(File(PathRouter.normalize(rawRoot), TRASH_DIR_NAME), ITEMS_SUBDIR)
                    if (itemsDir.exists()) {
                        itemsDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
                    }
                    val trashDir = File(PathRouter.normalize(rawRoot), TRASH_DIR_NAME)
                    if (trashDir.exists()) {
                        writeIndex(PathRouter.normalize(rawRoot), emptyList())
                    }
                }
            }
        }
        return count
    }

    private fun ensureTrashDir(volumeRoot: String): File {
        val trashDir = File(volumeRoot, TRASH_DIR_NAME).apply { mkdirs() }
        val noMedia = File(trashDir, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
        return trashDir
    }

    private fun readIndex(volumeRoot: String): List<TrashedItem> {
        val file = File(File(volumeRoot, TRASH_DIR_NAME), INDEX_FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = SimpleJson.parseArray(file.readText(Charsets.UTF_8)) ?: return emptyList()
            val list = ArrayList<TrashedItem>(arr.size)
            for (raw in arr) {
                @Suppress("UNCHECKED_CAST")
                val obj = raw as? Map<String, Any?> ?: continue
                val id = obj.str("id")
                val origPath = obj.str("originalPath")
                val origName = obj.str("originalName")
                val trashPath = obj.str("trashPath")
                if (id.isBlank() || origPath.isBlank() || trashPath.isBlank()) continue
                list.add(
                    TrashedItem(
                        id = id,
                        originalPath = origPath,
                        originalName = origName.ifBlank { origPath.substringAfterLast('/') },
                        trashPath = trashPath,
                        volumeRoot = obj.str("volumeRoot").ifBlank { volumeRoot },
                        isDirectory = obj.bool("isDirectory", false),
                        sizeBytes = obj.longVal("sizeBytes", 0L),
                        deletedAtMs = obj.longVal("deletedAtMs", 0L)
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(volumeRoot: String, items: List<TrashedItem>) {
        val trashDir = ensureTrashDir(volumeRoot)
        val encoded = SimpleJson.encode(
            items.map { item ->
                mapOf(
                    "id" to item.id,
                    "originalPath" to item.originalPath,
                    "originalName" to item.originalName,
                    "trashPath" to item.trashPath,
                    "volumeRoot" to item.volumeRoot,
                    "isDirectory" to item.isDirectory,
                    "sizeBytes" to item.sizeBytes,
                    "deletedAtMs" to item.deletedAtMs
                )
            }
        )
        val tmp = File(trashDir, "$INDEX_FILE.tmp")
        val target = File(trashDir, INDEX_FILE)
        tmp.writeText(encoded, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(encoded, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun moveAtomicOrCopy(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        if (src.renameTo(dst)) return
        val movedViaNio = runCatching {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
            true
        }.getOrDefault(false)
        if (movedViaNio) return

        // Cross-filesystem fallback: copy recursively and only delete source if full copy succeeded
        if (src.isDirectory) {
            src.copyRecursively(dst, overwrite = true)
            if (!src.deleteRecursively()) {
                throw IllegalStateException("移动目录后清理原位置失败")
            }
        } else {
            src.copyTo(dst, overwrite = true)
            if (!src.delete()) {
                dst.delete()
                throw IllegalStateException("移动文件后清理原位置失败")
            }
        }
    }

    private fun sanitizeTrashFileName(raw: String): String {
        val cleaned = raw.replace('/', '_').replace('\\', '_').trim()
        return cleaned.take(80).ifBlank { "item" }
    }

    private fun computeDirSizeFast(dir: File): Long {
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            val children = cur.listFiles() ?: continue
            for (c in children) {
                if (Files.isSymbolicLink(c.toPath())) continue
                if (c.isDirectory) stack.addLast(c) else total += c.length().coerceAtLeast(0L)
            }
        }
        return total
    }
}
