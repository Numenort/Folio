package com.folio.files.engine

import androidx.compose.runtime.Immutable
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class ContentLineMatch(
    val lineNumber: Int,
    val lineText: String,
    val matchStart: Int,
    val matchEnd: Int
)

@Immutable
data class ContentSearchFileResult(
    val node: FileNode,
    val totalHits: Int,
    val snippets: List<ContentLineMatch>
)

@Immutable
data class ContentSearchState(
    val query: String = "",
    val caseSensitive: Boolean = false,
    val useRegex: Boolean = false,
    val isSearching: Boolean = false,
    val scannedFiles: Int = 0,
    val results: List<ContentSearchFileResult> = emptyList(),
    val error: String? = null
)

/**
 * High-speed pure-JDK streaming text content search (Grep) engine.
 * - Skips binary formats, symlinks, and `.FolioTrash` automatically.
 * - Probes unknown extensions' first 2 KB for NUL bytes to avoid wasting I/O on binary blobs.
 * - Runs 4-way parallel coroutine workers and emits progressive match updates.
 */
object ContentSearchEngine {

    private const val MAX_FILE_BYTES = 8L * 1024L * 1024L // 8 MB safety ceiling per file
    private const val MAX_LINE_PREVIEW_CHARS = 180

    private val KNOWN_BINARY_EXTS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "ico", "raw", "dng",
        "mp4", "mkv", "mov", "avi", "webm", "flv", "3gp", "ts", "m4v",
        "mp3", "wav", "flac", "aac", "ogg", "opus", "m4a", "wma",
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "apk", "aab", "dex", "so", "o", "jar", "class",
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "db", "sqlite", "bin", "iso", "dmg", "exe", "dll"
    )

    fun searchContent(
        rootPath: String,
        query: String,
        showHidden: Boolean = false,
        caseSensitive: Boolean = false,
        useRegex: Boolean = false,
        maxFileResults: Int = 120,
        maxSnippetsPerFile: Int = 5
    ): Flow<ContentSearchState> = channelFlow {
        val needle = query.trim()
        if (needle.isEmpty()) {
            send(ContentSearchState(query = query, caseSensitive = caseSensitive, useRegex = useRegex))
            return@channelFlow
        }

        val regex: Regex? = if (useRegex) {
            val res = runCatching {
                val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                Regex(needle, opts)
            }
            if (res.isFailure) {
                send(
                    ContentSearchState(
                        query = query,
                        caseSensitive = caseSensitive,
                        useRegex = useRegex,
                        isSearching = false,
                        error = "正则表达式无效：${res.exceptionOrNull()?.message}"
                    )
                )
                return@channelFlow
            }
            res.getOrNull()
        } else null

        send(
            ContentSearchState(
                query = query,
                caseSensitive = caseSensitive,
                useRegex = useRegex,
                isSearching = true
            )
        )

        val candidates = ArrayList<FileNode>(128)
        val root = Paths.get(PathRouter.normalize(rootPath))
        val ctx = currentCoroutineContext()

        if (Files.exists(root) && Files.isDirectory(root)) {
            try {
                Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        ctx.ensureActive()
                        if (attrs.isSymbolicLink) return FileVisitResult.SKIP_SUBTREE
                        val name = dir.fileName?.toString().orEmpty()
                        if (name == TrashManager.TRASH_DIR_NAME) return FileVisitResult.SKIP_SUBTREE
                        if (dir != root && !showHidden && name.startsWith(".")) {
                            return FileVisitResult.SKIP_SUBTREE
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        ctx.ensureActive()
                        if (attrs.isSymbolicLink) return FileVisitResult.CONTINUE
                        val sz = attrs.size()
                        if (sz <= 0L || sz > MAX_FILE_BYTES) return FileVisitResult.CONTINUE
                        val name = file.fileName?.toString() ?: return FileVisitResult.CONTINUE
                        if (!showHidden && name.startsWith(".")) return FileVisitResult.CONTINUE
                        val ext = PathRouter.extensionOf(name, false)
                        if (ext in KNOWN_BINARY_EXTS) return FileVisitResult.CONTINUE

                        candidates.add(
                            FileNode(
                                path = file.toString(),
                                name = name,
                                parentPath = file.parent?.toString().orEmpty(),
                                isDirectory = false,
                                size = sz,
                                lastModified = attrs.lastModifiedTime().toMillis(),
                                extension = ext,
                                isHidden = name.startsWith("."),
                                backend = StorageBackend.LOCAL_POSIX
                            )
                        )
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult =
                        FileVisitResult.CONTINUE
                })
            } catch (_: Exception) {
                // Keep discovered candidates
            }
        }

        val matches = Collections.synchronizedList(ArrayList<ContentSearchFileResult>())
        val scanned = AtomicInteger(0)
        val sem = Semaphore(4)
        var lastEmitMs = 0L

        coroutineScope {
            candidates.map { node ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        currentCoroutineContext().ensureActive()
                        if (matches.size >= maxFileResults) return@withPermit
                        val hit = scanSingleFile(
                            node = node,
                            needle = needle,
                            caseSensitive = caseSensitive,
                            regex = regex,
                            maxSnippets = maxSnippetsPerFile
                        )
                        val count = scanned.incrementAndGet()
                        if (hit != null && matches.size < maxFileResults) {
                            matches.add(hit)
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 160L) {
                            lastEmitMs = now
                            val snapshot = synchronized(matches) {
                                matches.sortedByDescending { it.totalHits }
                            }
                            trySend(
                                ContentSearchState(
                                    query = query,
                                    caseSensitive = caseSensitive,
                                    useRegex = useRegex,
                                    isSearching = true,
                                    scannedFiles = count,
                                    results = snapshot
                                )
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        val finalResults = synchronized(matches) {
            matches.sortedWith(
                compareByDescending<ContentSearchFileResult> { it.totalHits }
                    .thenComparator { a, b -> NaturalSortComparator.compareNatural(a.node.name, b.node.name) }
            )
        }
        send(
            ContentSearchState(
                query = query,
                caseSensitive = caseSensitive,
                useRegex = useRegex,
                isSearching = false,
                scannedFiles = scanned.get(),
                results = finalResults
            )
        )
    }.flowOn(Dispatchers.IO)

    private fun scanSingleFile(
        node: FileNode,
        needle: String,
        caseSensitive: Boolean,
        regex: Regex?,
        maxSnippets: Int
    ): ContentSearchFileResult? {
        val file = File(node.path)
        if (!file.canRead()) return null

        // For unknown extensions, probe first 2 KB for NUL bytes to skip binary files fast
        if (!FileCategory.isTextPreviewable(node.extension)) {
            if (!looksLikeTextFile(file)) return null
        }

        var totalHits = 0
        val snippets = ArrayList<ContentLineMatch>(maxSnippets)

        runCatching {
            BufferedReader(InputStreamReader(FileInputStream(file), StandardCharsets.UTF_8), 64 * 1024).use { reader ->
                var lineNum = 0
                while (true) {
                    val rawLine = reader.readLine() ?: break
                    lineNum++
                    val matchRange = findFirstMatch(rawLine, needle, caseSensitive, regex) ?: continue
                    totalHits++
                    if (snippets.size < maxSnippets) {
                        snippets.add(buildSnippet(lineNum, rawLine, matchRange.first, matchRange.last + 1))
                    }
                }
            }
        }

        return if (totalHits > 0) {
            ContentSearchFileResult(node = node, totalHits = totalHits, snippets = snippets)
        } else {
            null
        }
    }

    private fun findFirstMatch(
        line: String,
        needle: String,
        caseSensitive: Boolean,
        regex: Regex?
    ): IntRange? {
        return if (regex != null) {
            regex.find(line)?.range
        } else {
            val idx = line.indexOf(needle, ignoreCase = !caseSensitive)
            if (idx >= 0) idx until (idx + needle.length) else null
        }
    }

    private fun buildSnippet(lineNumber: Int, rawLine: String, start: Int, end: Int): ContentLineMatch {
        if (rawLine.length <= MAX_LINE_PREVIEW_CHARS) {
            val trimmedStart = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val adjStart = (start - trimmedStart).coerceAtLeast(0)
            val adjEnd = (end - trimmedStart).coerceIn(adjStart, (rawLine.length - trimmedStart).coerceAtLeast(0))
            return ContentLineMatch(
                lineNumber = lineNumber,
                lineText = rawLine.substring(trimmedStart),
                matchStart = adjStart,
                matchEnd = adjEnd
            )
        }
        val windowStart = (start - 40).coerceAtLeast(0)
        val windowEnd = minOf(rawLine.length, windowStart + MAX_LINE_PREVIEW_CHARS)
        val prefix = if (windowStart > 0) "…" else ""
        val suffix = if (windowEnd < rawLine.length) "…" else ""
        val slice = prefix + rawLine.substring(windowStart, windowEnd) + suffix
        val offset = prefix.length - windowStart
        return ContentLineMatch(
            lineNumber = lineNumber,
            lineText = slice,
            matchStart = (start + offset).coerceIn(0, slice.length),
            matchEnd = (end + offset).coerceIn(0, slice.length)
        )
    }

    private fun looksLikeTextFile(file: File): Boolean {
        return runCatching {
            val buf = ByteArray(2048)
            val n = FileInputStream(file).use { it.read(buf) }
            if (n <= 0) return false
            for (i in 0 until n) {
                if (buf[i] == 0.toByte()) return false
            }
            true
        }.getOrDefault(false)
    }
}
