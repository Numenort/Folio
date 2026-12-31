package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.engine.DuplicateGroup
import com.folio.files.engine.DuplicateScanResult
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters

enum class AnalyticsSubTab {
    DONUT,
    LARGE_FILES,
    DUPLICATES
}

enum class RecentCategoryFilter(val label: String) {
    ALL("全部"),
    IMAGE("图片"),
    VIDEO("视频"),
    AUDIO("音频"),
    DOC("文档/PDF"),
    ARCHIVE("压缩包"),
    APK("安装包")
}

@Composable
fun AnalyticsTabStrip(
    selectedTab: AnalyticsSubTab,
    onSelectTab: (AnalyticsSubTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.surfaceElevated)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(palette.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        listOf(
            AnalyticsSubTab.DONUT to "空间圆环",
            AnalyticsSubTab.LARGE_FILES to "大文件 Top 50",
            AnalyticsSubTab.DUPLICATES to "重复文件"
        ).forEach { (tab, title) ->
            val active = tab == selectedTab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (active) palette.surfaceElevated else Color.Transparent)
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) palette.accent else palette.textSecondary
                )
            }
        }
    }
}

@Composable
fun RecentsFilesView(
    files: List<FileNode>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onFileClick: (FileNode) -> Unit,
    onLocateFolder: (FileNode) -> Unit,
    onDeleteFile: (FileNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    var filter by remember { mutableStateOf(RecentCategoryFilter.ALL) }

    val filtered = remember(files, filter) {
        when (filter) {
            RecentCategoryFilter.ALL -> files
            RecentCategoryFilter.IMAGE -> files.filter { it.category == FileCategory.IMAGE }
            RecentCategoryFilter.VIDEO -> files.filter { it.category == FileCategory.VIDEO }
            RecentCategoryFilter.AUDIO -> files.filter { it.category == FileCategory.AUDIO }
            RecentCategoryFilter.DOC -> files.filter {
                it.category == FileCategory.PDF || it.category == FileCategory.DOCUMENT || it.category == FileCategory.CODE
            }
            RecentCategoryFilter.ARCHIVE -> files.filter { it.category == FileCategory.ARCHIVE }
            RecentCategoryFilter.APK -> files.filter { it.category == FileCategory.APK }
        }
    }

    val grouped = remember(filtered) {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val sections = LinkedHashMap<String, MutableList<FileNode>>()
        for (node in filtered) {
            val age = (now - node.lastModified).coerceAtLeast(0L)
            val bucket = when {
                age < dayMs -> "24 小时内"
                age < 7L * dayMs -> "最近 7 天"
                age < 30L * dayMs -> "最近 30 天"
                else -> "更早"
            }
            sections.getOrPut(bucket) { ArrayList() }.add(node)
        }
        sections
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        // Filter chips + refresh
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceElevated)
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RecentCategoryFilter.entries.forEach { cat ->
                    val active = cat == filter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) palette.accentSoft else palette.surfaceSubtle)
                            .clickable { filter = cat }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) palette.accent else palette.textSecondary
                        )
                    }
                }
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新最近文件", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

        when {
            isLoading && files.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            }
            filtered.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = palette.textMuted.copy(alpha = 0.6f), modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("暂无符合条件的最近文件", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    grouped.forEach { (sectionTitle, sectionNodes) ->
                        item(key = "__hdr_$sectionTitle") {
                            Text(
                                text = "$sectionTitle (${sectionNodes.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
                            )
                        }
                        items(sectionNodes, key = { it.path }) { node ->
                            InsightFileRow(
                                node = node,
                                rankBadge = null,
                                onClick = { onFileClick(node) },
                                onLocate = { onLocateFolder(node) },
                                onDelete = { onDeleteFile(node) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LargeFilesView(
    files: List<FileNode>,
    isScanning: Boolean,
    onRescan: () -> Unit,
    onFileClick: (FileNode) -> Unit,
    onLocateFolder: (FileNode) -> Unit,
    onDeleteFile: (FileNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val totalTopBytes = remember(files) { files.sumOf { it.size.coerceAtLeast(0L) } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isScanning) "正在扫描全盘大文件..." else "最大的 ${files.size} 个文件 · 共 ${FileFormatters.formatSize(totalTopBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = "点击预览文件，右侧可定位目录或安全删除",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
            IconButton(onClick = onRescan, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "重新扫描", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
            }
        }

        if (isScanning && files.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("正在极速扫描 Top 50 大文件...", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                }
            }
        } else if (files.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("未发现大文件", color = palette.textMuted)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 84.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(files, key = { _, n -> n.path }) { index, node ->
                    InsightFileRow(
                        node = node,
                        rankBadge = "#${index + 1}",
                        onClick = { onFileClick(node) },
                        onLocate = { onLocateFolder(node) },
                        onDelete = { onDeleteFile(node) }
                    )
                }
            }
        }
    }
}

@Composable
fun DuplicateFilesView(
    result: DuplicateScanResult,
    isScanning: Boolean,
    onRescan: () -> Unit,
    onFileClick: (FileNode) -> Unit,
    onLocateFolder: (FileNode) -> Unit,
    onDeleteNodes: (List<FileNode>) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    var selectedForCleanup by remember(result) { mutableStateOf<Set<String>>(emptySet()) }

    val selectedNodes = remember(result, selectedForCleanup) {
        result.groups.flatMap { it.files }.filter { it.path in selectedForCleanup }
    }
    val selectedBytes = remember(selectedNodes) { selectedNodes.sumOf { it.size.coerceAtLeast(0L) } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isScanning) {
                            "正在三阶段哈希比对重复文件..."
                        } else if (result.groups.isEmpty()) {
                            "未发现重复文件（已扫描 ${result.scannedFiles} 个文件）"
                        } else {
                            "发现 ${result.groups.size} 组重复 · 可释放 ${FileFormatters.formatSize(result.totalReclaimableBytes)}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "SHA-256 内容完全一致才会归为重复组",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
                if (!isScanning && result.groups.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            // Keep newest file in each duplicate group, select older copies
                            val autoPick = result.groups.flatMap { g -> g.files.drop(1) }.map { it.path }.toSet()
                            selectedForCleanup = if (selectedForCleanup == autoPick) emptySet() else autoPick
                        }
                    ) {
                        Text("勾选冗余副本", color = palette.accent)
                    }
                }
                IconButton(onClick = onRescan, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "重新扫描", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                }
            }

            when {
                isScanning -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Spacer(Modifier.height(10.dp))
                            Text("按文件大小 → 局部指纹 → SHA-256 精确核验中...", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                        }
                    }
                }
                result.groups.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("空间非常整洁，没有重复文件", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(result.groups, key = { it.sha256 }) { group ->
                            DuplicateGroupCard(
                                group = group,
                                selectedPaths = selectedForCleanup,
                                onToggleSelect = { path ->
                                    selectedForCleanup = if (path in selectedForCleanup) {
                                        selectedForCleanup - path
                                    } else {
                                        selectedForCleanup + path
                                    }
                                },
                                onFileClick = onFileClick,
                                onLocateFolder = onLocateFolder
                            )
                        }
                    }
                }
            }
        }

        if (selectedNodes.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "已选 ${selectedNodes.size} 个副本 · ${FileFormatters.formatSize(selectedBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onDeleteNodes(selectedNodes) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("安全删除")
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroup,
    selectedPaths: Set<String>,
    onToggleSelect: (String) -> Unit,
    onFileClick: (FileNode) -> Unit,
    onLocateFolder: (FileNode) -> Unit
) {
    val palette = FolioThemeTokens.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceElevated)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(14.dp))
            .padding(vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${group.files.size} 份完全相同 · 单份 ${FileFormatters.formatSize(group.fileSize)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "可省 ${FileFormatters.formatSize(group.reclaimableBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.warning
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), thickness = 0.5.dp, color = palette.hairline)
        group.files.forEachIndexed { idx, node ->
            val selected = node.path in selectedPaths
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (selected) palette.accentSoft.copy(alpha = 0.45f) else Color.Transparent)
                    .clickable { onFileClick(node) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onToggleSelect(node.path) }
                ) {
                    FileIconBadge(node = node, isSelected = selected, size = 34.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (idx == 0) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "最新",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.success
                            )
                        }
                    }
                    Text(
                        text = node.parentPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onLocateFolder(node) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.FolderSpecial, contentDescription = "定位目录", tint = palette.textMuted, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun InsightFileRow(
    node: FileNode,
    rankBadge: String?,
    onClick: () -> Unit,
    onLocate: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceElevated)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (rankBadge != null) {
                Text(
                    text = rankBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    modifier = Modifier.width(30.dp)
                )
            }
            FileIconBadge(node = node, isSelected = false, size = 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val folderHint = node.parentPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" }
                Text(
                    text = "${FileFormatters.formatSize(node.size)} · ${FileFormatters.formatRelativeDate(node.lastModified)} · $folderHint",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onLocate, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.FolderSpecial, contentDescription = "定位目录", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = palette.danger, modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = if (rankBadge != null) 94.dp else 64.dp),
            thickness = 0.5.dp,
            color = palette.hairline
        )
    }
}
