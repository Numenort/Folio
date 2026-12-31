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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.engine.DiffSyncEngine
import com.folio.files.engine.FolderDiffEntry
import com.folio.files.engine.FolderDiffResult
import com.folio.files.engine.FolderDiffStatus
import com.folio.files.engine.TextDiffLineKind
import com.folio.files.engine.TextDiffResult
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters

enum class FolderSyncDirection {
    TOP_TO_BOTTOM,
    BOTTOM_TO_TOP,
    TWO_WAY
}

@Immutable
data class FolderDiffUiState(
    val isLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val recursive: Boolean = false,
    val result: FolderDiffResult? = null,
    val error: String? = null
)

@Immutable
data class TextDiffUiState(
    val isLoading: Boolean = true,
    val leftNode: FileNode? = null,
    val rightNode: FileNode? = null,
    val result: TextDiffResult? = null,
    val error: String? = null
)

private enum class DiffFilterTab(val label: String) {
    DIFF_ONLY("全部差异"),
    ONLY_TOP("仅上栏"),
    ONLY_BOTTOM("仅下栏"),
    MODIFIED("有改动"),
    IDENTICAL("完全一致")
}

@Composable
fun FolderDiffOverlay(
    state: FolderDiffUiState?,
    topLabel: String,
    bottomLabel: String,
    onClose: () -> Unit,
    onToggleRecursive: () -> Unit,
    onRefresh: () -> Unit,
    onOpenTextDiff: (FileNode, FileNode) -> Unit,
    onSync: (FolderSyncDirection) -> Unit
) {
    if (state == null) return
    val palette = FolioThemeTokens.palette
    var filterTab by remember { mutableStateOf(DiffFilterTab.DIFF_ONLY) }

    val res = state.result
    val visibleEntries = remember(res, filterTab) {
        val list = res?.entries.orEmpty()
        when (filterTab) {
            DiffFilterTab.DIFF_ONLY -> list.filter { it.isDifferent }
            DiffFilterTab.ONLY_TOP -> list.filter { it.status == FolderDiffStatus.ONLY_TOP }
            DiffFilterTab.ONLY_BOTTOM -> list.filter { it.status == FolderDiffStatus.ONLY_BOTTOM }
            DiffFilterTab.MODIFIED -> list.filter {
                it.status == FolderDiffStatus.TOP_NEWER ||
                    it.status == FolderDiffStatus.BOTTOM_NEWER ||
                    it.status == FolderDiffStatus.DIFFERENT_SIZE
            }
            DiffFilterTab.IDENTICAL -> list.filter { it.status == FolderDiffStatus.IDENTICAL }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceElevated)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "双栏文件夹差异对比",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "上：$topLabel  ↔  下：$bottomLabel${res?.let { " · ${it.elapsedMs}ms" }.orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.recursive) palette.accentSoft else palette.surfaceSubtle)
                        .clickable(onClick = onToggleRecursive)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "含子目录",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (state.recursive) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (state.recursive) palette.accent else palette.textSecondary
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "重新对比", tint = palette.textSecondary, modifier = Modifier.size(19.dp))
                }
            }

            // Filter pills with live counts
            if (res != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val tabs = listOf(
                        DiffFilterTab.DIFF_ONLY to res.totalDiffCount,
                        DiffFilterTab.ONLY_TOP to res.onlyTopCount,
                        DiffFilterTab.ONLY_BOTTOM to res.onlyBottomCount,
                        DiffFilterTab.MODIFIED to res.modifiedCount,
                        DiffFilterTab.IDENTICAL to res.identicalCount
                    )
                    tabs.forEach { (tab, count) ->
                        val active = filterTab == tab
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) palette.accentSoft else palette.surfaceSubtle)
                                .clickable { filterTab = tab }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${tab.label} ($count)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) palette.accent else palette.textSecondary
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
        }

        // Body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Spacer(Modifier.height(10.dp))
                            Text("正在比对上下两栏文件...", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                        }
                    }
                }
                state.error != null -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(state.error, color = palette.danger, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                visibleEntries.isEmpty() -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = palette.success, modifier = Modifier.size(40.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (filterTab == DiffFilterTab.DIFF_ONLY) "上下两个目录内容完全一致" else "该分类下暂无项目",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(top = 6.dp, bottom = 92.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(visibleEntries, key = { it.relativePath }) { entry ->
                            FolderDiffRow(
                                entry = entry,
                                onOpenTextDiff = onOpenTextDiff
                            )
                        }
                    }
                }
            }

            // Bottom Incremental Sync Dock
            if (!state.isLoading && res != null && res.totalDiffCount > 0) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceElevated,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (state.isSyncing) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("正在执行增量同步...", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { onSync(FolderSyncDirection.TOP_TO_BOTTOM) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("上→下同步", fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onSync(FolderSyncDirection.BOTTOM_TO_TOP) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("下→上同步", fontSize = 12.sp, maxLines = 1)
                            }
                            Button(
                                onClick = { onSync(FolderSyncDirection.TWO_WAY) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("双向合并", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderDiffRow(
    entry: FolderDiffEntry,
    onOpenTextDiff: (FileNode, FileNode) -> Unit
) {
    val palette = FolioThemeTokens.palette
    val badgeColor = when (entry.status) {
        FolderDiffStatus.ONLY_TOP -> Color(0xFF2563EB)
        FolderDiffStatus.ONLY_BOTTOM -> Color(0xFF9333EA)
        FolderDiffStatus.TOP_NEWER -> Color(0xFF16A34A)
        FolderDiffStatus.BOTTOM_NEWER -> Color(0xFFD97706)
        FolderDiffStatus.DIFFERENT_SIZE -> palette.danger
        FolderDiffStatus.IDENTICAL -> palette.textMuted
    }
    val displayNode = entry.topNode ?: entry.bottomNode

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceElevated)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (displayNode != null) {
                FileIconBadge(node = displayNode, isSelected = false, size = 34.dp)
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.relativePath,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (entry.isDifferent) FontWeight.Medium else FontWeight.Normal,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val detail = buildString {
                    entry.topNode?.let { t ->
                        append("上: ")
                        append(if (t.isDirectory) "文件夹" else FileFormatters.formatSize(t.size))
                    }
                    if (entry.topNode != null && entry.bottomNode != null) append("  |  ")
                    entry.bottomNode?.let { b ->
                        append("下: ")
                        append(if (b.isDirectory) "文件夹" else FileFormatters.formatSize(b.size))
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(6.dp))
            if (entry.isTextDiffable && entry.isDifferent && entry.topNode != null && entry.bottomNode != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.accentSoft)
                        .clickable { onOpenTextDiff(entry.topNode, entry.bottomNode) }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Difference, contentDescription = null, tint = palette.accent, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("对比", style = MaterialTheme.typography.labelSmall, color = palette.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.width(6.dp))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeColor.copy(alpha = 0.13f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = entry.status.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(start = 58.dp), thickness = 0.5.dp, color = palette.hairline)
    }
}

@Composable
fun TextDiffOverlay(
    state: TextDiffUiState?,
    onClose: () -> Unit
) {
    if (state == null) return
    val palette = FolioThemeTokens.palette
    var onlyChanges by remember(state.result) {
        mutableStateOf(state.result?.isIdentical == false)
    }

    val displayedLines = remember(state.result, onlyChanges) {
        val r = state.result ?: return@remember emptyList()
        if (onlyChanges && !r.isIdentical) {
            DiffSyncEngine.filterChangedWithContext(r.lines, contextLines = 3)
        } else {
            r.lines
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceElevated)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "文本行级对比 (Diff)",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    val subtitle = state.result?.let {
                        "${it.leftTitle}  ↔  ${it.rightTitle}"
                    } ?: "正在读取文本..."
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.result != null && !state.result.isIdentical) {
                    Box(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (onlyChanges) palette.accentSoft else palette.surfaceSubtle)
                            .clickable { onlyChanges = !onlyChanges }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (onlyChanges) "仅看差异" else "显示全文",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (onlyChanges) palette.accent else palette.textSecondary
                        )
                    }
                }
            }

            state.result?.let { r ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF16A34A).copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text("+${r.addedCount} 新增", style = MaterialTheme.typography.labelSmall, color = Color(0xFF16A34A), fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.danger.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text("-${r.removedCount} 删除", style = MaterialTheme.typography.labelSmall, color = palette.danger, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = "${r.unchangedCount} 行相同 · ${r.elapsedMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
        }

        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            }
            state.error != null -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(state.error, color = palette.danger, style = MaterialTheme.typography.bodyMedium)
                }
            }
            state.result?.isIdentical == true -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("两个文本文件内容完全一致（共 ${state.result.unchangedCount} 行）", color = palette.success, style = MaterialTheme.typography.bodyMedium)
                }
            }
            else -> {
                val hScroll = rememberScrollState()
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(displayedLines.size) { index ->
                        val line = displayedLines[index]
                        val bg = when (line.kind) {
                            TextDiffLineKind.ADDED -> Color(0xFF16A34A).copy(alpha = 0.15f)
                            TextDiffLineKind.REMOVED -> palette.danger.copy(alpha = 0.15f)
                            TextDiffLineKind.COLLAPSED -> palette.surfaceSubtle
                            TextDiffLineKind.CONTEXT -> Color.Transparent
                        }
                        val prefix = when (line.kind) {
                            TextDiffLineKind.ADDED -> "+"
                            TextDiffLineKind.REMOVED -> "-"
                            TextDiffLineKind.COLLAPSED -> " "
                            TextDiffLineKind.CONTEXT -> " "
                        }
                        val textColor = when (line.kind) {
                            TextDiffLineKind.ADDED -> Color(0xFF15803D)
                            TextDiffLineKind.REMOVED -> palette.danger
                            TextDiffLineKind.COLLAPSED -> palette.textMuted
                            TextDiffLineKind.CONTEXT -> palette.textPrimary
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 8.dp, vertical = if (line.kind == TextDiffLineKind.COLLAPSED) 5.dp else 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (line.kind != TextDiffLineKind.COLLAPSED) {
                                Text(
                                    text = line.leftLineNo?.toString()?.padStart(4, ' ') ?: "    ",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = palette.textMuted
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = line.rightLineNo?.toString()?.padStart(4, ' ') ?: "    ",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = palette.textMuted
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = prefix,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = textColor
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = line.text,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = textColor,
                                softWrap = false,
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(hScroll)
                            )
                        }
                    }
                }
            }
        }
    }
}
