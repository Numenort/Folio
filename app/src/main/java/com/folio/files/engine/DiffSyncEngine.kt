package com.folio.files.engine

import androidx.compose.runtime.Immutable
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import kotlin.math.abs

enum class FolderDiffStatus(val label: String) {
    ONLY_TOP("仅上栏"),
    ONLY_BOTTOM("仅下栏"),
    TOP_NEWER("上栏较新"),
    BOTTOM_NEWER("下栏较新"),
    DIFFERENT_SIZE("大小不同"),
    IDENTICAL("一致")
}

@Immutable
data class FolderDiffEntry(
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val status: FolderDiffStatus,
    val topNode: FileNode?,
    val bottomNode: FileNode?
) {
    val isDifferent: Boolean get() = status != FolderDiffStatus.IDENTICAL
    val isTextDiffable: Boolean
        get() = !isDirectory &&
            topNode != null &&
            bottomNode != null &&
            topNode.isTextPreviewable &&
            bottomNode.isTextPreviewable
}

@Immutable
data class FolderDiffResult(
    val topRootPath: String,
    val bottomRootPath: String,
    val recursive: Boolean,
    val entries: List<FolderDiffEntry>,
    val onlyTopCount: Int,
    val onlyBottomCount: Int,
    val modifiedCount: Int,
    val identicalCount: Int,
    val elapsedMs: Long
) {
    val totalDiffCount: Int get() = onlyTopCount + onlyBottomCount + modifiedCount
}

enum class TextDiffLineKind {
    CONTEXT,
    ADDED,
    REMOVED,
    COLLAPSED
}

@Immutable
data class TextDiffLine(
    val kind: TextDiffLineKind,
    val leftLineNo: Int?,
    val rightLineNo: Int?,
    val text: String
)

@Immutable
data class TextDiffResult(
    val leftTitle: String,
    val rightTitle: String,
    val lines: List<TextDiffLine>,
    val addedCount: Int,
    val removedCount: Int,
    val unchangedCount: Int,
    val elapsedMs: Long
) {
    val isIdentical: Boolean get() = addedCount == 0 && removedCount == 0
}

/**
 * High-speed dual-pane folder comparison / incremental sync planner and O(ND) Myers line-level
 * text diff engine.
 */
object DiffSyncEngine {

    private const val MTIME_TOLERANCE_MS = 2_000L // FAT32/exFAT & FUSE timestamp granularity
    private const val MAX_RECURSIVE_ENTRIES_PER_SIDE = 6_000
    private const val MAX_MYERS_EDIT_DISTANCE = 1_800

    suspend fun compareDirectories(
        engine: UnifiedFileEngine,
        topRootPath: String,
        bottomRootPath: String,
        recursive: Boolean = false,
        showHidden: Boolean = false
    ): FolderDiffResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val normTop = PathRouter.normalize(topRootPath)
        val normBottom = PathRouter.normalize(bottomRootPath)

        val (topMap, bottomMap) = coroutineScope {
            val tDeferred = async(Dispatchers.IO) {
                collectRelativeNodes(engine, normTop, recursive, showHidden)
            }
            val bDeferred = async(Dispatchers.IO) {
                collectRelativeNodes(engine, normBottom, recursive, showHidden)
            }
            tDeferred.await() to bDeferred.await()
        }

        compareMaps(
            topRootPath = normTop,
            bottomRootPath = normBottom,
            topMap = topMap,
            bottomMap = bottomMap,
            recursive = recursive,
            elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    /**
     * Pure-JVM local-filesystem comparison helper (also used directly in unit tests).
     */
    suspend fun compareLocalDirectories(
        topDir: File,
        bottomDir: File,
        recursive: Boolean = false,
        showHidden: Boolean = false
    ): FolderDiffResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val normTop = PathRouter.normalize(topDir.absolutePath)
        val normBottom = PathRouter.normalize(bottomDir.absolutePath)
        val topMap = collectLocalRelativeNodes(normTop, recursive, showHidden)
        val bottomMap = collectLocalRelativeNodes(normBottom, recursive, showHidden)
        compareMaps(
            topRootPath = normTop,
            bottomRootPath = normBottom,
            topMap = topMap,
            bottomMap = bottomMap,
            recursive = recursive,
            elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    private fun compareMaps(
        topRootPath: String,
        bottomRootPath: String,
        topMap: Map<String, FileNode>,
        bottomMap: Map<String, FileNode>,
        recursive: Boolean,
        elapsedMs: Long
    ): FolderDiffResult {
        val allKeys = LinkedHashSet<String>(topMap.size + bottomMap.size).apply {
            addAll(topMap.keys)
            addAll(bottomMap.keys)
        }

        val entries = ArrayList<FolderDiffEntry>(allKeys.size)
        var onlyTop = 0
        var onlyBottom = 0
        var modified = 0
        var identical = 0

        for (rel in allKeys) {
            val t = topMap[rel]
            val b = bottomMap[rel]
            val name = rel.substringAfterLast('/')
            val isDir = (t?.isDirectory ?: b?.isDirectory) == true

            val status = when {
                t != null && b == null -> {
                    onlyTop++
                    FolderDiffStatus.ONLY_TOP
                }
                t == null && b != null -> {
                    onlyBottom++
                    FolderDiffStatus.ONLY_BOTTOM
                }
                t != null && b != null -> {
                    if (t.isDirectory && b.isDirectory) {
                        identical++
                        FolderDiffStatus.IDENTICAL
                    } else if (t.isDirectory != b.isDirectory) {
                        modified++
                        FolderDiffStatus.DIFFERENT_SIZE
                    } else {
                        val sameSize = t.size == b.size
                        val dt = t.lastModified - b.lastModified
                        when {
                            sameSize && abs(dt) <= MTIME_TOLERANCE_MS -> {
                                identical++
                                FolderDiffStatus.IDENTICAL
                            }
                            dt > MTIME_TOLERANCE_MS -> {
                                modified++
                                FolderDiffStatus.TOP_NEWER
                            }
                            dt < -MTIME_TOLERANCE_MS -> {
                                modified++
                                FolderDiffStatus.BOTTOM_NEWER
                            }
                            else -> {
                                modified++
                                FolderDiffStatus.DIFFERENT_SIZE
                            }
                        }
                    }
                }
                else -> continue
            }

            entries.add(
                FolderDiffEntry(
                    relativePath = rel,
                    name = name,
                    isDirectory = isDir,
                    status = status,
                    topNode = t,
                    bottomNode = b
                )
            )
        }

        // Put differences first (sorted cleanly by status group then natural path)
        entries.sortWith(
            compareBy<FolderDiffEntry> { if (it.isDifferent) 0 else 1 }
                .thenBy { it.status.ordinal }
                .thenByDescending { it.isDirectory }
                .thenComparator { a, b -> NaturalSortComparator.compareNatural(a.relativePath, b.relativePath) }
        )

        return FolderDiffResult(
            topRootPath = topRootPath,
            bottomRootPath = bottomRootPath,
            recursive = recursive,
            entries = entries,
            onlyTopCount = onlyTop,
            onlyBottomCount = onlyBottom,
            modifiedCount = modified,
            identicalCount = identical,
            elapsedMs = elapsedMs
        )
    }

    private suspend fun collectRelativeNodes(
        engine: UnifiedFileEngine,
        rootPath: String,
        recursive: Boolean,
        showHidden: Boolean
    ): Map<String, FileNode> {
        if (!recursive) {
            val listing = engine.listDirectory(rootPath, showHidden)
            val map = LinkedHashMap<String, FileNode>(listing.items.size)
            for (item in listing.items) {
                if (FastFileSearchEngine.shouldSkipDirectoryName(item.name, showHidden)) continue
                map[item.name] = item
            }
            return map
        }

        // Fast POSIX BFS when root is a directly readable local folder
        val direct = File(rootPath)
        if (direct.isDirectory && direct.canRead() && !rootPath.contains("/Android/data") && !rootPath.contains("/Android/obb")) {
            return collectLocalRelativeNodes(rootPath, recursive = true, showHidden = showHidden)
        }

        // Fallback via UnifiedFileEngine (works seamlessly for Shizuku & SAF too)
        val map = LinkedHashMap<String, FileNode>(128)
        val queue = ArrayDeque<Pair<String, String>>()
        queue.addLast(rootPath to "")
        while (queue.isNotEmpty() && map.size < MAX_RECURSIVE_ENTRIES_PER_SIDE) {
            currentCoroutineContext().ensureActive()
            val (dirPath, relPrefix) = queue.removeFirst()
            val items = engine.listDirectory(dirPath, showHidden).items
            for (item in items) {
                if (map.size >= MAX_RECURSIVE_ENTRIES_PER_SIDE) break
                if (FastFileSearchEngine.shouldSkipDirectoryName(item.name, showHidden)) continue
                val rel = if (relPrefix.isEmpty()) item.name else "$relPrefix/${item.name}"
                map[rel] = item
                if (item.isDirectory && !item.isSymlink) {
                    queue.addLast(item.path to rel)
                }
            }
        }
        return map
    }

    private suspend fun collectLocalRelativeNodes(
        rootPath: String,
        recursive: Boolean,
        showHidden: Boolean
    ): Map<String, FileNode> {
        val root = Paths.get(rootPath)
        if (!Files.exists(root) || !Files.isDirectory(root)) return emptyMap()

        val map = LinkedHashMap<String, FileNode>(128)
        val queue = ArrayDeque<Pair<Path, String>>()
        queue.addLast(root to "")

        while (queue.isNotEmpty() && map.size < MAX_RECURSIVE_ENTRIES_PER_SIDE) {
            currentCoroutineContext().ensureActive()
            val (dir, relPrefix) = queue.removeFirst()
            try {
                Files.newDirectoryStream(dir).use { stream ->
                    for (child in stream) {
                        if (map.size >= MAX_RECURSIVE_ENTRIES_PER_SIDE) break
                        val name = child.fileName?.toString() ?: continue
                        if (FastFileSearchEngine.shouldSkipDirectoryName(name, showHidden)) continue
                        val attrs = try {
                            Files.readAttributes(child, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                        } catch (_: Exception) {
                            continue
                        }
                        if (attrs.isSymbolicLink) continue
                        val isDir = attrs.isDirectory
                        val rel = if (relPrefix.isEmpty()) name else "$relPrefix/$name"
                        map[rel] = FileNode(
                            path = child.toString(),
                            name = name,
                            parentPath = dir.toString(),
                            isDirectory = isDir,
                            size = if (isDir) -1L else attrs.size(),
                            lastModified = attrs.lastModifiedTime().toMillis(),
                            extension = PathRouter.extensionOf(name, isDir),
                            isHidden = name.startsWith("."),
                            backend = StorageBackend.LOCAL_POSIX
                        )
                        if (recursive && isDir) {
                            queue.addLast(child to rel)
                        }
                    }
                }
            } catch (_: Exception) {
                // Skip unreadable dir
            }
        }
        return map
    }

    // --- Fast Line-Level Text Diff (Prefix/Suffix Trim + Myers O(ND)) ---

    fun computeLineDiff(
        leftTitle: String,
        rightTitle: String,
        leftText: String,
        rightText: String
    ): TextDiffResult {
        val startMs = System.currentTimeMillis()
        val a = splitLinesNormalized(leftText)
        val b = splitLinesNormalized(rightText)

        // Trim identical prefix & suffix in O(N) so huge files with localized edits diff in < 2ms
        var prefix = 0
        val minLen = minOf(a.size, b.size)
        while (prefix < minLen && a[prefix] == b[prefix]) {
            prefix++
        }
        var suffix = 0
        while (suffix < (minLen - prefix) && a[a.size - 1 - suffix] == b[b.size - 1 - suffix]) {
            suffix++
        }

        val midA = a.subList(prefix, a.size - suffix)
        val midB = b.subList(prefix, b.size - suffix)
        val midOps = myersDiffMid(midA, midB)

        val result = ArrayList<TextDiffLine>(a.size + b.size)
        var added = 0
        var removed = 0
        var unchanged = 0

        for (i in 0 until prefix) {
            result.add(TextDiffLine(TextDiffLineKind.CONTEXT, i + 1, i + 1, a[i]))
            unchanged++
        }
        var li = prefix
        var ri = prefix
        for (op in midOps) {
            when (op) {
                DiffOp.EQUAL -> {
                    result.add(TextDiffLine(TextDiffLineKind.CONTEXT, li + 1, ri + 1, a[li]))
                    li++; ri++; unchanged++
                }
                DiffOp.DELETE -> {
                    result.add(TextDiffLine(TextDiffLineKind.REMOVED, li + 1, null, a[li]))
                    li++; removed++
                }
                DiffOp.INSERT -> {
                    result.add(TextDiffLine(TextDiffLineKind.ADDED, null, ri + 1, b[ri]))
                    ri++; added++
                }
            }
        }
        for (k in 0 until suffix) {
            val idxA = a.size - suffix + k
            val idxB = b.size - suffix + k
            result.add(TextDiffLine(TextDiffLineKind.CONTEXT, idxA + 1, idxB + 1, a[idxA]))
            unchanged++
        }

        return TextDiffResult(
            leftTitle = leftTitle,
            rightTitle = rightTitle,
            lines = result,
            addedCount = added,
            removedCount = removed,
            unchangedCount = unchanged,
            elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    /**
     * Collapses long unchanged regions so only changes + [contextLines] surrounding lines appear.
     */
    fun filterChangedWithContext(
        lines: List<TextDiffLine>,
        contextLines: Int = 3
    ): List<TextDiffLine> {
        if (lines.isEmpty()) return emptyList()
        val keep = BooleanArray(lines.size)
        var anyChange = false
        for (i in lines.indices) {
            if (lines[i].kind != TextDiffLineKind.CONTEXT) {
                anyChange = true
                val from = (i - contextLines).coerceAtLeast(0)
                val to = (i + contextLines).coerceAtMost(lines.lastIndex)
                for (j in from..to) keep[j] = true
            }
        }
        if (!anyChange) return emptyList()

        val out = ArrayList<TextDiffLine>(lines.size)
        var i = 0
        while (i < lines.size) {
            if (keep[i]) {
                out.add(lines[i])
                i++
            } else {
                var hidden = 0
                while (i < lines.size && !keep[i]) {
                    hidden++
                    i++
                }
                out.add(
                    TextDiffLine(
                        kind = TextDiffLineKind.COLLAPSED,
                        leftLineNo = null,
                        rightLineNo = null,
                        text = "⋯ 已折叠 $hidden 行相同内容 ⋯"
                    )
                )
            }
        }
        return out
    }

    private enum class DiffOp { EQUAL, DELETE, INSERT }

    private fun splitLinesNormalized(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        return text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    }

    private fun myersDiffMid(a: List<String>, b: List<String>): List<DiffOp> {
        val n = a.size
        val m = b.size
        if (n == 0) return List(m) { DiffOp.INSERT }
        if (m == 0) return List(n) { DiffOp.DELETE }

        val maxD = minOf(n + m, MAX_MYERS_EDIT_DISTANCE)
        val offset = maxD
        val v = IntArray(2 * maxD + 1)
        val trace = ArrayList<IntArray>(minOf(maxD + 1, 256))

        var foundD = -1
        outer@ for (d in 0..maxD) {
            trace.add(v.copyOf())
            var k = -d
            while (k <= d) {
                var x = if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) {
                    v[offset + k + 1]
                } else {
                    v[offset + k - 1] + 1
                }
                var y = x - k
                while (x < n && y < m && a[x] == b[y]) {
                    x++
                    y++
                }
                v[offset + k] = x
                if (x >= n && y >= m) {
                    foundD = d
                    break@outer
                }
                k += 2
            }
        }

        if (foundD < 0) {
            // Fallback for extremely divergent large files: emit clean delete block then insert block
            val fallback = ArrayList<DiffOp>(n + m)
            repeat(n) { fallback.add(DiffOp.DELETE) }
            repeat(m) { fallback.add(DiffOp.INSERT) }
            return fallback
        }

        // Backtrack shortest edit script
        val reversed = ArrayList<DiffOp>(n + m)
        var x = n
        var y = m
        for (d in foundD downTo 1) {
            val prevV = trace[d]
            val k = x - y
            val prevK = if (k == -d || (k != d && prevV[offset + k - 1] < prevV[offset + k + 1])) {
                k + 1
            } else {
                k - 1
            }
            val prevX = prevV[offset + prevK]
            val prevY = prevX - prevK

            while (x > prevX && y > prevY) {
                reversed.add(DiffOp.EQUAL)
                x--; y--
            }
            if (x == prevX) {
                reversed.add(DiffOp.INSERT)
                y--
            } else {
                reversed.add(DiffOp.DELETE)
                x--
            }
        }
        while (x > 0 && y > 0) {
            reversed.add(DiffOp.EQUAL)
            x--; y--
        }
        while (x > 0) {
            reversed.add(DiffOp.DELETE)
            x--
        }
        while (y > 0) {
            reversed.add(DiffOp.INSERT)
            y--
        }
        reversed.reverse()
        return reversed
    }
}
