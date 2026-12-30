package com.folio.files.model

import androidx.compose.runtime.Immutable

enum class StorageBackend {
    LOCAL_POSIX,
    SD_CARD,
    SAF_DOCUMENT,
    SHIZUKU
}

enum class FileCategory {
    FOLDER,
    IMAGE,
    VIDEO,
    AUDIO,
    PDF,
    DOCUMENT,
    CODE,
    ARCHIVE,
    APK,
    OTHER;

    companion object {
        private val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "svg")
        private val videoExts = setOf("mp4", "mkv", "mov", "avi", "webm", "flv", "m4v", "3gp", "ts")
        private val audioExts = setOf("mp3", "flac", "wav", "aac", "ogg", "m4a", "opus", "wma", "ape")
        private val docExts = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "rtf", "csv", "epub")
        private val codeExts = setOf(
            "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "json", "xml", "yaml", "yml",
            "toml", "ini", "conf", "cfg", "properties", "gradle", "sh", "bash", "zsh", "c", "cpp",
            "h", "hpp", "rs", "go", "swift", "dart", "html", "htm", "css", "scss", "sql", "log",
            "gitignore", "env", "aidl", "pro"
        )
        private val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso")

        fun from(extension: String, isDirectory: Boolean): FileCategory {
            if (isDirectory) return FOLDER
            val ext = extension.lowercase()
            return when {
                ext == "pdf" -> PDF
                ext == "apk" || ext == "apks" || ext == "xapk" -> APK
                ext in imageExts -> IMAGE
                ext in videoExts -> VIDEO
                ext in audioExts -> AUDIO
                ext in codeExts -> CODE
                ext in docExts -> DOCUMENT
                ext in archiveExts -> ARCHIVE
                else -> OTHER
            }
        }

        fun isTextPreviewable(extension: String): Boolean {
            val ext = extension.lowercase()
            return ext in codeExts || ext in setOf("txt", "md", "csv", "rtf")
        }
    }
}

@Immutable
data class FileNode(
    val path: String,
    val name: String,
    val parentPath: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val extension: String,
    val isHidden: Boolean,
    val isSymlink: Boolean = false,
    val childCount: Int = -1,
    val backend: StorageBackend = StorageBackend.LOCAL_POSIX,
    val category: FileCategory = FileCategory.from(extension, isDirectory),
    val appLabel: String? = null,
    val displayMeta: String = ""
) {
    val isImage: Boolean get() = category == FileCategory.IMAGE
    val isVideo: Boolean get() = category == FileCategory.VIDEO
    val isTextPreviewable: Boolean get() = !isDirectory && FileCategory.isTextPreviewable(extension)
}

@Immutable
data class StorageVolumeInfo(
    val id: String,
    val name: String,
    val rootPath: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val isPrimary: Boolean,
    val isRemovable: Boolean
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

@Immutable
data class BreadcrumbSegment(
    val label: String,
    val path: String
)

@Immutable
data class FavoriteItem(
    val path: String,
    val label: String,
    val isBuiltIn: Boolean = false
)

@Immutable
data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val dataPath: String,
    val obbPath: String,
    val isGrantedSaf: Boolean
)
