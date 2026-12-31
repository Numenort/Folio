package com.folio.files.shizuku

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.annotation.Keep
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.lang.reflect.Method
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/**
 * Shizuku UserService running in a privileged shell (UID 2000) process.
 * Executes direct Java NIO file operations with zero shell-fork overhead.
 */
@Keep
class ShizukuFileService : IShizukuFileService.Stub {

    private val streamExecutor = Executors.newCachedThreadPool()
    private val subtreeSizeCache = ConcurrentHashMap<String, Long>()

    @Volatile
    private var activeTouchDownTimeMs = 0L
    @Volatile
    private var lastTouchEventTimeMs = 0L

    private val touchPointerProps = arrayOf(
        MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
    )
    private val touchPointerCoords = arrayOf(
        MotionEvent.PointerCoords().apply {
            pressure = 1.0f
            size = 1.0f
        }
    )
    private val touchLock = Any()

    @Volatile
    private var inputInjectorResolved = false
    @Volatile
    private var inputManagerInstance: Any? = null
    @Volatile
    private var injectInputEventMethod: Method? = null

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
            invalidateSizeCache(fromPath)
            invalidateSizeCache(toPath)
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun deleteRecursively(path: String): Boolean {
        val root = Paths.get(path)
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return true
        return try {
            val ok = if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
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
            if (ok) invalidateSizeCache(path)
            ok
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
            invalidateSizeCache(toPath)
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
            invalidateSizeCache(fromPath)
            invalidateSizeCache(toPath)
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
            invalidateSizeCache(path)
            ParcelFileDescriptor.open(file, mode)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Streams directory entries over a binary ParcelFileDescriptor pipe to completely avoid
     * Android's 1MB Binder transaction limit on massive folders (e.g. 20,000+ WeChat cache files).
     */
    override fun openDirectoryStream(path: String, showHidden: Boolean): ParcelFileDescriptor? {
        val dirPath = Paths.get(path)
        if (!Files.exists(dirPath) || !Files.isDirectory(dirPath)) return null
        return try {
            val pipe = ParcelFileDescriptor.createPipe()
            val readEnd = pipe[0]
            val writeEnd = pipe[1]
            streamExecutor.execute {
                try {
                    DataOutputStream(
                        BufferedOutputStream(
                            ParcelFileDescriptor.AutoCloseOutputStream(writeEnd),
                            64 * 1024
                        )
                    ).use { out ->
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
                                    out.writeByte(1)
                                    out.writeUTF(name)
                                    out.writeBoolean(isDir)
                                    out.writeLong(if (isDir) -1L else attrs.size())
                                    out.writeLong(attrs.lastModifiedTime().toMillis())
                                    out.writeBoolean(isSymlink)
                                } catch (_: Exception) {
                                    // Skip unreadable entry
                                }
                            }
                        }
                        out.writeByte(0) // EOF marker
                        out.flush()
                    }
                } catch (_: Exception) {
                    runCatching { writeEnd.close() }
                }
            }
            readEnd
        } catch (_: Exception) {
            null
        }
    }

    override fun invalidateSizeCache(path: String?) {
        if (path.isNullOrBlank()) {
            subtreeSizeCache.clear()
            return
        }
        val norm = path.trimEnd('/')
        val keys = subtreeSizeCache.keys.filter { key ->
            key == norm || key.startsWith("$norm/") || norm.startsWith("$key/")
        }
        for (k in keys) subtreeSizeCache.remove(k)
    }

    override fun calculateSize(path: String): Long {
        val norm = path.trimEnd('/')
        subtreeSizeCache[norm]?.let { return it }
        val root = Paths.get(norm)
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return 0L
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return runCatching { Files.size(root) }.getOrDefault(0L)
        }
        val stack = ArrayDeque<Pair<String, LongArray>>()
        var runningTotal = 0L
        try {
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isSymbolicLink) return FileVisitResult.SKIP_SUBTREE
                    stack.addLast(dir.toString().trimEnd('/') to longArrayOf(0L))
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!attrs.isSymbolicLink) {
                        val sz = attrs.size()
                        runningTotal += sz
                        if (stack.isNotEmpty()) {
                            stack.last().second[0] += sz
                        }
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                    if (stack.isNotEmpty()) {
                        val (dirPathStr, acc) = stack.removeLast()
                        subtreeSizeCache[dirPathStr] = acc[0]
                        if (stack.isNotEmpty()) {
                            stack.last().second[0] += acc[0]
                        }
                    }
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (_: Exception) {
            // Preserve partial total if any entry throws unexpectedly
        }
        val resolved = subtreeSizeCache[norm] ?: runningTotal
        if (resolved > 0L) {
            subtreeSizeCache[norm] = resolved
        }
        return resolved
    }

    override fun search(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int
    ): List<ShizukuFileEntry> {
        val root = Paths.get(rootPath)
        if (!Files.exists(root) || !Files.isDirectory(root)) return emptyList()
        val needle = query.trim().lowercase()
        val hasQuery = needle.isNotEmpty()
        val cap = maxResults.coerceIn(1, 500)
        val results = ArrayList<ShizukuFileEntry>(minOf(cap, 64))
        val queue = ArrayDeque<Path>(64)
        queue.addLast(root)

        try {
            while (queue.isNotEmpty() && results.size < cap) {
                val dir = queue.removeFirst()
                val dirStr = dir.toString()
                try {
                    Files.newDirectoryStream(dir).use { stream ->
                        for (child in stream) {
                            if (results.size >= cap) break
                            val name = child.fileName?.toString() ?: continue
                            if (name == ".FolioTrash" || name == ".folio_vault") continue
                            if (!showHidden && name.startsWith(".")) continue

                            val matches = !hasQuery || name.contains(needle, ignoreCase = true)
                            if (!matches && isLeafMediaExt(name)) continue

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
                                queue.addLast(child)
                            }
                            if (matches) {
                                results.add(
                                    ShizukuFileEntry(
                                        path = child.toString(),
                                        name = name,
                                        parentPath = dirStr,
                                        isDirectory = isDir,
                                        size = if (isDir) -1L else attrs.size(),
                                        lastModified = attrs.lastModifiedTime().toMillis(),
                                        isSymlink = false,
                                        childCount = -1
                                    )
                                )
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Skip unreadable directory
                }
            }
        } catch (_: Exception) {
            // Return whatever was collected before error
        }
        return results
    }

    private fun isLeafMediaExt(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot >= name.length - 1) return false
        return when (name.substring(dot + 1).lowercase()) {
            "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp",
            "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v",
            "mp3", "wav", "flac", "aac", "ogg", "opus", "m4a",
            "pdf", "apk", "zip", "rar", "7z", "nomedia", "exo", "so", "dex" -> true
            else -> false
        }
    }

    // --- Privileged Sub-Millisecond Input Injection (UID 2000, scrcpy-grade) ---

    private fun ensureInputInjector(): Pair<Any, Method>? {
        if (!inputInjectorResolved) {
            synchronized(this) {
                if (!inputInjectorResolved) {
                    val candidates = listOf(
                        "android.hardware.input.InputManagerGlobal", // Android 14+ (API 34/35)
                        "android.hardware.input.InputManager"        // Android 8 - 13
                    )
                    for (clsName in candidates) {
                        try {
                            val cls = Class.forName(clsName)
                            val getInst = cls.getMethod("getInstance")
                            val inst = getInst.invoke(null) ?: continue
                            val inject = cls.getMethod(
                                "injectInputEvent",
                                InputEvent::class.java,
                                Int::class.javaPrimitiveType
                            )
                            inputManagerInstance = inst
                            injectInputEventMethod = inject
                            break
                        } catch (_: Throwable) {
                            // Try next candidate
                        }
                    }
                    inputInjectorResolved = true
                }
            }
        }
        val inst = inputManagerInstance ?: return null
        val method = injectInputEventMethod ?: return null
        return inst to method
    }

    private fun dispatchInputEvent(event: InputEvent, mode: Int = 0): Boolean {
        val (inst, method) = ensureInputInjector() ?: return false
        return try {
            (method.invoke(inst, event, mode) as? Boolean) ?: true
        } catch (_: Throwable) {
            false
        }
    }

    private fun obtainFingerMotionEvent(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float): MotionEvent {
        synchronized(touchLock) {
            val coords = touchPointerCoords[0]
            coords.x = x
            coords.y = y
            coords.pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 1.0f
            coords.size = 1.0f
            return MotionEvent.obtain(
                downTime,
                eventTime,
                action,
                1,
                touchPointerProps,
                touchPointerCoords,
                0,
                0,
                1.0f,
                1.0f,
                0,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0
            )
        }
    }

    override fun injectTouchEvent(action: Int, x: Float, y: Float): Boolean {
        val rawNow = SystemClock.uptimeMillis()
        val now: Long
        val downTime: Long
        synchronized(touchLock) {
            if (action == MotionEvent.ACTION_DOWN) {
                activeTouchDownTimeMs = rawNow
                lastTouchEventTimeMs = rawNow
                downTime = rawNow
                now = rawNow
            } else {
                val curDown = activeTouchDownTimeMs
                downTime = if (curDown > 0L && rawNow - curDown < 60_000L) curDown else rawNow
                // Guarantee strictly non-decreasing event timestamps so Android VelocityTracker computes silky flings
                now = maxOf(rawNow, lastTouchEventTimeMs)
                lastTouchEventTimeMs = now
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    activeTouchDownTimeMs = 0L
                }
            }
        }
        val ev = obtainFingerMotionEvent(downTime, now, action, x, y)
        return try {
            dispatchInputEvent(ev, 0)
        } finally {
            ev.recycle()
        }
    }

    override fun injectSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Int): Boolean {
        val dur = durationMs.coerceIn(30, 2000)
        if (ensureInputInjector() != null) {
            val steps = (dur / 8).coerceIn(3, 45)
            val stepDelay = (dur / steps).toLong().coerceAtLeast(3L)
            val downTime = SystemClock.uptimeMillis()
            var ok = true
            try {
                val down = obtainFingerMotionEvent(downTime, downTime, MotionEvent.ACTION_DOWN, x1, y1)
                ok = dispatchInputEvent(down, 0)
                down.recycle()

                for (i in 1..steps) {
                    Thread.sleep(stepDelay)
                    val t = i.toFloat() / steps.toFloat()
                    val cx = x1 + (x2 - x1) * t
                    val cy = y1 + (y2 - y1) * t
                    val now = SystemClock.uptimeMillis()
                    val move = obtainFingerMotionEvent(downTime, now, MotionEvent.ACTION_MOVE, cx, cy)
                    dispatchInputEvent(move, 0)
                    move.recycle()
                }

                val upTime = SystemClock.uptimeMillis()
                val up = obtainFingerMotionEvent(downTime, upTime, MotionEvent.ACTION_UP, x2, y2)
                ok = dispatchInputEvent(up, 0) && ok
                up.recycle()
                return ok
            } catch (_: Throwable) {
                // Fall through to shell input command
            }
        }
        return runInputCommand(
            "swipe",
            x1.toInt().toString(),
            y1.toInt().toString(),
            x2.toInt().toString(),
            y2.toInt().toString(),
            dur.toString()
        )
    }

    override fun injectKeyEvent(keyCode: Int): Boolean {
        if (ensureInputInjector() != null) {
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(
                now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD
            )
            val up = KeyEvent(
                now, now + 12L, KeyEvent.ACTION_UP, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD
            )
            if (dispatchInputEvent(down, 0) && dispatchInputEvent(up, 0)) {
                return true
            }
        }
        return runInputCommand("keyevent", keyCode.toString(), "", "", "", "")
    }

    override fun runInputCommand(
        subcommand: String,
        arg1: String,
        arg2: String,
        arg3: String,
        arg4: String,
        arg5: String
    ): Boolean {
        val allowedSub = setOf("tap", "swipe", "keyevent", "text", "roll")
        if (subcommand !in allowedSub) return false
        val cmd = ArrayList<String>(8).apply {
            add("/system/bin/input")
            add(subcommand)
            listOf(arg1, arg2, arg3, arg4, arg5).forEach { a ->
                if (a.isNotEmpty()) add(a)
            }
        }
        return try {
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val finished = proc.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)
            finished && proc.exitValue() == 0
        } catch (_: Throwable) {
            false
        }
    }
}
