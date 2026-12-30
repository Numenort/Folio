package com.folio.files.model

import androidx.compose.runtime.Immutable

@Immutable
data class StorageUsageItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val bytes: Long,
    val fraction: Float,
    val colorIndex: Int,
    val fileCount: Int = 0,
    val node: FileNode? = null,
    val isOthersGroup: Boolean = false,
    val othersCount: Int = 0,
    val isSystemVirtual: Boolean = false,
    val subtitleOverride: String? = null
)

@Immutable
data class DonutSlice(
    val id: String,
    val label: String,
    val path: String?,
    val isDirectory: Boolean,
    val bytes: Long,
    val fraction: Float,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
    val colorIndex: Int,
    val isOthersGroup: Boolean = false,
    val othersCount: Int = 0,
    val isSystemVirtual: Boolean = false,
    val node: FileNode? = null
)

@Immutable
data class StorageAnalysisState(
    val path: String = "",
    val totalBytes: Long = 0L,
    val scannedUserBytes: Long = 0L,
    val systemAndAppsBytes: Long = 0L,
    val volumeTotalBytes: Long = 0L,
    val totalFileCount: Int = 0,
    val includesRestrictedAndroidDirs: Boolean = false,
    val skippedRestrictedAndroidDirs: Boolean = false,
    val slices: List<DonutSlice> = emptyList(),
    val rankedItems: List<StorageUsageItem> = emptyList(),
    val isScanning: Boolean = false,
    val errorMessage: String? = null
)
