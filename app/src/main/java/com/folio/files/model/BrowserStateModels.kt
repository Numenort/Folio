package com.folio.files.model

import androidx.compose.runtime.Immutable

enum class SortField {
    NAME,
    DATE,
    SIZE,
    TYPE
}

enum class SortDirection {
    ASC,
    DESC
}

enum class ViewDensity {
    COMFORTABLE,
    COMPACT,
    GRID
}

@Immutable
data class SortConfig(
    val field: SortField = SortField.NAME,
    val direction: SortDirection = SortDirection.ASC,
    val foldersFirst: Boolean = true,
    val showHidden: Boolean = false
)

@Immutable
data class TabPreviewRow(
    val name: String,
    val isDirectory: Boolean,
    val extension: String = "",
    val meta: String = ""
)

@Immutable
data class BrowserTab(
    val id: String,
    val currentPath: String,
    val title: String,
    val backStack: List<String> = emptyList(),
    val scrollIndexByPath: Map<String, Int> = emptyMap(),
    val itemCount: Int = 0,
    val previewRows: List<TabPreviewRow> = emptyList(),
    val lastVisitedMs: Long = System.currentTimeMillis(),
    val remoteUrl: String? = null,
    val remoteHostLabel: String? = null,
    val isRemoteScreenActive: Boolean = false
) {
    val isRemoteWebTab: Boolean
        get() = !remoteUrl.isNullOrBlank()
}

enum class ClipboardOperation {
    COPY,
    MOVE
}

@Immutable
data class ClipboardState(
    val operation: ClipboardOperation,
    val items: List<FileNode>
)

enum class TransferOpType {
    COPY,
    MOVE,
    DELETE
}

@Immutable
data class TransferTask(
    val id: String,
    val type: TransferOpType,
    val currentItemName: String,
    val completedItems: Int,
    val totalItems: Int,
    val bytesProcessed: Long,
    val totalBytes: Long,
    val destinationPath: String = "",
    val isFinished: Boolean = false,
    val errorMessage: String? = null
) {
    val progress: Float
        get() = when {
            totalBytes > 0L -> (bytesProcessed.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            totalItems > 0 -> (completedItems.toFloat() / totalItems.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

enum class ShizukuStatus {
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    CONNECTING,
    READY,
    ERROR
}

enum class DirectoryAccessState {
    ACCESSIBLE,
    NEEDS_STORAGE_PERMISSION,
    NEEDS_RESTRICTED_ACCESS,
    PARTIAL_SAF_ACCESS,
    ERROR
}
