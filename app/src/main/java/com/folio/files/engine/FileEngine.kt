package com.folio.files.engine

import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import java.io.InputStream
import java.io.OutputStream

data class DirectoryListing(
    val path: String,
    val items: List<FileNode>,
    val accessState: DirectoryAccessState = DirectoryAccessState.ACCESSIBLE,
    val backend: StorageBackend = StorageBackend.LOCAL_POSIX,
    val message: String? = null,
    val isFromCache: Boolean = false
)

data class TextChunk(
    val text: String,
    val nextOffset: Long,
    val totalBytes: Long,
    val hasMore: Boolean
)

data class ChecksumResult(
    val md5: String,
    val sha256: String
)

typealias TransferProgressCallback = (bytesDelta: Long, currentItem: String) -> Unit

interface FileEngine {
    suspend fun listDirectory(path: String, showHidden: Boolean): DirectoryListing
    suspend fun stat(path: String): FileNode?
    suspend fun mkdirs(path: String): Result<Unit>
    suspend fun createFile(path: String): Result<Unit>
    suspend fun rename(path: String, newName: String): Result<String>
    suspend fun delete(path: String): Result<Unit>
    suspend fun copy(
        sourcePath: String,
        destDirPath: String,
        targetName: String? = null,
        onProgress: TransferProgressCallback? = null
    ): Result<String>
    suspend fun move(
        sourcePath: String,
        destDirPath: String,
        targetName: String? = null,
        onProgress: TransferProgressCallback? = null
    ): Result<String>
    suspend fun search(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int = 250
    ): List<FileNode>
    suspend fun readTextChunk(path: String, offset: Long, maxBytes: Int = 128 * 1024): Result<TextChunk>
    suspend fun openInputStream(path: String): Result<InputStream>
    suspend fun openOutputStream(path: String): Result<OutputStream>
    suspend fun calculateSize(path: String): Long
    suspend fun computeChecksums(path: String): Result<ChecksumResult>
}
