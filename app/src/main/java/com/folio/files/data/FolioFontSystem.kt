package com.folio.files.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import java.io.File
import java.io.FileOutputStream

enum class AppFontPreset(
    val label: String,
    val subtitle: String,
    val samplePreview: String
) {
    SYSTEM("系统默认", "跟随设备原厂字体", "简洁清透 · Folio"),
    HUMANIST_SANS("现代黑体", "精致紧凑无衬线", "利落优雅 · 2027"),
    EDITORIAL_SERIF("书卷宋体", "典雅衬线阅读质感", "温润书香 · Folio"),
    CODE_MONO("极客等宽", "路径与数字严格对齐", "128.4 MB · /data"),
    AIRY_LIGHT("轻盈细体", "舒展留白极简风", "通透轻盈 · Folio"),
    CUSTOM("自定义字体", "使用本地导入的字体文件", "专属排版 · Folio")
}

enum class AppFontScale(
    val label: String,
    val scale: Float
) {
    COMPACT("紧凑", 0.92f),
    STANDARD("标准", 1.00f),
    COMFORTABLE("舒展", 1.08f),
    LARGE("大字", 1.16f)
}

@Immutable
data class CustomFontItem(
    val fileName: String,
    val displayName: String,
    val filePath: String,
    val sizeBytes: Long
)

@Immutable
data class AppFontConfig(
    val preset: AppFontPreset = AppFontPreset.SYSTEM,
    val customFontPath: String? = null,
    val fontScale: AppFontScale = AppFontScale.STANDARD
)

/**
 * Pure-native custom font library manager:
 * - Supports importing any local `.ttf` / `.otf` file via SAF Uri OR direct file path from Folio
 * - Copies safely into app-private `filesDir/custom_fonts`, validates via [Typeface.createFromFile]
 * - Caches loaded Compose [FontFamily] instances so switching fonts is instantaneous and leak-free
 */
object CustomFontManager {

    private val SUPPORTED_EXTS = setOf("ttf", "otf", "ttc")
    private const val MAX_FONT_SIZE_BYTES = 40L * 1024L * 1024L // 40 MB safety cap (covers full CJK fonts!)

    private val loadedFamilyCache = LinkedHashMap<String, FontFamily>()

    fun fontsDir(context: Context): File = File(context.filesDir, "custom_fonts").apply { mkdirs() }

    fun isSupportedFontFileName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_EXTS
    }

    fun formatFontDisplayName(fileName: String): String {
        return fileName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { fileName }
    }

    fun listInstalledFonts(context: Context): List<CustomFontItem> {
        val dir = fontsDir(context)
        return dir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && isSupportedFontFileName(it.name) }
            ?.sortedBy { it.name.lowercase() }
            ?.map { f ->
                CustomFontItem(
                    fileName = f.name,
                    displayName = formatFontDisplayName(f.name),
                    filePath = f.absolutePath,
                    sizeBytes = f.length()
                )
            }
            .orEmpty()
    }

    fun loadFontFamily(filePath: String?): FontFamily? {
        if (filePath.isNullOrBlank()) return null
        synchronized(loadedFamilyCache) {
            loadedFamilyCache[filePath]?.let { return it }
        }
        val f = File(filePath)
        if (!f.isFile || f.length() <= 0L) return null
        return runCatching {
            val tf = Typeface.createFromFile(f) ?: return null
            val family = FontFamily(tf)
            synchronized(loadedFamilyCache) {
                loadedFamilyCache[filePath] = family
            }
            family
        }.getOrNull()
    }

    fun importFontFromFile(context: Context, sourceFile: File): Result<CustomFontItem> = runCatching {
        require(sourceFile.exists() && sourceFile.isFile) { "字体文件不存在" }
        require(isSupportedFontFileName(sourceFile.name)) { "仅支持 .ttf / .otf / .ttc 字体文件" }
        require(sourceFile.length() in 128L..MAX_FONT_SIZE_BYTES) { "字体文件大小异常（限制 40 MB 以内）" }

        val target = resolveSafeTargetFile(fontsDir(context), sourceFile.name)
        sourceFile.copyTo(target, overwrite = true)
        validateOrDelete(target)
    }

    fun importFontFromUri(context: Context, uri: Uri): Result<CustomFontItem> = runCatching {
        val rawName = resolveDisplayName(context, uri)
        require(isSupportedFontFileName(rawName)) { "请选择 .ttf / .otf / .ttc 格式的字体文件" }

        val target = resolveSafeTargetFile(fontsDir(context), rawName)
        var total = 0L
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_FONT_SIZE_BYTES) {
                        throw IllegalArgumentException("字体文件超过 40 MB 上限")
                    }
                    output.write(buf, 0, n)
                }
                output.flush()
            }
        } ?: throw IllegalStateException("无法读取所选字体文件")

        if (total < 128L) {
            runCatching { target.delete() }
            throw IllegalArgumentException("字体文件为空或已损坏")
        }
        validateOrDelete(target)
    }

    fun deleteCustomFont(filePath: String): Boolean {
        synchronized(loadedFamilyCache) { loadedFamilyCache.remove(filePath) }
        return runCatching { File(filePath).delete() }.getOrDefault(false)
    }

    private fun validateOrDelete(target: File): CustomFontItem {
        val tf = runCatching { Typeface.createFromFile(target) }.getOrNull()
        if (tf == null) {
            runCatching { target.delete() }
            throw IllegalArgumentException("无法解析该字体文件，请确认文件未损坏")
        }
        synchronized(loadedFamilyCache) {
            loadedFamilyCache[target.absolutePath] = FontFamily(tf)
        }
        return CustomFontItem(
            fileName = target.name,
            displayName = formatFontDisplayName(target.name),
            filePath = target.absolutePath,
            sizeBytes = target.length()
        )
    }

    private fun resolveSafeTargetFile(dir: File, rawName: String): File {
        val clean = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "custom_font.ttf" }
        return File(dir, clean)
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "custom_font.ttf" } ?: "custom_font.ttf"
    }

    fun resolveBuiltInFamily(preset: AppFontPreset): FontFamily = when (preset) {
        AppFontPreset.SYSTEM -> FontFamily.Default
        AppFontPreset.HUMANIST_SANS -> FontFamily.SansSerif
        AppFontPreset.EDITORIAL_SERIF -> FontFamily.Serif
        AppFontPreset.CODE_MONO -> FontFamily.Monospace
        AppFontPreset.AIRY_LIGHT -> FontFamily.SansSerif
        AppFontPreset.CUSTOM -> FontFamily.Default
    }

    fun resolveBodyWeight(preset: AppFontPreset): FontWeight = when (preset) {
        AppFontPreset.AIRY_LIGHT -> FontWeight.Light
        else -> FontWeight.Normal
    }

    fun resolveTitleWeight(preset: AppFontPreset): FontWeight = when (preset) {
        AppFontPreset.AIRY_LIGHT -> FontWeight.Medium
        else -> FontWeight.SemiBold
    }
}
