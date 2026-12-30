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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.folio.files.data.FinderTagColor
import com.folio.files.engine.PathRouter
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters

/**
 * Tiny Finder-style colored dots rendered next to tagged filenames with zero extra layout overhead
 * when [tags] is empty.
 */
@Composable
fun FinderTagDots(
    tags: Set<FinderTagColor>,
    dotSize: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    if (tags.isEmpty()) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FinderTagColor.entries.forEach { tag ->
            if (tag in tags) {
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(tag.color)
                )
            }
        }
    }
}

@Composable
fun TagPickerBottomSheet(
    targets: List<FileNode>,
    tagsByPath: Map<String, Set<FinderTagColor>>,
    onToggleTag: (FinderTagColor) -> Unit,
    onClearAllTags: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val normPaths = targets.map { PathRouter.normalize(it.path) }
    val title = if (targets.size == 1) "为「${targets.first().name}」设置标签" else "为选中的 ${targets.size} 项设置彩色标签"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onClearAllTags(); onDismiss() }) {
                    Text("清空标签", color = palette.textMuted)
                }
            }
            Text(
                text = "可同时勾选多个颜色标签，侧边栏支持按颜色跨目录聚合查看",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
            Spacer(Modifier.height(12.dp))

            FinderTagColor.entries.forEach { tag ->
                val countWithTag = normPaths.count { tag in tagsByPath[it].orEmpty() }
                val allHave = countWithTag == normPaths.size && normPaths.isNotEmpty()
                val partial = countWithTag in 1 until normPaths.size

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (allHave) tag.color.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable { onToggleTag(tag) }
                        .padding(horizontal = 10.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(tag.color)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = tag.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (allHave) FontWeight.SemiBold else FontWeight.Normal,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    when {
                        allHave -> Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "已标记",
                            tint = tag.color,
                            modifier = Modifier.size(19.dp)
                        )
                        partial -> Text(
                            text = "部分 ($countWithTag/${normPaths.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
fun TaggedFilesScreen(
    activeTag: FinderTagColor,
    tagCounts: Map<FinderTagColor, Int>,
    files: List<FileNode>,
    tagsByPath: Map<String, Set<FinderTagColor>>,
    isLoading: Boolean,
    onSelectTag: (FinderTagColor) -> Unit,
    onFileClick: (FileNode) -> Unit,
    onLocateFolder: (FileNode) -> Unit,
    onRemoveTag: (FileNode, FinderTagColor) -> Unit,
    onDeleteFile: (FileNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        // Horizontal color tag switcher bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceElevated)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FinderTagColor.entries.forEach { tag ->
                val active = tag == activeTag
                val count = tagCounts[tag] ?: 0
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) tag.color.copy(alpha = 0.16f) else palette.surfaceSubtle)
                        .border(
                            width = if (active) 1.dp else 0.dp,
                            color = if (active) tag.color.copy(alpha = 0.6f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectTag(tag) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(tag.color)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (count > 0) "${tag.label} ($count)" else tag.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) tag.color else palette.textSecondary
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

        when {
            isLoading && files.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            }
            files.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Label,
                        contentDescription = null,
                        tint = activeTag.color.copy(alpha = 0.45f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "「${activeTag.label}」标签下暂无文件",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "可在文件菜单或多选底部栏为文件/文件夹添加彩色标签",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(files, key = { it.path }) { node ->
                        val nodeTags = tagsByPath[PathRouter.normalize(node.path)].orEmpty()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surfaceElevated)
                                .clickable { onFileClick(node) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FileIconBadge(node = node, isSelected = false, size = 38.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = node.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (nodeTags.isNotEmpty()) {
                                            Spacer(Modifier.width(6.dp))
                                            FinderTagDots(tags = nodeTags)
                                        }
                                    }
                                    val folderHint = node.parentPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" }
                                    val sizePart = if (node.isDirectory) "文件夹" else FileFormatters.formatSize(node.size)
                                    Text(
                                        text = "$sizePart · $folderHint",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onLocateFolder(node) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.FolderSpecial, contentDescription = "定位目录", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onRemoveTag(node, activeTag) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "移除此标签", tint = palette.textMuted, modifier = Modifier.size(17.dp))
                                }
                                IconButton(onClick = { onDeleteFile(node) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = palette.danger, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 64.dp),
                                thickness = 0.5.dp,
                                color = palette.hairline
                            )
                        }
                    }
                }
            }
        }
    }
}
