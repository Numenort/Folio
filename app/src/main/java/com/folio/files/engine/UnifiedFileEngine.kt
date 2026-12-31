package com.folio.files.engine

import android.content.Context
import android.os.Build
import android.util.LruCache
import com.folio.files.data.FinderTagColor
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.model.FileSearchFilter
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/**
 * Unified FileEngine facade that seamlessly routes between:
 *  - PosixLocalEngine (Internal storage + directly accessible SD cards)
 *  - SafDocumentEngine (No-Shizuku SAF access to /Android/data, /Android/obb, and SD card write fallback)
 *  - ShizukuEngine (Optional high-speed UserService for /Android/data and /Android/obb)
 *
 * Also manages an in-memory LRU directory snapshot cache for instant back navigation
 * and decorates /Android/data & /Android/obb folders with human-readable app labels.
 */
class UnifiedFileEngine(
    private val context: Context,
    val posixEngine: PosixLocalEngine,
    val safEngine: SafDocumentEngine,
    val shizukuEngine: ShizukuEngine,
    private val allowedRootsProvider: () -> List<String>,
    private val appLabelLookup: (packageName: String) -> String?
) : FileEngine {

    private data class CachedDir(
        val listing: DirectoryListing,
        val showHidden: Boolean,
        val dirLastModifiedMs: Long,
        val cachedAtMs: Long,
        val sortedConfig: com.folio.files.model.SortConfig? = null,
        val sortedItems: List<FileNode>? = null
    )

    private val directoryCache = LruCache<String, CachedDir>(64)

    fun getCachedListing(path: String, showHidden: Boolean): DirectoryListing? {
        val norm = PathRouter.normalize(path)
        val cached = directoryCache.get(norm) ?: return null
        if (cached.showHidden != showHidden) return null
        return cached.listing.copy(isFromCache = true)
    }

    /**
     * Returns pre-sorted items directly from cache when sortConfig matches, avoiding any
     * main-thread re-sort when returning to large folders (e.g. 10,000+ photo DCIM/Camera).
     */
    fun getCachedSortedItems(
        path: String,
        sortConfig: com.folio.files.model.SortConfig
    ): Pair<DirectoryListing, List<FileNode>>? {
        val norm = PathRouter.normalize(path)
        val cached = directoryCache.get(norm) ?: return null
        if (cached.showHidden != sortConfig.showHidden) return null
        val sorted = if (cached.sortedConfig == sortConfig) cached.sortedItems else null
        return if (sorted != null) {
            cached.listing.copy(isFromCache = true) to sorted
        } else {
            null
        }
    }

    fun cacheSortedOrder(
        path: String,
        sortConfig: com.folio.files.model.SortConfig,
        sortedItems: List<FileNode>
    ) {
        val norm = PathRouter.normalize(path)
        val existing = directoryCache.get(norm) ?: return
        if (existing.showHidden == sortConfig.showHidden) {
            directoryCache.put(
                norm,
                existing.copy(sortedConfig = sortConfig, sortedItems = sortedItems)
            )
        }
    }

    /**
     * Ultra-fast freshness check: compares directory mtime (single stat syscall ~0.03ms)
     * so revisiting unchanged multi-thousand-file folders skips a full disk re-scan!
     */
    suspend fun isCacheStillFresh(path: String, showHidden: Boolean): Boolean = withContext(Dispatchers.IO) {
        val norm = PathRouter.normalize(path)
        val cached = directoryCache.get(norm) ?: return@withContext false
        if (cached.showHidden != showHidden) return@withContext false
        if (cached.listing.backend != StorageBackend.LOCAL_POSIX &&
            cached.listing.backend != StorageBackend.SD_CARD
        ) {
            // For SAF/Shizuku, treat cache as fresh within a short 4s window unless invalidated
            return@withContext (System.currentTimeMillis() - cached.cachedAtMs) < 4_000L
        }
        val currentMtime = runCatching { java.io.File(norm).lastModified() }.getOrDefault(-1L)
        currentMtime > 0L && currentMtime == cached.dirLastModifiedMs
    }

    fun invalidateCache(path: String? = null) {
        if (path == null) {
            directoryCache.evictAll()
        } else {
            val norm = PathRouter.normalize(path)
            directoryCache.remove(norm)
            val parent = norm.substringBeforeLast('/', "")
            if (parent.isNotEmpty()) directoryCache.remove(parent)
        }
    }

    override suspend fun listDirectory(path: String, showHidden: Boolean): DirectoryListing {
        val norm = PathRouter.normalize(path)
        val roots = allowedRootsProvider()
        if (!PathRouter.isWithinAllowedScope(norm, roots)) {
            return DirectoryListing(
                path = norm,
                items = emptyList(),
                accessState = DirectoryAccessState.ERROR,
                message = "已限制在内部存储、SD 卡及 Android/data 范围内浏览"
            )
        }

        val rawListing = if (isRestrictedOnCurrentOs(norm, roots)) {
            listRestrictedDirectory(norm, showHidden, roots)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            PathRouter.isAndroidRoot(norm, roots) &&
            shizukuEngine.isReady()
        ) {
            val shizukuRes = shizukuEngine.listDirectory(norm, showHidden)
            if (shizukuRes.accessState == DirectoryAccessState.ACCESSIBLE && shizukuRes.items.isNotEmpty()) {
                shizukuRes
            } else {
                posixEngine.listDirectory(norm, showHidden)
            }
        } else {
            val local = posixEngine.listDirectory(norm, showHidden)
            if (local.accessState == DirectoryAccessState.ACCESSIBLE) {
                local
            } else if (safEngine.hasGrantCovering(norm)) {
                safEngine.listDirectory(norm, showHidden)
            } else {
                local
            }
        }

        val enriched = decorateAppLabels(rawListing, roots)
        if (enriched.accessState == DirectoryAccessState.ACCESSIBLE ||
            enriched.accessState == DirectoryAccessState.PARTIAL_SAF_ACCESS
        ) {
            val dirMtime = if (enriched.backend == StorageBackend.LOCAL_POSIX ||
                enriched.backend == StorageBackend.SD_CARD
            ) {
                runCatching { java.io.File(norm).lastModified() }.getOrDefault(0L)
            } else {
                0L
            }
            directoryCache.put(
                norm,
                CachedDir(
                    listing = enriched,
                    showHidden = showHidden,
                    dirLastModifiedMs = dirMtime,
                    cachedAtMs = System.currentTimeMillis()
                )
            )
        }
        return enriched
    }

    override suspend fun stat(path: String): FileNode? {
        val norm = PathRouter.normalize(path)
        val engine = resolveReadEngine(norm)
        return engine.stat(norm)
    }

    override suspend fun mkdirs(path: String): Result<Unit> {
        val norm = PathRouter.normalize(path)
        val res = resolveWriteEngine(norm).mkdirs(norm)
        if (res.isSuccess) invalidateCache(norm)
        return res
    }

    override suspend fun createFile(path: String): Result<Unit> {
        val norm = PathRouter.normalize(path)
        val res = resolveWriteEngine(norm).createFile(norm)
        if (res.isSuccess) invalidateCache(norm)
        return res
    }

    override suspend fun rename(path: String, newName: String): Result<String> {
        val norm = PathRouter.normalize(path)
        val res = resolveWriteEngine(norm).rename(norm, newName)
        if (res.isSuccess) invalidateCache(norm)
        return res
    }

    override suspend fun delete(path: String): Result<Unit> {
        val norm = PathRouter.normalize(path)
        val res = resolveWriteEngine(norm).delete(norm)
        if (res.isSuccess) invalidateCache(norm)
        return res
    }

    override suspend fun copy(
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> {
        val normSrc = PathRouter.normalize(sourcePath)
        val normDstDir = PathRouter.normalize(destDirPath)
        val srcEngine = resolveReadEngine(normSrc)
        val dstEngine = resolveWriteEngine(normDstDir)

        val result = if (srcEngine === dstEngine) {
            srcEngine.copy(normSrc, normDstDir, targetName, onProgress)
        } else {
            crossEngineCopy(srcEngine, dstEngine, normSrc, normDstDir, targetName, onProgress)
        }
        if (result.isSuccess) invalidateCache(normDstDir)
        return result
    }

    override suspend fun move(
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> {
        val normSrc = PathRouter.normalize(sourcePath)
        val normDstDir = PathRouter.normalize(destDirPath)
        val srcEngine = resolveWriteEngine(normSrc)
        val dstEngine = resolveWriteEngine(normDstDir)

        val result = if (srcEngine === dstEngine) {
            srcEngine.move(normSrc, normDstDir, targetName, onProgress)
        } else {
            runCatching {
                val copied = crossEngineCopy(
                    srcEngine,
                    dstEngine,
                    normSrc,
                    normDstDir,
                    targetName,
                    onProgress
                ).getOrThrow()
                srcEngine.delete(normSrc).getOrThrow()
                copied
            }
        }
        if (result.isSuccess) {
            invalidateCache(normSrc)
            invalidateCache(normDstDir)
        }
        return result
    }

    override suspend fun search(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int
    ): List<FileNode> {
        val norm = PathRouter.normalize(rootPath)
        val engine = resolveReadEngine(norm)
        return engine.search(norm, query, showHidden, maxResults)
    }

    fun canIncludeRestrictedInSearch(rootPath: String): Boolean {
        if (!shizukuEngine.isReady()) return false
        return FastFileSearchEngine.restrictedSubRootsUnder(rootPath, allowedRootsProvider()).isNotEmpty()
    }

    fun searchStreaming(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        filter: FileSearchFilter = FileSearchFilter(),
        tagsByPath: Map<String, Set<FinderTagColor>> = emptyMap(),
        includeRestrictedApps: Boolean = false,
        maxResults: Int = 500
    ): Flow<FastSearchProgress> {
        return FastFileSearchEngine.searchStreaming(
            context = context,
            rootPath = rootPath,
            query = query,
            showHidden = showHidden,
            filter = filter,
            tagsByPath = tagsByPath,
            allowedRoots = allowedRootsProvider(),
            shizukuEngine = shizukuEngine,
            safEngine = safEngine,
            includeRestrictedApps = includeRestrictedApps,
            appLabelLookup = appLabelLookup,
            maxResults = maxResults
        )
    }

    override suspend fun readTextChunk(path: String, offset: Long, maxBytes: Int): Result<TextChunk> {
        val norm = PathRouter.normalize(path)
        return resolveReadEngine(norm).readTextChunk(norm, offset, maxBytes)
    }

    override suspend fun openInputStream(path: String): Result<InputStream> {
        val norm = PathRouter.normalize(path)
        return resolveReadEngine(norm).openInputStream(norm)
    }

    override suspend fun openOutputStream(path: String): Result<OutputStream> {
        val norm = PathRouter.normalize(path)
        return resolveWriteEngine(norm).openOutputStream(norm)
    }

    override suspend fun calculateSize(path: String): Long {
        val norm = PathRouter.normalize(path)
        return resolveReadEngine(norm).calculateSize(norm)
    }

    override suspend fun computeChecksums(path: String): Result<ChecksumResult> {
        val norm = PathRouter.normalize(path)
        return resolveReadEngine(norm).computeChecksums(norm)
    }

    private suspend fun listRestrictedDirectory(
        norm: String,
        showHidden: Boolean,
        roots: List<String>
    ): DirectoryListing {
        // Priority 1: Shizuku UserService (if installed & authorized) -> full native-speed access
        if (shizukuEngine.isReady()) {
            val shizukuRes = shizukuEngine.listDirectory(norm, showHidden)
            if (shizukuRes.accessState == DirectoryAccessState.ACCESSIBLE) return shizukuRes
        }

        // Priority 2: SAF persisted grant (direct folder OR aggregated per-app grants) -> works without Shizuku!
        if (safEngine.hasGrantCovering(norm)) {
            return safEngine.listDirectory(norm, showHidden)
        }

        // Priority 3: Own app's folder under Android/data/<ownPkg> is always natively accessible
        val ownPkg = context.packageName
        if (PathRouter.extractAppPackageName(norm, roots) == ownPkg && posixEngine.isDirectlyReadable(norm)) {
            return posixEngine.listDirectory(norm, showHidden)
        }

        // Priority 4: On /Android/data or /Android/obb root, merge any individually granted SAF app folders
        // plus our own app's data folder so the user immediately sees everything accessible without Shizuku!
        if (PathRouter.isAndroidDataOrObbRoot(norm, roots)) {
            val safChildren = safEngine.getGrantedDirectChildren(norm).toMutableList()
            val ownDirPath = "$norm/$ownPkg"
            if (safChildren.none { it.path == ownDirPath }) {
                posixEngine.stat(ownDirPath)?.let { safChildren.add(it) }
            }
            if (safChildren.isNotEmpty()) {
                return DirectoryListing(
                    path = norm,
                    items = safChildren,
                    accessState = DirectoryAccessState.PARTIAL_SAF_ACCESS,
                    backend = StorageBackend.SAF_DOCUMENT,
                    message = "当前已授权 ${safChildren.size} 个应用目录，可继续按应用授权或启用 Shizuku"
                )
            }
            return DirectoryListing(
                path = norm,
                items = emptyList(),
                accessState = DirectoryAccessState.NEEDS_RESTRICTED_ACCESS,
                backend = StorageBackend.SAF_DOCUMENT
            )
        }

        // Priority 5: Try direct read in case this ROM permits the specific subpath
        if (posixEngine.isDirectlyReadable(norm)) {
            return posixEngine.listDirectory(norm, showHidden)
        }

        return DirectoryListing(
            path = norm,
            items = emptyList(),
            accessState = DirectoryAccessState.NEEDS_RESTRICTED_ACCESS,
            backend = StorageBackend.SAF_DOCUMENT
        )
    }

    private fun isRestrictedOnCurrentOs(path: String, roots: List<String>): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return PathRouter.isRestrictedAndroidPath(path, roots)
    }

    private fun resolveReadEngine(path: String): FileEngine {
        val roots = allowedRootsProvider()
        if (isRestrictedOnCurrentOs(path, roots)) {
            if (shizukuEngine.isReady()) return shizukuEngine
            if (safEngine.hasGrantCovering(path)) return safEngine
            if (PathRouter.extractAppPackageName(path, roots) == context.packageName) return posixEngine
            return posixEngine
        }
        return if (posixEngine.isDirectlyReadable(path) || java.io.File(path).canRead()) {
            posixEngine
        } else if (safEngine.hasGrantCovering(path)) {
            safEngine
        } else {
            posixEngine
        }
    }

    private fun resolveWriteEngine(path: String): FileEngine {
        val roots = allowedRootsProvider()
        if (isRestrictedOnCurrentOs(path, roots)) {
            if (shizukuEngine.isReady()) return shizukuEngine
            if (safEngine.hasGrantCovering(path)) return safEngine
            if (PathRouter.extractAppPackageName(path, roots) == context.packageName) return posixEngine
            return safEngine
        }
        val parentDir = if (java.io.File(path).isDirectory) path else path.substringBeforeLast('/', path)
        return if (posixEngine.isDirectlyWritable(parentDir)) {
            posixEngine
        } else if (safEngine.hasGrantCovering(path)) {
            safEngine
        } else {
            posixEngine
        }
    }

    private suspend fun crossEngineCopy(
        srcEngine: FileEngine,
        dstEngine: FileEngine,
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val srcNode = srcEngine.stat(sourcePath) ?: throw IOException("源文件不存在")
            val existing = dstEngine.listDirectory(destDirPath, showHidden = true).items.map { it.name }.toSet()
            val finalName = PathRouter.generateNonConflictingName(
                existing,
                targetName ?: srcNode.name,
                srcNode.isDirectory
            )
            val dstPath = PathRouter.resolveChild(destDirPath, finalName)
            copyCrossRecursive(srcEngine, dstEngine, srcNode, dstPath, onProgress)
            dstPath
        }
    }

    private suspend fun copyCrossRecursive(
        srcEngine: FileEngine,
        dstEngine: FileEngine,
        srcNode: FileNode,
        dstPath: String,
        onProgress: TransferProgressCallback?
    ) {
        if (!srcNode.isDirectory) {
            srcEngine.openInputStream(srcNode.path).getOrThrow().use { input ->
                dstEngine.openOutputStream(dstPath).getOrThrow().use { output ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        onProgress?.invoke(n.toLong(), srcNode.name)
                    }
                }
            }
        } else {
            dstEngine.mkdirs(dstPath).getOrThrow()
            val children = srcEngine.listDirectory(srcNode.path, showHidden = true).items
            for (child in children) {
                copyCrossRecursive(
                    srcEngine,
                    dstEngine,
                    child,
                    PathRouter.resolveChild(dstPath, child.name),
                    onProgress
                )
            }
        }
    }

    private fun decorateAppLabels(listing: DirectoryListing, roots: List<String>): DirectoryListing {
        if (!PathRouter.isAndroidDataOrObbRoot(listing.path, roots)) return listing
        val decorated = listing.items.map { node ->
            if (node.isDirectory && node.appLabel == null) {
                val label = appLabelLookup(node.name)
                if (label != null) node.copy(appLabel = label) else node
            } else {
                node
            }
        }
        return listing.copy(items = decorated)
    }
}
