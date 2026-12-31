package com.folio.files.engine

import android.content.Context
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import com.folio.files.data.FinderTagColor
import com.folio.files.model.FileNode
import com.folio.files.model.FileSearchFilter
import com.folio.files.model.SizeFilterPreset
import com.folio.files.model.SortConfig
import com.folio.files.model.SortField
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class FastSearchProgress(
    val results: List<FileNode> = emptyList(),
    val isSearching: Boolean = false,
    val scannedDirs: Int = 0,
    val mediaStoreHits: Int = 0,
    val elapsedMs: Long = 0L,
    val truncated: Boolean = false,
    val includedRestrictedApps: Boolean = false
)

/**
 * High-speed hybrid streaming file search engine for Folio:
 * 1. Stage 1 (~10-40 ms): Queries Android's indexed MediaStore.Files SQLite database with escaped
 *    LIKE predicates so matching files appear almost instantaneously.
 * 2. Stage 2 (~50-400 ms): Runs a 6-way parallel BFS directory walk over POSIX storage with
 *    priority-ordered user directories first and name-before-stat leaf-extension skipping
 *    (avoids 90%+ of slow Android FUSE lstat syscalls in massive photo/media folders).
 * 3. Stage 3 (Optional): When Shizuku is active and the user opts into including Android/data &
 *    Android/obb (or searches directly inside them), merges Shizuku results in parallel.
 *
 * Always excludes `.FolioTrash` and `.folio_vault` even when hidden files are enabled.
 */
object FastFileSearchEngine {

    private const val VAULT_DIR_NAME = ".folio_vault"
    private const val PARALLEL_WORKERS = 6
    private const val PROGRESS_EMIT_INTERVAL_MS = 120L

    /**
     * Unmistakable leaf-file extensions that never represent user directories (notice package
     * names like `com.tencent.mm`, version folders like `v1.8.2`, etc. are NOT in this set).
     * When searching by filename and a child's name does NOT match, skipping `lstat()` on these
     * entries eliminates >90% of slow FUSE kernel roundtrips in `DCIM/Camera` and media trees.
     */
    private val FAST_SKIP_NON_DIR_EXTS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "raw", "dng", "ico",
        "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v", "flv", "ts",
        "mp3", "wav", "flac", "aac", "ogg", "opus", "m4a", "wma",
        "pdf", "apk", "aab", "zip", "rar", "7z", "tar", "gz", "bz2", "xz",
        "nomedia", "exo", "so", "dex", "class", "pyc", "o"
    )

    private val HIGH_PRIORITY_TOP_DIRS = setOf(
        "download", "downloads", "documents", "dcim", "pictures", "movies",
        "music", "weixin", "wechat", "qq", "qqbrowser", "recordings", "books",
        "audiobooks", "podcasts", "desktop", "work", "files"
    )

    private val LOW_PRIORITY_TOP_DIRS = setOf(
        "android", "miui", "hyperos", "honor", "huawei", "tencent", "bytedance",
        "cache", "caches", "logs", "log", "lost.dir", "thumbnails"
    )

    fun escapeSqlLike(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) {
            when (ch) {
                '\\', '%', '_' -> {
                    sb.append('\\')
                    sb.append(ch)
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun shouldSkipDirectoryName(name: String, showHidden: Boolean): Boolean {
        if (name == TrashManager.TRASH_DIR_NAME || name == VAULT_DIR_NAME) return true
        if (!showHidden && name.startsWith(".")) return true
        return false
    }

    fun shouldSkipFileName(name: String, showHidden: Boolean): Boolean {
        if (!showHidden && name.startsWith(".")) return true
        return false
    }

    fun isLikelyLeafFileByExtension(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot >= name.length - 1) return false
        val ext = name.substring(dot + 1).lowercase()
        return ext in FAST_SKIP_NON_DIR_EXTS
    }

    fun priorityOrderForTopLevelDir(name: String): Int {
        val lower = name.lowercase()
        return when {
            lower in HIGH_PRIORITY_TOP_DIRS -> 0
            lower in LOW_PRIORITY_TOP_DIRS || lower.startsWith(".") -> 2
            else -> 1
        }
    }

    fun hasHiddenRelativeSegment(path: String, rootPath: String): Boolean {
        val normPath = PathRouter.normalize(path)
        val normRoot = PathRouter.normalize(rootPath)
        val rel = if (normPath.startsWith("$normRoot/")) {
            normPath.substring(normRoot.length + 1)
        } else {
            normPath.trimStart('/')
        }
        return rel.split('/').any { it.startsWith(".") }
    }

    fun isTrashOrVaultPath(path: String): Boolean {
        val norm = PathRouter.normalize(path)
        return norm.contains("/${TrashManager.TRASH_DIR_NAME}") ||
            norm.endsWith("/${TrashManager.TRASH_DIR_NAME}") ||
            norm.contains("/$VAULT_DIR_NAME") ||
            norm.endsWith("/$VAULT_DIR_NAME")
    }

    /**
     * Ranks search results so exact / prefix filename matches surface at the very top when sorting
     * by Name, while preserving the user's explicit Date / Size / Type sort when selected.
     */
    fun rankSearchResults(
        items: List<FileNode>,
        query: String,
        sortConfig: SortConfig
    ): List<FileNode> {
        if (items.size <= 1) return items
        val needle = query.trim().lowercase()
        if (needle.isEmpty() || sortConfig.field != SortField.NAME) {
            return NaturalSortComparator.sortNodes(items, sortConfig)
        }

        val exact = ArrayList<FileNode>()
        val prefix = ArrayList<FileNode>()
        val contains = ArrayList<FileNode>()

        for (node in items) {
            val lowerName = node.name.lowercase()
            val lowerStem = if (!node.isDirectory) {
                val dot = lowerName.lastIndexOf('.')
                if (dot > 0) lowerName.substring(0, dot) else lowerName
            } else {
                lowerName
            }
            val lowerApp = node.appLabel?.lowercase()
            when {
                lowerName == needle || lowerStem == needle || lowerApp == needle -> exact.add(node)
                lowerName.startsWith(needle) || (lowerApp?.startsWith(needle) == true) -> prefix.add(node)
                else -> contains.add(node)
            }
        }

        val out = ArrayList<FileNode>(items.size)
        if (exact.isNotEmpty()) out.addAll(NaturalSortComparator.sortNodes(exact, sortConfig))
        if (prefix.isNotEmpty()) out.addAll(NaturalSortComparator.sortNodes(prefix, sortConfig))
        if (contains.isNotEmpty()) out.addAll(NaturalSortComparator.sortNodes(contains, sortConfig))
        return out
    }

    /**
     * Formats a concise relative parent path for search rows so users can distinguish identically
     * named subfolders (e.g. `Download/2026` instead of just `2026`).
     */
    fun formatRelativeParentPath(parentPath: String, searchRootPath: String?): String {
        val normParent = PathRouter.normalize(parentPath)
        if (normParent.isEmpty()) return ""
        val normRoot = searchRootPath?.let { PathRouter.normalize(it) }.orEmpty()
        if (normRoot.isNotEmpty()) {
            if (normParent == normRoot) return "当前目录"
            if (normParent.startsWith("$normRoot/")) {
                val rel = normParent.substring(normRoot.length + 1)
                val parts = rel.split('/').filter { it.isNotEmpty() }
                return when {
                    parts.isEmpty() -> "当前目录"
                    parts.size <= 2 -> parts.joinToString("/")
                    else -> "${parts.first()}/…/${parts.last()}"
                }
            }
        }
        val fallback = normParent.substringAfterLast('/')
        return fallback.ifEmpty { normParent }
    }

    /**
     * Checks whether [rootPath] is an ancestor of `/Android/data` & `/Android/obb` (for example
     * `/storage/emulated/0` or `/storage/emulated/0/Android`), so an optional Shizuku toggle chip
     * can include those restricted folders in recursive search.
     */
    fun restrictedSubRootsUnder(rootPath: String, allowedRoots: List<String>): List<String> {
        val norm = PathRouter.normalize(rootPath)
        val targets = ArrayList<String>(2)
        for (vol in allowedRoots) {
            val v = PathRouter.normalize(vol)
            val androidDir = "$v/Android"
            if (norm == v || norm == androidDir) {
                targets.add("$androidDir/data")
                targets.add("$androidDir/obb")
            }
        }
        return targets.distinct()
    }

    /**
     * High-speed 6-way parallel BFS POSIX directory walker usable both on Android and in pure JVM
     * unit tests. Skips `.FolioTrash`, `.folio_vault`, symlinks, and FUSE-blocked restricted paths.
     */
    suspend fun walkPosixParallel(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        filter: FileSearchFilter = FileSearchFilter(),
        tagsByPath: Map<String, Set<FinderTagColor>> = emptyMap(),
        allowedRoots: List<String> = emptyList(),
        backendTag: StorageBackend = StorageBackend.LOCAL_POSIX,
        maxResults: Int = 500,
        workerCount: Int = PARALLEL_WORKERS,
        resultsMap: ConcurrentHashMap<String, FileNode> = ConcurrentHashMap(),
        scannedDirsCounter: AtomicInteger = AtomicInteger(0),
        onProgress: (suspend (currentCount: Int, scannedDirs: Int) -> Unit)? = null
    ): List<FileNode> {
        val normRoot = PathRouter.normalize(rootPath)
        val root = Paths.get(normRoot)
        if (!Files.exists(root) || !Files.isDirectory(root)) return resultsMap.values.toList()

        val needle = query.trim().lowercase()
        val hasQuery = needle.isNotEmpty()
        val hasFilter = filter.isActive
        val skipRestricted = allowedRoots.isNotEmpty() && !PathRouter.isRestrictedAndroidPath(normRoot, allowedRoots)
        val nowMs = System.currentTimeMillis()
        val capReached = AtomicBoolean(resultsMap.size >= maxResults)
        val emitMutex = Mutex()
        var lastEmitMs = System.currentTimeMillis()
        var lastEmittedCount = resultsMap.size

        val dirChannel = Channel<Path>(Channel.UNLIMITED)
        val pendingDirs = AtomicInteger(1)
        dirChannel.trySend(root)

        coroutineScope {
            val workers = workerCount.coerceIn(1, 8)
            repeat(workers) {
                launch(Dispatchers.IO) {
                    for (dir in dirChannel) {
                        try {
                            currentCoroutineContext().ensureActive()
                            if (capReached.get()) continue
                            val scanned = scannedDirsCounter.incrementAndGet()
                            val childDirs = ArrayList<Path>(16)

                            try {
                                Files.newDirectoryStream(dir).use { stream ->
                                    for (child in stream) {
                                        currentCoroutineContext().ensureActive()
                                        if (capReached.get()) break

                                        val name = child.fileName?.toString() ?: continue
                                        if (name == TrashManager.TRASH_DIR_NAME || name == VAULT_DIR_NAME) continue
                                        val hidden = name.startsWith(".")
                                        if (!showHidden && hidden) continue

                                        val childPathStr = child.toString()
                                        if (skipRestricted && PathRouter.isRestrictedAndroidPath(childPathStr, allowedRoots)) {
                                            continue
                                        }

                                        val nameMatches = !hasQuery || name.contains(needle, ignoreCase = true)

                                        // Killer optimization: avoid slow FUSE lstat() on unmistakable non-matching leaf files!
                                        if (!nameMatches && isLikelyLeafFileByExtension(name)) {
                                            continue
                                        }

                                        val attrs = try {
                                            Files.readAttributes(
                                                child,
                                                BasicFileAttributes::class.java,
                                                LinkOption.NOFOLLOW_LINKS
                                            )
                                        } catch (_: Exception) {
                                            continue
                                        }
                                        if (attrs.isSymbolicLink) continue

                                        val isDir = attrs.isDirectory
                                        if (isDir) {
                                            childDirs.add(child)
                                        }

                                        if (nameMatches) {
                                            val node = FileNode(
                                                path = childPathStr,
                                                name = name,
                                                parentPath = dir.toString(),
                                                isDirectory = isDir,
                                                size = if (isDir) -1L else attrs.size(),
                                                lastModified = attrs.lastModifiedTime().toMillis(),
                                                extension = PathRouter.extensionOf(name, isDir),
                                                isHidden = hidden,
                                                isSymlink = false,
                                                backend = backendTag
                                            )
                                            val normChild = PathRouter.normalize(childPathStr)
                                            val filterOk = !hasFilter || filter.matches(
                                                node = node,
                                                nodeTags = tagsByPath[normChild].orEmpty(),
                                                nowMs = nowMs
                                            )
                                            if (filterOk) {
                                                resultsMap.putIfAbsent(normChild, node)
                                                if (resultsMap.size >= maxResults) {
                                                    capReached.set(true)
                                                    break
                                                }
                                            }
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                                // Skip unreadable directory
                            }

                            if (!capReached.get() && childDirs.isNotEmpty()) {
                                if (dir == root) {
                                    childDirs.sortBy { priorityOrderForTopLevelDir(it.fileName?.toString().orEmpty()) }
                                }
                                for (sub in childDirs) {
                                    pendingDirs.incrementAndGet()
                                    dirChannel.trySend(sub)
                                }
                            }

                            if (onProgress != null) {
                                val now = System.currentTimeMillis()
                                val count = resultsMap.size
                                if (count != lastEmittedCount && (now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS || lastEmittedCount == 0)) {
                                    emitMutex.withLock {
                                        val lockedNow = System.currentTimeMillis()
                                        val lockedCount = resultsMap.size
                                        if (lockedCount != lastEmittedCount &&
                                            (lockedNow - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS || lastEmittedCount == 0)
                                        ) {
                                            lastEmitMs = lockedNow
                                            lastEmittedCount = lockedCount
                                            onProgress(lockedCount, scanned)
                                        }
                                    }
                                }
                            }
                        } finally {
                            if (pendingDirs.decrementAndGet() == 0 || capReached.get()) {
                                dirChannel.close()
                            }
                        }
                    }
                }
            }
        }

        return resultsMap.values.toList()
    }

    /**
     * Full hybrid streaming search flow combining Stage 1 (MediaStore SQLite index), Stage 2
     * (6-way parallel POSIX walk), and optional Stage 3 (Shizuku / SAF restricted paths).
     */
    fun searchStreaming(
        context: Context,
        rootPath: String,
        query: String,
        showHidden: Boolean,
        filter: FileSearchFilter,
        tagsByPath: Map<String, Set<FinderTagColor>>,
        allowedRoots: List<String>,
        shizukuEngine: ShizukuEngine,
        safEngine: SafDocumentEngine,
        includeRestrictedApps: Boolean,
        appLabelLookup: (String) -> String?,
        maxResults: Int = 500
    ): Flow<FastSearchProgress> = channelFlow {
        val startMs = System.currentTimeMillis()
        val normRoot = PathRouter.normalize(rootPath)
        val trimmed = query.trim()
        val hasQuery = trimmed.isNotEmpty()
        val hasFilter = filter.isActive
        if (!hasQuery && !hasFilter) {
            send(FastSearchProgress(isSearching = false))
            return@channelFlow
        }

        val isRestricted = PathRouter.isRestrictedAndroidPath(normRoot, allowedRoots)
        val isPrimary = allowedRoots.firstOrNull()?.let { normRoot.startsWith(PathRouter.normalize(it)) } ?: true
        val backendTag = if (isPrimary) StorageBackend.LOCAL_POSIX else StorageBackend.SD_CARD

        send(
            FastSearchProgress(
                isSearching = true,
                includedRestrictedApps = isRestricted || includeRestrictedApps
            )
        )

        // Direct restricted path search (user is already inside /Android/data or /Android/obb)
        if (isRestricted) {
            val rawHits = when {
                shizukuEngine.isReady() -> shizukuEngine.search(normRoot, trimmed, showHidden, maxResults)
                safEngine.hasGrantCovering(normRoot) -> safEngine.search(normRoot, trimmed, showHidden, maxResults)
                else -> emptyList()
            }
            val nowMs = System.currentTimeMillis()
            val decorated = rawHits
                .asSequence()
                .filter { !isTrashOrVaultPath(it.path) }
                .map { decorateIfAppRoot(it, allowedRoots, appLabelLookup) }
                .filter { node ->
                    !hasFilter || filter.matches(node, tagsByPath[PathRouter.normalize(node.path)].orEmpty(), nowMs)
                }
                .take(maxResults)
                .toList()

            send(
                FastSearchProgress(
                    results = decorated,
                    isSearching = false,
                    scannedDirs = 1,
                    elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                    truncated = decorated.size >= maxResults,
                    includedRestrictedApps = true
                )
            )
            return@channelFlow
        }

        val resultsMap = ConcurrentHashMap<String, FileNode>(128)
        val scannedDirs = AtomicInteger(0)

        // Stage 1: Instant MediaStore SQLite Index query (~10-40ms!)
        val mediaHitsCount = queryMediaStoreFast(
            context = context,
            normRoot = normRoot,
            query = trimmed,
            showHidden = showHidden,
            filter = filter,
            tagsByPath = tagsByPath,
            allowedRoots = allowedRoots,
            backendTag = backendTag,
            maxResults = maxResults,
            resultsMap = resultsMap
        )

        if (mediaHitsCount > 0) {
            send(
                FastSearchProgress(
                    results = resultsMap.values.toList(),
                    isSearching = true,
                    scannedDirs = 0,
                    mediaStoreHits = mediaHitsCount,
                    elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                    truncated = resultsMap.size >= maxResults,
                    includedRestrictedApps = includeRestrictedApps
                )
            )
        }

        // Stage 2 + Optional Stage 3 (Shizuku Android/data & Android/obb) in parallel
        val restrictedRoots = if (includeRestrictedApps && shizukuEngine.isReady()) {
            restrictedSubRootsUnder(normRoot, allowedRoots)
        } else {
            emptyList()
        }

        coroutineScope {
            val shizukuDeferred = if (restrictedRoots.isNotEmpty()) {
                async(Dispatchers.IO) {
                    val nowMs = System.currentTimeMillis()
                    for (rPath in restrictedRoots) {
                        currentCoroutineContext().ensureActive()
                        if (resultsMap.size >= maxResults) break
                        val remain = (maxResults - resultsMap.size).coerceAtLeast(1)
                        val shizukuHits = shizukuEngine.search(rPath, trimmed, showHidden, remain)
                        for (hit in shizukuHits) {
                            if (resultsMap.size >= maxResults) break
                            if (isTrashOrVaultPath(hit.path)) continue
                            val decorated = decorateIfAppRoot(hit, allowedRoots, appLabelLookup)
                            val normHit = PathRouter.normalize(decorated.path)
                            val ok = !hasFilter || filter.matches(
                                decorated,
                                tagsByPath[normHit].orEmpty(),
                                nowMs
                            )
                            if (ok) {
                                resultsMap.putIfAbsent(normHit, decorated)
                            }
                        }
                    }
                }
            } else null

            if (resultsMap.size < maxResults) {
                walkPosixParallel(
                    rootPath = normRoot,
                    query = trimmed,
                    showHidden = showHidden,
                    filter = filter,
                    tagsByPath = tagsByPath,
                    allowedRoots = allowedRoots,
                    backendTag = backendTag,
                    maxResults = maxResults,
                    resultsMap = resultsMap,
                    scannedDirsCounter = scannedDirs,
                    onProgress = { _, scanned ->
                        send(
                            FastSearchProgress(
                                results = resultsMap.values.toList(),
                                isSearching = true,
                                scannedDirs = scanned,
                                mediaStoreHits = mediaHitsCount,
                                elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                                truncated = resultsMap.size >= maxResults,
                                includedRestrictedApps = restrictedRoots.isNotEmpty()
                            )
                        )
                    }
                )
            }

            shizukuDeferred?.await()
        }

        val finalList = resultsMap.values.toList()
        send(
            FastSearchProgress(
                results = finalList,
                isSearching = false,
                scannedDirs = scannedDirs.get(),
                mediaStoreHits = mediaHitsCount,
                elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                truncated = finalList.size >= maxResults,
                includedRestrictedApps = restrictedRoots.isNotEmpty()
            )
        )
    }.flowOn(Dispatchers.IO)

    private suspend fun queryMediaStoreFast(
        context: Context,
        normRoot: String,
        query: String,
        showHidden: Boolean,
        filter: FileSearchFilter,
        tagsByPath: Map<String, Set<FinderTagColor>>,
        allowedRoots: List<String>,
        backendTag: StorageBackend,
        maxResults: Int,
        resultsMap: ConcurrentHashMap<String, FileNode>
    ): Int {
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        val needle = query.trim().lowercase()
        val whereClauses = ArrayList<String>(4)
        val whereArgs = ArrayList<String>(4)

        whereClauses.add("${MediaStore.Files.FileColumns.DATA} LIKE ? ESCAPE '\\'")
        whereArgs.add("${escapeSqlLike(normRoot)}/%")

        if (needle.isNotEmpty()) {
            whereClauses.add("${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'")
            whereArgs.add("%${escapeSqlLike(needle)}%")
        }

        val mb = 1024L * 1024L
        when (filter.sizePreset) {
            SizeFilterPreset.OVER_50MB -> {
                whereClauses.add("${MediaStore.Files.FileColumns.SIZE} > ?")
                whereArgs.add((50L * mb).toString())
            }
            SizeFilterPreset.OVER_500MB -> {
                whereClauses.add("${MediaStore.Files.FileColumns.SIZE} > ?")
                whereArgs.add((500L * mb).toString())
            }
            else -> Unit
        }

        val selection = whereClauses.joinToString(" AND ")
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        val nowMs = System.currentTimeMillis()
        var added = 0

        try {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                whereArgs.toTypedArray(),
                sortOrder
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val nameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)

                while (cursor.moveToNext() && resultsMap.size < maxResults) {
                    currentCoroutineContext().ensureActive()
                    if (dataIdx < 0) break
                    val rawPath = cursor.getString(dataIdx) ?: continue
                    val normPath = PathRouter.normalize(rawPath)
                    if (!normPath.startsWith("$normRoot/")) continue
                    if (isTrashOrVaultPath(normPath)) continue
                    if (!showHidden && hasHiddenRelativeSegment(normPath, normRoot)) continue
                    if (allowedRoots.isNotEmpty() && PathRouter.isRestrictedAndroidPath(normPath, allowedRoots)) {
                        continue
                    }

                    val file = File(normPath)
                    if (!file.exists()) continue
                    val isDir = file.isDirectory
                    val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else null)
                        ?.takeIf { it.isNotBlank() }
                        ?: file.name
                    if (needle.isNotEmpty() && !name.contains(needle, ignoreCase = true)) continue
                    if (!showHidden && name.startsWith(".")) continue

                    val size = if (isDir) {
                        -1L
                    } else if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    } else {
                        file.length().coerceAtLeast(0L)
                    }
                    val modSec = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val modMs = if (modSec > 0L) modSec * 1000L else file.lastModified()

                    val node = FileNode(
                        path = normPath,
                        name = name,
                        parentPath = normPath.substringBeforeLast('/', ""),
                        isDirectory = isDir,
                        size = size,
                        lastModified = modMs,
                        extension = PathRouter.extensionOf(name, isDir),
                        isHidden = name.startsWith("."),
                        backend = backendTag
                    )
                    if (!filter.isActive || filter.matches(node, tagsByPath[normPath].orEmpty(), nowMs)) {
                        if (resultsMap.putIfAbsent(normPath, node) == null) {
                            added++
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Fallback seamlessly to Stage 2 POSIX walk
        }
        return added
    }

    private fun decorateIfAppRoot(
        node: FileNode,
        allowedRoots: List<String>,
        appLabelLookup: (String) -> String?
    ): FileNode {
        if (!node.isDirectory || node.appLabel != null) return node
        val parentIsRestrictedRoot = PathRouter.isAndroidDataOrObbRoot(node.parentPath, allowedRoots)
        if (!parentIsRestrictedRoot) return node
        val label = appLabelLookup(node.name) ?: return node
        return node.copy(appLabel = label)
    }
}
