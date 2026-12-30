package com.folio.files.model

import androidx.compose.runtime.Immutable
import com.folio.files.data.FinderTagColor

enum class SearchScopeMode(val label: String) {
    CURRENT_DIR("当前目录"),
    SUBDIRS("含子目录"),
    CONTENT_GREP("文本内容")
}

enum class CategoryFilterPreset(val label: String) {
    ALL("全部类型"),
    FOLDER("文件夹"),
    IMAGE("图片"),
    VIDEO("视频"),
    AUDIO("音频"),
    DOC_PDF("文档/PDF"),
    ARCHIVE("压缩包"),
    CODE_TEXT("代码/文本"),
    APK("APK")
}

enum class SizeFilterPreset(val label: String) {
    ANY("不限大小"),
    UNDER_1MB("< 1 MB"),
    MB_1_TO_50("1–50 MB"),
    OVER_50MB("> 50 MB"),
    OVER_500MB("> 500 MB")
}

enum class TimeFilterPreset(val label: String) {
    ANY("不限时间"),
    LAST_24H("24小时内"),
    LAST_7D("7天内"),
    LAST_30D("30天内"),
    OLDER_1Y("1年以上")
}

/**
 * Multi-criteria filter composable with both instant current-folder search and recursive deep search.
 */
@Immutable
data class FileSearchFilter(
    val category: CategoryFilterPreset = CategoryFilterPreset.ALL,
    val sizePreset: SizeFilterPreset = SizeFilterPreset.ANY,
    val timePreset: TimeFilterPreset = TimeFilterPreset.ANY,
    val tagColor: FinderTagColor? = null
) {
    val activeCount: Int
        get() {
            var n = 0
            if (category != CategoryFilterPreset.ALL) n++
            if (sizePreset != SizeFilterPreset.ANY) n++
            if (timePreset != TimeFilterPreset.ANY) n++
            if (tagColor != null) n++
            return n
        }

    val isActive: Boolean get() = activeCount > 0

    fun matches(
        node: FileNode,
        nodeTags: Set<FinderTagColor> = emptySet(),
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (category != CategoryFilterPreset.ALL) {
            val catOk = when (category) {
                CategoryFilterPreset.ALL -> true
                CategoryFilterPreset.FOLDER -> node.isDirectory
                CategoryFilterPreset.IMAGE -> !node.isDirectory && node.category == FileCategory.IMAGE
                CategoryFilterPreset.VIDEO -> !node.isDirectory && node.category == FileCategory.VIDEO
                CategoryFilterPreset.AUDIO -> !node.isDirectory && node.category == FileCategory.AUDIO
                CategoryFilterPreset.DOC_PDF -> !node.isDirectory &&
                    (node.category == FileCategory.PDF || node.category == FileCategory.DOCUMENT)
                CategoryFilterPreset.ARCHIVE -> !node.isDirectory && node.category == FileCategory.ARCHIVE
                CategoryFilterPreset.CODE_TEXT -> !node.isDirectory &&
                    (node.category == FileCategory.CODE || node.isTextPreviewable)
                CategoryFilterPreset.APK -> !node.isDirectory && node.category == FileCategory.APK
            }
            if (!catOk) return false
        }

        if (sizePreset != SizeFilterPreset.ANY) {
            if (node.isDirectory) return false
            val sz = node.size.coerceAtLeast(0L)
            val mb = 1024L * 1024L
            val sizeOk = when (sizePreset) {
                SizeFilterPreset.ANY -> true
                SizeFilterPreset.UNDER_1MB -> sz < mb
                SizeFilterPreset.MB_1_TO_50 -> sz in mb..(50L * mb)
                SizeFilterPreset.OVER_50MB -> sz > 50L * mb
                SizeFilterPreset.OVER_500MB -> sz > 500L * mb
            }
            if (!sizeOk) return false
        }

        if (timePreset != TimeFilterPreset.ANY) {
            val dayMs = 86_400_000L
            val age = (nowMs - node.lastModified).coerceAtLeast(0L)
            val timeOk = when (timePreset) {
                TimeFilterPreset.ANY -> true
                TimeFilterPreset.LAST_24H -> age <= dayMs
                TimeFilterPreset.LAST_7D -> age <= 7L * dayMs
                TimeFilterPreset.LAST_30D -> age <= 30L * dayMs
                TimeFilterPreset.OLDER_1Y -> age > 365L * dayMs
            }
            if (!timeOk) return false
        }

        if (tagColor != null && tagColor !in nodeTags) {
            return false
        }

        return true
    }
}
