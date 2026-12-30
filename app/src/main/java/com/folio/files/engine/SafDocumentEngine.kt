package com.folio.files.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * High-performance Storage Access Framework (SAF) engine using single-projection
 * ContentResolver queries (orders of magnitude faster than DocumentFile.listFiles()).
 *
 * Powers two critical use cases without needing Shizuku or Root:
 * 1. Direct or per-app SAF access to /Android/data and /Android/obb (including aggregating
 *    individually granted package subdirectories into a unified virtual /Android/data view).
 * 2. Reliable write fallback for removable SD cards on strict OEM ROMs.
 */
class SafDocumentEngine(
    private val context: Context,
    private val primaryRoot: String = PathRouter.DEFAULT_PRIMARY_ROOT
) : FileEngine {

    private data class TreeGrant(
        val treeUri: Uri,
        val treeDocId: String,
        val rootPath: String
    )

    private val resolver get() = context.contentResolver

    fun persistTreeGrant(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                // Ignore if permission isn't persistable
            }
        }
    }

    fun getGrantedPaths(): Set<String> = loadGrants().map { it.rootPath }.toSet()

    fun hasGrantCovering(path: String): Boolean = findBestGrant(path) != null

    /**
     * Returns granted child directories directly inside `parentPath` (e.g., individual
     * granted app folders inside /Android/data even if /Android/data itself wasn't granted).
     */
    fun getGrantedDirectChildren(parentPath: String): List<FileNode> {
        val normParent = PathRouter.normalize(parentPath)
        val prefix = "$normParent/"
        val grants = loadGrants()
        val seen = HashSet<String>()
        val result = ArrayList<FileNode>()
        for (grant in grants) {
            if (grant.rootPath.startsWith(prefix)) {
                val remainder = grant.rootPath.removePrefix(prefix)
                val firstSegment = remainder.substringBefore('/')
                if (firstSegment.isNotBlank() && seen.add(firstSegment)) {
                    val childPath = "$normParent/$firstSegment"
                    val lastMod = querySingleModified(grant.treeUri, grant.treeDocId)
                    result.add(
                        FileNode(
                            path = childPath,
                            name = firstSegment,
                            parentPath = normParent,
                            isDirectory = true,
                            size = -1L,
                            lastModified = lastMod,
                            extension = "",
                            isHidden = firstSegment.startsWith("."),
                            backend = StorageBackend.SAF_DOCUMENT
                        )
                    )
                }
            }
        }
        return result
    }

    /**
     * Builds an ACTION_OPEN_DOCUMENT_TREE intent pre-positioned at [targetPath]
     * (e.g. /storage/emulated/0/Android/data/com.tencent.mm or an SD card root).
     */
    fun buildOpenDocumentTreeIntent(targetPath: String): Intent {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        val docId = PathRouter.toExternalStorageDocumentId(targetPath, primaryRoot)
        if (docId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val initialUri = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, docId)
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
        }
        return intent
    }

    override suspend fun listDirectory(path: String, showHidden: Boolean): DirectoryListing =
        withContext(Dispatchers.IO) {
            val normalized = PathRouter.normalize(path)
            val grant = findBestGrant(normalized)
            if (grant == null) {
                // Check if individual child folders (e.g. specific app packages in Android/data) are granted
                val virtualChildren = getGrantedDirectChildren(normalized)
                return@withContext if (virtualChildren.isNotEmpty()) {
                    DirectoryListing(
                        path = normalized,
                        items = virtualChildren,
                        accessState = DirectoryAccessState.PARTIAL_SAF_ACCESS,
                        backend = StorageBackend.SAF_DOCUMENT,
                        message = "已显示 ${virtualChildren.size} 个已单独授权的应用目录"
                    )
                } else {
                    DirectoryListing(
                        path = normalized,
                        items = emptyList(),
                        accessState = DirectoryAccessState.NEEDS_RESTRICTED_ACCESS,
                        backend = StorageBackend.SAF_DOCUMENT,
                        message = "需要授权访问该目录"
                    )
                }
            }

            val targetDocId = toDocId(grant, normalized)
                ?: return@withContext DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.ERROR,
                    backend = StorageBackend.SAF_DOCUMENT,
                    message = "无法定位 SAF 文档路径"
                )

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(grant.treeUri, targetDocId)
            val items = ArrayList<FileNode>(64)
            try {
                resolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        coroutineContext.ensureActive()
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
                        if (name.isNullOrEmpty()) continue
                        val hidden = name.startsWith(".")
                        if (!showHidden && hidden) continue
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                        val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        val size = if (!isDir && sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                        val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        items.add(
                            FileNode(
                                path = PathRouter.resolveChild(normalized, name),
                                name = name,
                                parentPath = normalized,
                                isDirectory = isDir,
                                size = size,
                                lastModified = mod,
                                extension = PathRouter.extensionOf(name, isDir),
                                isHidden = hidden,
                                backend = StorageBackend.SAF_DOCUMENT
                            )
                        )
                    }
                }
                DirectoryListing(
                    path = normalized,
                    items = items,
                    accessState = DirectoryAccessState.ACCESSIBLE,
                    backend = StorageBackend.SAF_DOCUMENT
                )
            } catch (e: Exception) {
                DirectoryListing(
                    path = normalized,
                    items = emptyList(),
                    accessState = DirectoryAccessState.ERROR,
                    backend = StorageBackend.SAF_DOCUMENT,
                    message = e.message ?: "SAF 目录读取失败"
                )
            }
        }

    override suspend fun stat(path: String): FileNode? = withContext(Dispatchers.IO) {
        val normalized = PathRouter.normalize(path)
        val grant = findBestGrant(normalized) ?: return@withContext null
        val docId = toDocId(grant, normalized) ?: return@withContext null
        val docUri = DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, docId)
        try {
            resolver.query(docUri, PROJECTION, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@withContext null
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else normalized.substringAfterLast('/')
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val size = if (!isDir && sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                FileNode(
                    path = normalized,
                    name = name ?: normalized.substringAfterLast('/'),
                    parentPath = normalized.substringBeforeLast('/', ""),
                    isDirectory = isDir,
                    size = size,
                    lastModified = mod,
                    extension = PathRouter.extensionOf(name.orEmpty(), isDir),
                    isHidden = name?.startsWith(".") == true,
                    backend = StorageBackend.SAF_DOCUMENT
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun mkdirs(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = PathRouter.normalize(path)
            val grant = findBestGrant(normalized) ?: throw IOException("没有该路径的 SAF 写入权限")
            ensureDirectoryChain(grant, normalized)
            Unit
        }
    }

    override suspend fun createFile(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = PathRouter.normalize(path)
            val grant = findBestGrant(normalized) ?: throw IOException("没有该路径的 SAF 写入权限")
            val parentPath = normalized.substringBeforeLast('/')
            val name = normalized.substringAfterLast('/')
            val parentUri = ensureDirectoryChain(grant, parentPath)
            val mime = guessMimeType(name)
            DocumentsContract.createDocument(resolver, parentUri, mime, name)
                ?: throw IOException("创建文件失败")
            Unit
        }
    }

    override suspend fun rename(path: String, newName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = PathRouter.normalize(path)
            val grant = findBestGrant(normalized) ?: throw IOException("没有 SAF 权限")
            val docId = toDocId(grant, normalized) ?: throw IOException("路径映射失败")
            val docUri = DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, docId)
            val trimmed = newName.trim()
            DocumentsContract.renameDocument(resolver, docUri, trimmed)
                ?: throw IOException("重命名失败")
            val parent = normalized.substringBeforeLast('/')
            "$parent/$trimmed"
        }
    }

    override suspend fun delete(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = PathRouter.normalize(path)
            val grant = findBestGrant(normalized) ?: throw IOException("没有 SAF 权限")
            val docId = toDocId(grant, normalized) ?: throw IOException("路径映射失败")
            val docUri = DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, docId)
            if (!DocumentsContract.deleteDocument(resolver, docUri)) {
                throw IOException("删除失败")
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
            val srcNode = stat(sourcePath) ?: throw IOException("源文件不存在")
            val desiredName = targetName ?: srcNode.name
            val existing = listDirectory(destDirPath, showHidden = true).items.map { it.name }.toSet()
            val finalName = PathRouter.generateNonConflictingName(existing, desiredName, srcNode.isDirectory)
            val targetPath = PathRouter.resolveChild(destDirPath, finalName)
            copyRecursiveInternal(srcNode, targetPath, onProgress)
            targetPath
        }
    }

    override suspend fun move(
        sourcePath: String,
        destDirPath: String,
        targetName: String?,
        onProgress: TransferProgressCallback?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val copied = copy(sourcePath, destDirPath, targetName, onProgress).getOrThrow()
            delete(sourcePath).getOrThrow()
            copied
        }
    }

    override suspend fun search(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int
    ): List<FileNode> = withContext(Dispatchers.IO) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return@withContext emptyList()
        val results = ArrayList<FileNode>()
        val queue = ArrayDeque<String>()
        queue.add(PathRouter.normalize(rootPath))

        while (queue.isNotEmpty() && results.size < maxResults) {
            coroutineContext.ensureActive()
            val current = queue.removeFirst()
            val listing = listDirectory(current, showHidden)
            for (node in listing.items) {
                if (results.size >= maxResults) break
                if (node.name.lowercase().contains(needle)) {
                    results.add(node)
                }
                if (node.isDirectory) {
                    queue.addLast(node.path)
                }
            }
        }
        results
    }

    override suspend fun readTextChunk(path: String, offset: Long, maxBytes: Int): Result<TextChunk> =
        withContext(Dispatchers.IO) {
            runCatching {
                val node = stat(path)
                val total = node?.size?.takeIf { it >= 0L } ?: 0L
                val stream = openInputStream(path).getOrThrow()
                stream.use { input ->
                    var skipped = 0L
                    while (skipped < offset) {
                        val s = input.skip(offset - skipped)
                        if (s <= 0L) break
                        skipped += s
                    }
                    val buf = ByteArray(maxBytes)
                    var readTotal = 0
                    while (readTotal < maxBytes) {
                        val n = input.read(buf, readTotal, maxBytes - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    val nextOff = offset + readTotal
                    TextChunk(
                        text = String(buf, 0, readTotal, StandardCharsets.UTF_8),
                        nextOffset = nextOff,
                        totalBytes = maxOf(total, nextOff),
                        hasMore = if (total > 0L) nextOff < total else readTotal == maxBytes
                    )
                }
            }
        }

    override suspend fun openInputStream(path: String): Result<InputStream> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = PathRouter.normalize(path)
            val grant = findBestGrant(normalized) ?: throw IOException("没有 SAF 读取权限")
            val docId = toDocId(grant, normalized) ?: throw IOException("路径映射失败")
            val docUri = DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, docId)
            resolver.openInputStream(docUri) ?: throw IOException("无法打开输入流")
        }
    }

    override suspend fun openOutputStream(path: String): Result<OutputStream> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = PathRouter.normalize(path)
            val grant = findBestGrant(normalized) ?: throw IOException("没有 SAF 写入权限")
            val docId = toDocId(grant, normalized) ?: throw IOException("路径映射失败")
            val existingUri = DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, docId)
            val targetUri = if (documentExists(existingUri)) {
                existingUri
            } else {
                val parentPath = normalized.substringBeforeLast('/')
                val fileName = normalized.substringAfterLast('/')
                val parentUri = ensureDirectoryChain(grant, parentPath)
                DocumentsContract.createDocument(resolver, parentUri, guessMimeType(fileName), fileName)
                    ?: throw IOException("无法创建目标 SAF 文件")
            }
            resolver.openOutputStream(targetUri, "wt")
                ?: resolver.openOutputStream(targetUri)
                ?: throw IOException("无法打开输出流")
        }
    }

    override suspend fun calculateSize(path: String): Long = withContext(Dispatchers.IO) {
        val node = stat(path) ?: return@withContext 0L
        if (!node.isDirectory) return@withContext node.size.coerceAtLeast(0L)
        var total = 0L
        val queue = ArrayDeque<String>()
        queue.add(node.path)
        while (queue.isNotEmpty()) {
            coroutineContext.ensureActive()
            val dir = queue.removeFirst()
            for (child in listDirectory(dir, showHidden = true).items) {
                if (child.isDirectory) queue.addLast(child.path)
                else total += child.size.coerceAtLeast(0L)
            }
        }
        total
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

    private suspend fun copyRecursiveInternal(
        src: FileNode,
        targetPath: String,
        onProgress: TransferProgressCallback?
    ) {
        if (!src.isDirectory) {
            openInputStream(src.path).getOrThrow().use { input ->
                openOutputStream(targetPath).getOrThrow().use { output ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        onProgress?.invoke(n.toLong(), src.name)
                    }
                }
            }
        } else {
            mkdirs(targetPath).getOrThrow()
            val children = listDirectory(src.path, showHidden = true).items
            for (child in children) {
                copyRecursiveInternal(child, PathRouter.resolveChild(targetPath, child.name), onProgress)
            }
        }
    }

    private fun loadGrants(): List<TreeGrant> {
        val persisted = resolver.persistedUriPermissions
        val grants = ArrayList<TreeGrant>(persisted.size)
        for (perm in persisted) {
            if (!perm.isReadPermission) continue
            val uri = perm.uri
            if (uri.authority != EXTERNAL_STORAGE_AUTHORITY) continue
            val treeDocId = try {
                DocumentsContract.getTreeDocumentId(uri)
            } catch (_: Exception) {
                continue
            }
            val path = PathRouter.fromExternalStorageDocumentId(treeDocId, primaryRoot) ?: continue
            grants.add(TreeGrant(treeUri = uri, treeDocId = treeDocId, rootPath = path))
        }
        return grants
    }

    private fun findBestGrant(path: String): TreeGrant? {
        val norm = PathRouter.normalize(path)
        return loadGrants()
            .sortedByDescending { it.rootPath.length }
            .firstOrNull { grant ->
                norm == grant.rootPath || norm.startsWith("${grant.rootPath}/")
            }
    }

    private fun toDocId(grant: TreeGrant, path: String): String? {
        val norm = PathRouter.normalize(path)
        if (norm == grant.rootPath) return grant.treeDocId
        if (!norm.startsWith("${grant.rootPath}/")) return null
        val rel = norm.removePrefix("${grant.rootPath}/")
        return if (grant.treeDocId.endsWith(":")) {
            "${grant.treeDocId}$rel"
        } else {
            "${grant.treeDocId}/$rel"
        }
    }

    private fun ensureDirectoryChain(grant: TreeGrant, targetDirPath: String): Uri {
        val norm = PathRouter.normalize(targetDirPath)
        if (norm == grant.rootPath) {
            return DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, grant.treeDocId)
        }
        val rel = norm.removePrefix("${grant.rootPath}/")
        var currentPath = grant.rootPath
        var currentUri = DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, grant.treeDocId)
        for (part in rel.split('/')) {
            if (part.isEmpty()) continue
            val nextPath = "$currentPath/$part"
            val nextDocId = toDocId(grant, nextPath) ?: throw IOException("无法构建子目录路径")
            val nextUri = DocumentsContract.buildDocumentUriUsingTree(grant.treeUri, nextDocId)
            currentUri = if (documentExists(nextUri)) {
                nextUri
            } else {
                DocumentsContract.createDocument(
                    resolver,
                    currentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    part
                ) ?: throw IOException("无法创建目录: $part")
            }
            currentPath = nextPath
        }
        return currentUri
    }

    private fun documentExists(uri: Uri): Boolean {
        return try {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { it.moveToFirst() } == true
        } catch (_: Exception) {
            false
        }
    }

    private fun querySingleModified(treeUri: Uri, docId: String): Long {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return try {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
                } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun guessMimeType(fileName: String): String {
        val ext = PathRouter.extensionOf(fileName, false)
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

        private val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
    }
}
