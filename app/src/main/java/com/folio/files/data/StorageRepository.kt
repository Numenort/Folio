package com.folio.files.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import com.folio.files.engine.PathRouter
import com.folio.files.model.FavoriteItem
import com.folio.files.model.InstalledAppEntry
import com.folio.files.model.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class StorageRepository(private val context: Context) {

    private val appLabelCache = ConcurrentHashMap<String, String>()
    @Volatile
    private var appLabelsLoaded = false

    @Volatile
    private var cachedPrimaryRoot: String? = null

    @Volatile
    private var cachedVolumes: List<StorageVolumeInfo>? = null

    @Volatile
    private var cachedAllowedRoots: List<String>? = null

    @Volatile
    private var cachedShortcuts: List<FavoriteItem>? = null

    fun getPrimaryRootPath(): String {
        cachedPrimaryRoot?.let { return it }
        return try {
            PathRouter.normalize(Environment.getExternalStorageDirectory().absolutePath)
        } catch (_: Exception) {
            PathRouter.DEFAULT_PRIMARY_ROOT
        }.also { cachedPrimaryRoot = it }
    }

    /**
     * Non-blocking snapshot for instant startup / UI thread reads.
     * Never hits StorageManager IPC or StatFs syscalls on the calling thread.
     */
    fun getCachedOrDefaultVolumes(): List<StorageVolumeInfo> {
        cachedVolumes?.let { return it }
        val primary = getPrimaryRootPath()
        return listOf(
            StorageVolumeInfo(
                id = "primary",
                name = "内部存储",
                rootPath = primary,
                totalBytes = 0L,
                freeBytes = 0L,
                isPrimary = true,
                isRemovable = false
            )
        )
    }

    fun getCachedShortcuts(): List<FavoriteItem> {
        cachedShortcuts?.let { return it }
        val root = getPrimaryRootPath()
        return listOf(
            FavoriteItem("$root/Download", "下载", isBuiltIn = true),
            FavoriteItem("$root/DCIM", "相册", isBuiltIn = true),
            FavoriteItem("$root/Documents", "文档", isBuiltIn = true)
        )
    }

    suspend fun refreshVolumesAndShortcuts(): Pair<List<StorageVolumeInfo>, List<FavoriteItem>> =
        withContext(Dispatchers.IO) {
            val vols = getStorageVolumes()
            val shortcuts = getBuiltInShortcuts()
            vols to shortcuts
        }

    fun getStorageVolumes(): List<StorageVolumeInfo> {
        val result = ArrayList<StorageVolumeInfo>()
        val primaryRoot = getPrimaryRootPath()
        val seenPaths = HashSet<String>()

        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes: List<StorageVolume> = storageManager?.storageVolumes.orEmpty()

        for (vol in volumes) {
            if (vol.state != Environment.MEDIA_MOUNTED && vol.state != Environment.MEDIA_MOUNTED_READ_ONLY) {
                continue
            }
            val dir = resolveVolumeDirectory(vol) ?: continue
            val rootPath = PathRouter.normalize(dir.absolutePath)
            if (!seenPaths.add(rootPath)) continue
            val (total, free) = readStatFs(rootPath)
            val isPrimary = vol.isPrimary || rootPath == primaryRoot
            val label = when {
                isPrimary -> "内部存储"
                else -> vol.getDescription(context).takeIf { !it.isNullOrBlank() } ?: "外置 SD 卡"
            }
            result.add(
                StorageVolumeInfo(
                    id = vol.uuid ?: if (isPrimary) "primary" else rootPath,
                    name = label,
                    rootPath = rootPath,
                    totalBytes = total,
                    freeBytes = free,
                    isPrimary = isPrimary,
                    isRemovable = vol.isRemovable && !isPrimary
                )
            )
        }

        if (result.none { it.isPrimary }) {
            val (total, free) = readStatFs(primaryRoot)
            result.add(
                0,
                StorageVolumeInfo(
                    id = "primary",
                    name = "内部存储",
                    rootPath = primaryRoot,
                    totalBytes = total,
                    freeBytes = free,
                    isPrimary = true,
                    isRemovable = false
                )
            )
        }

        return result.sortedByDescending { it.isPrimary }.also { sorted ->
            cachedVolumes = sorted
            cachedAllowedRoots = sorted.map { it.rootPath }
        }
    }

    fun getAllowedRootPaths(): List<String> {
        cachedAllowedRoots?.let { return it }
        return listOf(getPrimaryRootPath())
    }

    fun getBuiltInShortcuts(): List<FavoriteItem> {
        val root = getPrimaryRootPath()
        val candidates = listOf(
            FavoriteItem("$root/Download", "下载", isBuiltIn = true),
            FavoriteItem("$root/DCIM", "相册", isBuiltIn = true),
            FavoriteItem("$root/Pictures", "图片", isBuiltIn = true),
            FavoriteItem("$root/Documents", "文档", isBuiltIn = true),
            FavoriteItem("$root/Download/WeiXin", "微信文件", isBuiltIn = true),
            FavoriteItem("$root/Pictures/WeiXin", "微信图片", isBuiltIn = true),
            FavoriteItem("$root/Download/QQ", "QQ 下载", isBuiltIn = true),
            FavoriteItem("$root/Pictures/Screenshots", "截屏", isBuiltIn = true)
        )
        val alwaysShow = setOf("$root/Download", "$root/DCIM", "$root/Documents")
        return candidates.filter { it.path in alwaysShow || File(it.path).exists() }
            .also { cachedShortcuts = it }
    }

    fun lookupAppLabel(packageName: String): String? {
        appLabelCache[packageName]?.let { return it }
        return try {
            val pm = context.packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            val label = pm.getApplicationLabel(appInfo).toString()
            if (label.isNotBlank() && label != packageName) {
                appLabelCache[packageName] = label
                label
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun warmUpAppLabels() = withContext(Dispatchers.IO) {
        if (appLabelsLoaded) return@withContext
        try {
            val pm = context.packageManager
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            for (info in apps) {
                val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrNull()
                if (!label.isNullOrBlank() && label != info.packageName) {
                    appLabelCache[info.packageName] = label
                }
            }
            appLabelsLoaded = true
        } catch (_: Exception) {
            // Best-effort warmup
        }
    }

    suspend fun getInstalledUserApps(
        baseAndroidSubdir: String,
        grantedSafPaths: Set<String>
    ): List<InstalledAppEntry> = withContext(Dispatchers.IO) {
        val root = getPrimaryRootPath()
        val pm = context.packageManager
        val apps = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val isObb = baseAndroidSubdir.endsWith("/obb")
        val priorityPackages = listOf(
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.xingin.xhs",
            "tv.danmaku.bili",
            "com.ss.android.ugc.aweme",
            "com.alibaba.android.rimet",
            "com.tencent.wework",
            "org.telegram.messenger"
        )

        apps.asSequence()
            .filter { info ->
                val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val isUpdatedSystem = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                !isSystem || isUpdatedSystem || info.packageName in priorityPackages
            }
            .map { info ->
                val pkg = info.packageName
                val label = appLabelCache[pkg]
                    ?: runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(pkg)
                appLabelCache[pkg] = label
                val dataPath = "$root/Android/data/$pkg"
                val obbPath = "$root/Android/obb/$pkg"
                val checkPath = if (isObb) obbPath else dataPath
                val granted = grantedSafPaths.any { g -> checkPath == g || checkPath.startsWith("$g/") }
                InstalledAppEntry(
                    packageName = pkg,
                    label = label,
                    dataPath = dataPath,
                    obbPath = obbPath,
                    isGrantedSaf = granted
                )
            }
            .sortedWith(
                compareByDescending<InstalledAppEntry> { it.isGrantedSaf }
                    .thenBy { pkgPriority(it.packageName, priorityPackages) }
                    .thenBy { it.label.lowercase() }
            )
            .toList()
    }

    private fun pkgPriority(pkg: String, priorityList: List<String>): Int {
        val idx = priorityList.indexOf(pkg)
        return if (idx >= 0) idx else priorityList.size + 1
    }

    private fun resolveVolumeDirectory(volume: StorageVolume): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return volume.directory
        }
        return try {
            val method = StorageVolume::class.java.getMethod("getPathFile")
            method.invoke(volume) as? File
        } catch (_: Exception) {
            if (volume.isPrimary) Environment.getExternalStorageDirectory() else null
        }
    }

    private fun readStatFs(path: String): Pair<Long, Long> {
        return try {
            val stat = StatFs(path)
            stat.totalBytes to stat.availableBytes
        } catch (_: Exception) {
            0L to 0L
        }
    }
}
