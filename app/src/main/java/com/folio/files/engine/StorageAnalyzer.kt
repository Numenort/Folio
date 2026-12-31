package com.folio.files.engine

import android.os.Build
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.DonutSlice
import com.folio.files.model.FileNode
import com.folio.files.model.StorageAnalysisState
import com.folio.files.model.StorageBackend
import com.folio.files.model.StorageUsageItem
import com.folio.files.model.StorageVolumeInfo
import com.folio.files.util.FileFormatters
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
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Pure geometry and slice-layout math for the interactive storage donut chart.
 * Kept pure so angle hit-testing and sweep normalization are 100% deterministic & unit-testable.
 */
object DonutChartMath {

    const val MAX_PRIMARY_SLICES = 7
    const val OTHERS_COLOR_INDEX = 7
    const val SYSTEM_COLOR_INDEX = 8
    const val SYSTEM_VIRTUAL_PATH = "__system_and_apps__"
    private const val MIN_SLICE_FRACTION_AFTER_TOP = 0.018f
    private const val MIN_VISIBLE_SWEEP_DEG = 3.5f

    data class RawEntry(
        val path: String,
        val name: String,
        val isDirectory: Boolean,
        val bytes: Long,
        val fileCount: Int = 0,
        val node: FileNode? = null,
        val isSystemVirtual: Boolean = false,
        val subtitleOverride: String? = null
    )

    fun buildChartData(entries: List<RawEntry>): Pair<List<DonutSlice>, List<StorageUsageItem>> {
        val sorted = entries.sortedWith(
            compareBy<RawEntry> { it.isSystemVirtual }
                .thenByDescending { it.bytes }
                .thenByDescending { it.isDirectory }
                .thenBy { it.name.lowercase() }
        )
        // Re-rank visual order by bytes descending (with system virtual naturally included in rank)
        val rankedRaw = entries.sortedWith(
            compareByDescending<RawEntry> { it.bytes }
                .thenBy { it.isSystemVirtual }
                .thenByDescending { it.isDirectory }
                .thenBy { it.name.lowercase() }
        )

        val totalBytes = rankedRaw.sumOf { it.bytes.coerceAtLeast(0L) }
        if (rankedRaw.isEmpty() || totalBytes <= 0L) {
            val zeroItems = rankedRaw.map { entry ->
                StorageUsageItem(
                    path = entry.path,
                    name = entry.name,
                    isDirectory = entry.isDirectory,
                    bytes = entry.bytes.coerceAtLeast(0L),
                    fraction = 0f,
                    colorIndex = if (entry.isSystemVirtual) SYSTEM_COLOR_INDEX else OTHERS_COLOR_INDEX,
                    fileCount = entry.fileCount,
                    node = entry.node,
                    isSystemVirtual = entry.isSystemVirtual,
                    subtitleOverride = entry.subtitleOverride
                )
            }
            return emptyList<DonutSlice>() to zeroItems
        }

        val systemEntry = sorted.firstOrNull { it.isSystemVirtual && it.bytes > 0L }
        val userEntries = rankedRaw.filterNot { it.isSystemVirtual }

        val primaryEntries = ArrayList<RawEntry>(MAX_PRIMARY_SLICES)
        val tailEntries = ArrayList<RawEntry>()

        for (entry in userEntries) {
            val safeBytes = entry.bytes.coerceAtLeast(0L)
            if (safeBytes == 0L) {
                tailEntries.add(entry)
                continue
            }
            val frac = safeBytes.toFloat() / totalBytes.toFloat()
            val canTakePrimary = primaryEntries.size < MAX_PRIMARY_SLICES &&
                (primaryEntries.size < 4 || frac >= MIN_SLICE_FRACTION_AFTER_TOP)
            if (canTakePrimary) {
                primaryEntries.add(entry)
            } else {
                tailEntries.add(entry)
            }
        }

        val nonZeroTail = tailEntries.filter { it.bytes > 0L }
        if (nonZeroTail.size == 1 && primaryEntries.size < MAX_PRIMARY_SLICES) {
            val single = nonZeroTail.first()
            primaryEntries.add(single)
            tailEntries.remove(single)
        }

        val primaryColorByPath = HashMap<String, Int>(primaryEntries.size)
        primaryEntries.forEachIndexed { idx, entry ->
            primaryColorByPath[entry.path] = idx % OTHERS_COLOR_INDEX
        }

        val rankedItems = rankedRaw.map { entry ->
            val safeBytes = entry.bytes.coerceAtLeast(0L)
            val colorIdx = when {
                entry.isSystemVirtual -> SYSTEM_COLOR_INDEX
                else -> primaryColorByPath[entry.path] ?: OTHERS_COLOR_INDEX
            }
            StorageUsageItem(
                path = entry.path,
                name = entry.name,
                isDirectory = entry.isDirectory,
                bytes = safeBytes,
                fraction = (safeBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f),
                colorIndex = colorIdx,
                fileCount = entry.fileCount,
                node = entry.node,
                isSystemVirtual = entry.isSystemVirtual,
                subtitleOverride = entry.subtitleOverride
            )
        }

        data class PreSlice(
            val id: String,
            val label: String,
            val path: String?,
            val isDirectory: Boolean,
            val bytes: Long,
            val fraction: Float,
            val colorIndex: Int,
            val isOthersGroup: Boolean,
            val othersCount: Int,
            val isSystemVirtual: Boolean,
            val node: FileNode?
        )

        val preSlices = ArrayList<PreSlice>(primaryEntries.size + 2)
        primaryEntries.forEachIndexed { idx, entry ->
            val safeBytes = entry.bytes.coerceAtLeast(0L)
            preSlices.add(
                PreSlice(
                    id = entry.path,
                    label = entry.node?.appLabel ?: entry.name,
                    path = entry.path,
                    isDirectory = entry.isDirectory,
                    bytes = safeBytes,
                    fraction = (safeBytes.toDouble() / totalBytes.toDouble()).toFloat(),
                    colorIndex = idx % OTHERS_COLOR_INDEX,
                    isOthersGroup = false,
                    othersCount = 0,
                    isSystemVirtual = false,
                    node = entry.node
                )
            )
        }

        val remainingNonZero = tailEntries.filter { it.bytes > 0L }
        val othersBytes = remainingNonZero.sumOf { it.bytes }
        if (othersBytes > 0L) {
            preSlices.add(
                PreSlice(
                    id = "__others__",
                    label = "其他 (${remainingNonZero.size} 项)",
                    path = null,
                    isDirectory = false,
                    bytes = othersBytes,
                    fraction = (othersBytes.toDouble() / totalBytes.toDouble()).toFloat(),
                    colorIndex = OTHERS_COLOR_INDEX,
                    isOthersGroup = true,
                    othersCount = remainingNonZero.size,
                    isSystemVirtual = false,
                    node = null
                )
            )
        }

        if (systemEntry != null) {
            val safeBytes = systemEntry.bytes.coerceAtLeast(0L)
            preSlices.add(
                PreSlice(
                    id = SYSTEM_VIRTUAL_PATH,
                    label = systemEntry.name,
                    path = null,
                    isDirectory = false,
                    bytes = safeBytes,
                    fraction = (safeBytes.toDouble() / totalBytes.toDouble()).toFloat(),
                    colorIndex = SYSTEM_COLOR_INDEX,
                    isOthersGroup = false,
                    othersCount = 0,
                    isSystemVirtual = true,
                    node = null
                )
            )
        }

        val rawSweeps = preSlices.map { (it.fraction * 360f).coerceAtLeast(MIN_VISIBLE_SWEEP_DEG) }
        val sweepSum = rawSweeps.sum().coerceAtLeast(1f)
        val scale = 360f / sweepSum

        var cursor = -90f
        val slices = preSlices.mapIndexed { idx, pre ->
            val sweep = rawSweeps[idx] * scale
            val slice = DonutSlice(
                id = pre.id,
                label = pre.label,
                path = pre.path,
                isDirectory = pre.isDirectory,
                bytes = pre.bytes,
                fraction = pre.fraction,
                startAngleDeg = cursor,
                sweepAngleDeg = sweep,
                colorIndex = pre.colorIndex,
                isOthersGroup = pre.isOthersGroup,
                othersCount = pre.othersCount,
                isSystemVirtual = pre.isSystemVirtual,
                node = pre.node
            )
            cursor += sweep
            slice
        }

        return slices to rankedItems
    }

    enum class HitZoneType {
        NONE,
        CENTER_HOLE,
        SLICE
    }

    data class HitResult(
        val zone: HitZoneType,
        val slice: DonutSlice? = null
    )

    fun hitTest(
        tapX: Float,
        tapY: Float,
        centerX: Float,
        centerY: Float,
        innerRadiusPx: Float,
        outerRadiusPx: Float,
        slices: List<DonutSlice>,
        touchSlopPx: Float = 18f
    ): HitResult {
        val dx = tapX - centerX
        val dy = tapY - centerY
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

        if (dist < (innerRadiusPx - touchSlopPx * 0.4f).coerceAtLeast(0f)) {
            return HitResult(HitZoneType.CENTER_HOLE)
        }
        if (dist > outerRadiusPx + touchSlopPx) {
            return HitResult(HitZoneType.NONE)
        }
        if (slices.isEmpty()) return HitResult(HitZoneType.NONE)

        val degFromThree = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val clockwiseFromTwelve = (degFromThree + 90f + 360f) % 360f

        for (slice in slices) {
            val start = (slice.startAngleDeg + 90f + 360f) % 360f
            val end = start + slice.sweepAngleDeg
            if (clockwiseFromTwelve >= start && clockwiseFromTwelve <= end) {
                return HitResult(HitZoneType.SLICE, slice)
            }
            if (end > 360f && clockwiseFromTwelve <= (end - 360f)) {
                return HitResult(HitZoneType.SLICE, slice)
            }
        }
        return HitResult(HitZoneType.SLICE, slices.last())
    }
}

/**
 * High-performance bottom-up cached storage usage analyzer.
 *
 * Enhancements:
 * 1. Always includes hidden (dot-prefixed) directories/files so hidden caches & trash bins are counted.
 * 2. When walking /Android on Android 11+, automatically switches to Shizuku (or SAF) for
 *    /Android/data and /Android/obb so app external data & OBB packages are accurately counted!
 * 3. On a storage volume root (e.g. /storage/emulated/0), reconciles total StatFs used bytes
 *    against scanned user files to transparently display "应用与系统占用" (installed APKs + /data/data).
 */
class StorageAnalyzer(
    private val engine: UnifiedFileEngine
) {
    private data class SubtreeMetrics(
        val totalBytes: Long,
        val fileCount: Int,
        val includesRestricted: Boolean,
        val skippedRestricted: Boolean,
        val scannedAtMs: Long,
        val subtitleHint: String? = null
    )

    private val subtreeCache = ConcurrentHashMap<String, SubtreeMetrics>()

    fun invalidate(path: String? = null) {
        if (path == null) {
            subtreeCache.clear()
            return
        }
        val norm = PathRouter.normalize(path)
        val keysToRemove = subtreeCache.keys.filter { key ->
            key == norm ||
                key.startsWith("$norm/") ||
                norm.startsWith("$key/")
        }
        for (k in keysToRemove) {
            subtreeCache.remove(k)
        }
    }

    fun analyzeDirectory(
        directoryPath: String,
        volumes: List<StorageVolumeInfo> = emptyList(),
        forceRefresh: Boolean = false
    ): Flow<StorageAnalysisState> = channelFlow {
        val normPath = PathRouter.normalize(directoryPath)
        val allowedRoots = volumes.map { PathRouter.normalize(it.rootPath) }
            .ifEmpty { listOf(PathRouter.DEFAULT_PRIMARY_ROOT) }
        val matchedRootVolume = volumes.firstOrNull { PathRouter.normalize(it.rootPath) == normPath }

        if (forceRefresh) {
            invalidate(normPath)
            engine.shizukuEngine.invalidateSizeCache(normPath)
        }

        // Always include hidden files/folders in storage space analysis so nothing is silently omitted
        val listing = engine.listDirectory(normPath, showHidden = true)
        if (listing.accessState != DirectoryAccessState.ACCESSIBLE &&
            listing.accessState != DirectoryAccessState.PARTIAL_SAF_ACCESS
        ) {
            send(
                StorageAnalysisState(
                    path = normPath,
                    isScanning = false,
                    errorMessage = listing.message ?: "无法统计该目录空间"
                )
            )
            return@channelFlow
        }

        val children = listing.items
        if (children.isEmpty() && matchedRootVolume == null) {
            send(StorageAnalysisState(path = normPath, totalBytes = 0L, isScanning = false))
            return@channelFlow
        }

        val shizukuReady = engine.shizukuEngine.isReady()

        fun buildStateFromMaps(
            bytesMap: Map<String, Long>,
            filesMap: Map<String, Int>,
            subtitleMap: Map<String, String>,
            includedRestricted: Boolean,
            skippedRestricted: Boolean,
            scanning: Boolean
        ): StorageAnalysisState {
            val entries = ArrayList<DonutChartMath.RawEntry>(children.size + 1)
            for (child in children) {
                entries.add(
                    DonutChartMath.RawEntry(
                        path = child.path,
                        name = child.name,
                        isDirectory = child.isDirectory,
                        bytes = bytesMap[child.path] ?: 0L,
                        fileCount = filesMap[child.path] ?: 0,
                        node = child,
                        subtitleOverride = subtitleMap[child.path]
                    )
                )
            }
            val scannedUserBytes = entries.sumOf { it.bytes.coerceAtLeast(0L) }
            val totalFiles = entries.sumOf { it.fileCount }

            // Reconcile disk total used vs scanned user files on volume root once scan settles
            var systemBytes = 0L
            val volTotal = matchedRootVolume?.totalBytes ?: 0L
            val volUsed = matchedRootVolume?.usedBytes ?: 0L
            if (!scanning && matchedRootVolume != null && volUsed > scannedUserBytes) {
                systemBytes = volUsed - scannedUserBytes
                val hint = if (skippedRestricted && !shizukuReady) {
                    "已装应用、/data/data 及未授权的 Android/data（连接 Shizuku 可拆分统计）"
                } else {
                    "已装应用本体、/data/data 私有数据及系统分区（无 Root 不可浏览）"
                }
                entries.add(
                    DonutChartMath.RawEntry(
                        path = DonutChartMath.SYSTEM_VIRTUAL_PATH,
                        name = "应用与系统占用",
                        isDirectory = false,
                        bytes = systemBytes,
                        fileCount = 0,
                        isSystemVirtual = true,
                        subtitleOverride = hint
                    )
                )
            }

            val (slices, ranked) = DonutChartMath.buildChartData(entries)
            return StorageAnalysisState(
                path = normPath,
                totalBytes = scannedUserBytes + systemBytes,
                scannedUserBytes = scannedUserBytes,
                systemAndAppsBytes = systemBytes,
                volumeTotalBytes = volTotal,
                totalFileCount = totalFiles,
                includesRestrictedAndroidDirs = includedRestricted,
                skippedRestrictedAndroidDirs = skippedRestricted,
                slices = slices,
                rankedItems = ranked,
                isScanning = scanning
            )
        }

        // Fast-path: check if every child dir is already cached (and not missing newly-unlocked Shizuku data)
        val allCached = children.all { child ->
            if (!child.isDirectory) true
            else {
                val m = subtreeCache[child.path]
                m != null && !(shizukuReady && m.skippedRestricted)
            }
        }
        if (allCached) {
            val bytesMap = HashMap<String, Long>(children.size)
            val filesMap = HashMap<String, Int>(children.size)
            val subtitleMap = HashMap<String, String>()
            var anyIncluded = false
            var anySkipped = false
            for (child in children) {
                if (!child.isDirectory) {
                    bytesMap[child.path] = child.size.coerceAtLeast(0L)
                    filesMap[child.path] = 1
                } else {
                    val m = subtreeCache[child.path]!!
                    bytesMap[child.path] = m.totalBytes
                    filesMap[child.path] = m.fileCount
                    m.subtitleHint?.let { subtitleMap[child.path] = it }
                    if (m.includesRestricted) anyIncluded = true
                    if (m.skippedRestricted) anySkipped = true
                }
            }
            val finalState = buildStateFromMaps(bytesMap, filesMap, subtitleMap, anyIncluded, anySkipped, scanning = false)
            subtreeCache[normPath] = SubtreeMetrics(
                totalBytes = finalState.scannedUserBytes,
                fileCount = finalState.totalFileCount,
                includesRestricted = anyIncluded,
                skippedRestricted = anySkipped,
                scannedAtMs = System.currentTimeMillis(),
                subtitleHint = buildAndroidRootSubtitleHint(normPath, allowedRoots, bytesMap, anyIncluded, anySkipped)
            )
            send(finalState)
            return@channelFlow
        }

        // Cold or partial scan: initialize known items immediately, then scan remaining subdirs in parallel
        val workingBytes = ConcurrentHashMap<String, Long>(children.size)
        val workingFiles = ConcurrentHashMap<String, Int>(children.size)
        val workingSubtitles = ConcurrentHashMap<String, String>()
        val includedRestrictedFlag = AtomicBoolean(false)
        val skippedRestrictedFlag = AtomicBoolean(false)

        for (child in children) {
            if (!child.isDirectory) {
                workingBytes[child.path] = child.size.coerceAtLeast(0L)
                workingFiles[child.path] = 1
            } else {
                val cached = subtreeCache[child.path]
                if (cached != null && !(shizukuReady && cached.skippedRestricted)) {
                    workingBytes[child.path] = cached.totalBytes
                    workingFiles[child.path] = cached.fileCount
                    cached.subtitleHint?.let { workingSubtitles[child.path] = it }
                    if (cached.includesRestricted) includedRestrictedFlag.set(true)
                    if (cached.skippedRestricted) skippedRestrictedFlag.set(true)
                } else {
                    workingBytes[child.path] = 0L
                    workingFiles[child.path] = 0
                }
            }
        }

        send(
            buildStateFromMaps(
                workingBytes,
                workingFiles,
                workingSubtitles,
                includedRestrictedFlag.get(),
                skippedRestrictedFlag.get(),
                scanning = true
            )
        )

        val dirsToScan = children.filter { child ->
            if (!child.isDirectory) false
            else {
                val m = subtreeCache[child.path]
                m == null || (shizukuReady && m.skippedRestricted)
            }
        }

        val semaphore = Semaphore(permits = 4)
        val lastEmitMs = AtomicLong(System.currentTimeMillis())

        coroutineScope {
            dirsToScan.map { child ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        val isRestrictedChild = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            PathRouter.isRestrictedAndroidPath(child.path, allowedRoots)

                        val metrics = when {
                            isRestrictedChild -> scanRestrictedSubtree(child.path, allowedRoots)
                            child.backend == StorageBackend.LOCAL_POSIX ||
                                child.backend == StorageBackend.SD_CARD ->
                                scanPosixSubtreeBottomUp(child.path, allowedRoots)
                            else -> {
                                val sz = engine.calculateSize(child.path)
                                SubtreeMetrics(
                                    totalBytes = sz,
                                    fileCount = 0,
                                    includesRestricted = false,
                                    skippedRestricted = false,
                                    scannedAtMs = System.currentTimeMillis()
                                ).also { subtreeCache[child.path] = it }
                            }
                        }

                        workingBytes[child.path] = metrics.totalBytes
                        workingFiles[child.path] = metrics.fileCount
                        metrics.subtitleHint?.let { workingSubtitles[child.path] = it }
                        if (metrics.includesRestricted) includedRestrictedFlag.set(true)
                        if (metrics.skippedRestricted) skippedRestrictedFlag.set(true)

                        val now = System.currentTimeMillis()
                        val prev = lastEmitMs.get()
                        if (now - prev >= 110L && lastEmitMs.compareAndSet(prev, now)) {
                            trySend(
                                buildStateFromMaps(
                                    workingBytes,
                                    workingFiles,
                                    workingSubtitles,
                                    includedRestrictedFlag.get(),
                                    skippedRestrictedFlag.get(),
                                    scanning = true
                                )
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        val finalState = buildStateFromMaps(
            workingBytes,
            workingFiles,
            workingSubtitles,
            includedRestrictedFlag.get(),
            skippedRestrictedFlag.get(),
            scanning = false
        )
        subtreeCache[normPath] = SubtreeMetrics(
            totalBytes = finalState.scannedUserBytes,
            fileCount = finalState.totalFileCount,
            includesRestricted = finalState.includesRestrictedAndroidDirs,
            skippedRestricted = finalState.skippedRestrictedAndroidDirs,
            scannedAtMs = System.currentTimeMillis(),
            subtitleHint = buildAndroidRootSubtitleHint(
                normPath,
                allowedRoots,
                workingBytes,
                finalState.includesRestrictedAndroidDirs,
                finalState.skippedRestrictedAndroidDirs
            )
        )
        send(finalState)
    }.flowOn(Dispatchers.IO)

    private suspend fun scanRestrictedSubtree(
        dirPath: String,
        allowedRoots: List<String>
    ): SubtreeMetrics {
        val now = System.currentTimeMillis()
        val norm = PathRouter.normalize(dirPath)
        return when {
            engine.shizukuEngine.isReady() -> {
                // When scanning /Android/data or /Android/obb root, list packages and compute
                // per-package sizes in 4-way parallel via Shizuku — faster AND warms drill-down cache!
                val bytes = if (PathRouter.isAndroidDataOrObbRoot(norm, allowedRoots)) {
                    scanRestrictedRootParallelViaShizuku(norm, now)
                } else {
                    engine.shizukuEngine.calculateSize(norm)
                }
                SubtreeMetrics(bytes, 0, includesRestricted = true, skippedRestricted = false, scannedAtMs = now)
                    .also { subtreeCache[norm] = it }
            }
            engine.safEngine.hasGrantCovering(norm) -> {
                val bytes = engine.safEngine.calculateSize(norm)
                SubtreeMetrics(bytes, 0, includesRestricted = true, skippedRestricted = false, scannedAtMs = now)
                    .also { subtreeCache[norm] = it }
            }
            else -> {
                SubtreeMetrics(0L, 0, includesRestricted = false, skippedRestricted = true, scannedAtMs = now)
                    .also { subtreeCache[norm] = it }
            }
        }
    }

    private suspend fun scanRestrictedRootParallelViaShizuku(rootPath: String, nowMs: Long): Long {
        val listing = engine.shizukuEngine.listDirectory(rootPath, showHidden = true)
        if (listing.accessState != DirectoryAccessState.ACCESSIBLE || listing.items.isEmpty()) {
            return engine.shizukuEngine.calculateSize(rootPath)
        }
        val sem = Semaphore(permits = 4)
        val total = AtomicLong(0L)
        coroutineScope {
            listing.items.map { item ->
                async(Dispatchers.IO) {
                    if (!item.isDirectory) {
                        total.addAndGet(item.size.coerceAtLeast(0L))
                    } else {
                        val cached = subtreeCache[item.path]
                        val pkgBytes = if (cached != null && !cached.skippedRestricted) {
                            cached.totalBytes
                        } else {
                            sem.withPermit {
                                currentCoroutineContext().ensureActive()
                                val sz = engine.shizukuEngine.calculateSize(item.path)
                                subtreeCache[item.path] = SubtreeMetrics(
                                    totalBytes = sz,
                                    fileCount = 0,
                                    includesRestricted = true,
                                    skippedRestricted = false,
                                    scannedAtMs = nowMs
                                )
                                sz
                            }
                        }
                        total.addAndGet(pkgBytes)
                    }
                }
            }.awaitAll()
        }
        return total.get()
    }

    /**
     * Single-pass NIO bottom-up walk that caches every visited subdirectory's recursive size.
     * When walking /Android (or encountering /Android/data and /Android/obb via either
     * preVisitDirectory OR visitFileFailed on Android 13-15 FUSE), explicitly delegates
     * those subtrees to Shizuku/SAF so Internal Storage accurately includes them!
     */
    private suspend fun scanPosixSubtreeBottomUp(
        rootDirPath: String,
        allowedRoots: List<String>
    ): SubtreeMetrics {
        val normRoot = PathRouter.normalize(rootDirPath)
        val root = Paths.get(normRoot)
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return SubtreeMetrics(0L, 0, false, false, System.currentTimeMillis())
        }

        val now = System.currentTimeMillis()
        val stack = ArrayDeque<MutableDirAcc>()
        val coroutineCtx = currentCoroutineContext()
        val restrictedRootsToDelegate = LinkedHashSet<String>()

        // CRITICAL for Android 13-15 (MagicOS / OneUI / HyperOS):
        // Never rely on unprivileged POSIX walkFileTree discovering Android/data or Android/obb,
        // because FUSE often rejects lstat/opendir with EACCES before preVisitDirectory fires.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            PathRouter.isAndroidRoot(normRoot, allowedRoots)
        ) {
            restrictedRootsToDelegate.add("$normRoot/data")
            restrictedRootsToDelegate.add("$normRoot/obb")
        }

        try {
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    coroutineCtx.ensureActive()
                    if (attrs.isSymbolicLink) return FileVisitResult.SKIP_SUBTREE
                    val dirStr = PathRouter.normalize(dir.toString())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        PathRouter.isAndroidDataOrObbRoot(dirStr, allowedRoots)
                    ) {
                        restrictedRootsToDelegate.add(dirStr)
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    stack.addLast(MutableDirAcc(dirStr))
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    coroutineCtx.ensureActive()
                    if (!attrs.isSymbolicLink && stack.isNotEmpty()) {
                        val top = stack.last()
                        top.bytes += attrs.size()
                        top.files += 1
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    val failedStr = PathRouter.normalize(file.toString())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        PathRouter.isAndroidDataOrObbRoot(failedStr, allowedRoots)
                    ) {
                        restrictedRootsToDelegate.add(failedStr)
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (stack.isNotEmpty()) {
                        val finished = stack.removeLast()
                        subtreeCache[finished.path] = SubtreeMetrics(
                            finished.bytes,
                            finished.files,
                            includesRestricted = false,
                            skippedRestricted = false,
                            scannedAtMs = now
                        )
                        if (stack.isNotEmpty()) {
                            val parent = stack.last()
                            parent.bytes += finished.bytes
                            parent.files += finished.files
                        }
                    }
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (_: Exception) {
            // Preserve whatever subtrees finished cleanly
        }

        // Delegate any /Android/data and /Android/obb subtrees to Shizuku/SAF in parallel and bubble sums upward!
        if (restrictedRootsToDelegate.isNotEmpty()) {
            val delegatedResults = coroutineScope {
                restrictedRootsToDelegate.map { restrictedPath ->
                    async(Dispatchers.IO) {
                        restrictedPath to scanRestrictedSubtree(restrictedPath, allowedRoots)
                    }
                }.awaitAll()
            }
            var anyIncluded = false
            var anySkipped = false
            var delegatedTotalBytes = 0L
            val delegatedBytesMap = HashMap<String, Long>(delegatedResults.size)
            for ((pathStr, sub) in delegatedResults) {
                delegatedTotalBytes += sub.totalBytes
                delegatedBytesMap[pathStr] = sub.totalBytes
                if (sub.includesRestricted) anyIncluded = true
                if (sub.skippedRestricted) anySkipped = true
            }

            val hint = buildAndroidRootSubtitleHint(
                normRoot,
                allowedRoots,
                delegatedBytesMap,
                anyIncluded,
                anySkipped
            )

            val base = subtreeCache[normRoot] ?: SubtreeMetrics(0L, 0, false, false, now)
            val updated = base.copy(
                totalBytes = base.totalBytes + delegatedTotalBytes,
                includesRestricted = base.includesRestricted || anyIncluded,
                skippedRestricted = base.skippedRestricted || anySkipped,
                subtitleHint = hint
            )
            subtreeCache[normRoot] = updated
            return updated
        }

        return subtreeCache[normRoot] ?: SubtreeMetrics(0L, 0, false, false, now)
    }

    private fun buildAndroidRootSubtitleHint(
        normRoot: String,
        allowedRoots: List<String>,
        childBytes: Map<String, Long>,
        anyIncluded: Boolean,
        anySkipped: Boolean
    ): String? {
        if (!PathRouter.isAndroidRoot(normRoot, allowedRoots)) return null
        val dataPath = "$normRoot/data"
        val obbPath = "$normRoot/obb"
        val dataMetrics = subtreeCache[dataPath]
        val obbMetrics = subtreeCache[obbPath]
        val dataIncluded = dataMetrics?.includesRestricted == true
        val obbIncluded = obbMetrics?.includesRestricted == true
        val includedParts = ArrayList<String>(2)
        if (dataIncluded) {
            val sz = childBytes[dataPath] ?: dataMetrics?.totalBytes ?: 0L
            includedParts.add("data (${FileFormatters.formatSize(sz)})")
        }
        if (obbIncluded) {
            val sz = childBytes[obbPath] ?: obbMetrics?.totalBytes ?: 0L
            includedParts.add("obb (${FileFormatters.formatSize(sz)})")
        }
        return when {
            includedParts.isNotEmpty() && !anySkipped -> "含 ${includedParts.joinToString(" · ")}"
            includedParts.isNotEmpty() && anySkipped -> {
                val missing = buildList {
                    if (!dataIncluded) add("data")
                    if (!obbIncluded) add("obb")
                }.joinToString("/")
                "含 ${includedParts.joinToString(" · ")}（未授权 $missing）"
            }
            anySkipped -> "未授权 Shizuku，暂不含 data / obb"
            anyIncluded -> {
                val dSz = childBytes[dataPath] ?: 0L
                val oSz = childBytes[obbPath] ?: 0L
                "含 data (${FileFormatters.formatSize(dSz)}) · obb (${FileFormatters.formatSize(oSz)})"
            }
            else -> null
        }
    }

    private class MutableDirAcc(
        val path: String,
        var bytes: Long = 0L,
        var files: Int = 0
    )
}
