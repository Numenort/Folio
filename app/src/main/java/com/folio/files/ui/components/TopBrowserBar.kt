package com.folio.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.model.BreadcrumbSegment
import com.folio.files.model.BrowserTab
import com.folio.files.model.TransferOpType
import com.folio.files.model.TransferTask
import com.folio.files.ui.theme.FolioThemeTokens

@Composable
fun TopBrowserBar(
    breadcrumbs: List<BreadcrumbSegment>,
    tabs: List<BrowserTab>,
    activeTabId: String,
    isSearchActive: Boolean,
    searchQuery: String,
    isDeepSearch: Boolean,
    isSearchingDeep: Boolean,
    itemCount: Int,
    transferTask: TransferTask?,
    showTabStrip: Boolean,
    isUsageChartMode: Boolean,
    isRecentsMode: Boolean = false,
    isTrashMode: Boolean = false,
    isLanServerRunning: Boolean = false,
    onOpenDrawer: () -> Unit,
    onOpenLanTransfer: () -> Unit = {},
    onBreadcrumbClick: (String) -> Unit,
    onBreadcrumbLongClick: () -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleDeepSearch: (Boolean) -> Unit,
    onOpenSortSheet: () -> Unit,
    onToggleUsageChart: () -> Unit,
    onToggleTabStrip: () -> Unit,
    onSwitchTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onAddTab: () -> Unit,
    onCancelTransfer: () -> Unit
) {
    val palette = FolioThemeTokens.palette

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceElevated)
            .statusBarsPadding()
    ) {
        if (isSearchActive) {
            SearchTopRow(
                query = searchQuery,
                isDeepSearch = isDeepSearch,
                isSearchingDeep = isSearchingDeep,
                onQueryChange = onSearchQueryChange,
                onToggleDeepSearch = onToggleDeepSearch,
                onClose = { onToggleSearch(false) }
            )
        } else {
            // Primary compact header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenDrawer) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = "打开侧边栏",
                        tint = palette.textPrimary
                    )
                }

                // Active folder title + count
                val isSpecialView = isRecentsMode || isTrashMode
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = { if (!isSpecialView) onBreadcrumbLongClick() },
                            onLongClick = { if (!isSpecialView) onBreadcrumbLongClick() }
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = when {
                            isTrashMode -> "本地回收站"
                            isRecentsMode -> "最近文件"
                            else -> breadcrumbs.lastOrNull()?.label ?: "Folio"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            isTrashMode -> "保留 30 天 · $itemCount 项"
                            isRecentsMode -> "按修改时间排序 · $itemCount 项"
                            else -> "$itemCount 项"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1
                    )
                }

                IconButton(onClick = onOpenLanTransfer) {
                    Icon(
                        imageVector = Icons.Rounded.Devices,
                        contentDescription = "局域网快传",
                        tint = if (isLanServerRunning) palette.success else palette.textPrimary
                    )
                }

                // Tab count badge (one-tap to reveal multi-tab strip or open new tab)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleTabStrip)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .border(
                                width = 1.6.dp,
                                color = if (tabs.size > 1 || showTabStrip) palette.accent else palette.textSecondary,
                                shape = RoundedCornerShape(6.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${tabs.size}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tabs.size > 1 || showTabStrip) palette.accent else palette.textSecondary
                        )
                    }
                }

                IconButton(onClick = onToggleUsageChart) {
                    Icon(
                        imageVector = Icons.Rounded.DonutLarge,
                        contentDescription = "空间占用圆环",
                        tint = if (isUsageChartMode) palette.accent else palette.textPrimary
                    )
                }

                IconButton(onClick = { onToggleSearch(true) }) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "搜索",
                        tint = palette.textPrimary
                    )
                }

                IconButton(onClick = onOpenSortSheet) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "排序与视图",
                        tint = palette.textPrimary
                    )
                }
            }

            // Desktop-style horizontal Breadcrumb Bar
            if (!isRecentsMode && !isTrashMode) {
                BreadcrumbStrip(
                    breadcrumbs = breadcrumbs,
                    onSegmentClick = onBreadcrumbClick,
                    onLongClick = onBreadcrumbLongClick
                )
            }
        }

        // Collapsible multi-tab strip (always shown when >=2 tabs or user toggled)
        AnimatedVisibility(
            visible = !isSearchActive && (showTabStrip || tabs.size > 1),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            TabStripRow(
                tabs = tabs,
                activeTabId = activeTabId,
                onSwitchTab = onSwitchTab,
                onCloseTab = onCloseTab,
                onAddTab = onAddTab
            )
        }

        // Non-blocking background transfer progress bar
        AnimatedVisibility(
            visible = transferTask != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            transferTask?.let { task ->
                TransferProgressBanner(task = task, onCancel = onCancelTransfer)
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
    }
}

@Composable
private fun BreadcrumbStrip(
    breadcrumbs: List<BreadcrumbSegment>,
    onSegmentClick: (String) -> Unit,
    onLongClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val scrollState = rememberScrollState()

    LaunchedEffect(breadcrumbs) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .combinedClickable(onClick = {}, onLongClick = onLongClick)
            .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        breadcrumbs.forEachIndexed { index, segment ->
            val isLast = index == breadcrumbs.lastIndex
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isLast) palette.accentSoft.copy(alpha = 0.7f) else palette.surfaceSubtle)
                    .clickable(enabled = !isLast) { onSegmentClick(segment.path) }
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = segment.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isLast) palette.accent else palette.textSecondary,
                    maxLines = 1
                )
            }
            if (!isLast) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun TabStripRow(
    tabs: List<BrowserTab>,
    activeTabId: String,
    onSwitchTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onAddTab: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val scrollState = rememberScrollState()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        tabs.forEach { tab ->
            val isActive = tab.id == activeTabId
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isActive) palette.textPrimary else palette.surfaceSubtle)
                    .clickable { onSwitchTab(tab.id) }
                    .padding(start = 10.dp, end = if (tabs.size > 1) 6.dp else 10.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tab.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isActive) palette.surfaceElevated else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tabs.size > 1) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭标签",
                        tint = if (isActive) palette.surfaceElevated.copy(alpha = 0.75f) else palette.textMuted,
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .clickable { onCloseTab(tab.id) }
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.surfaceSubtle)
                .clickable(onClick = onAddTab),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "新建标签页",
                tint = palette.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun SearchTopRow(
    query: String,
    isDeepSearch: Boolean,
    isSearchingDeep: Boolean,
    onQueryChange: (String) -> Unit,
    onToggleDeepSearch: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "关闭搜索",
                    tint = palette.textPrimary
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceSubtle)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = if (isDeepSearch) "递归搜索当前及子目录..." else "即时过滤当前目录...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textMuted
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }

            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清空",
                        tint = palette.textSecondary
                    )
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 52.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchModeChip(
                label = "当前目录即时筛选",
                selected = !isDeepSearch,
                onClick = { onToggleDeepSearch(false) }
            )
            SearchModeChip(
                label = "包含子目录搜索",
                selected = isDeepSearch,
                onClick = { onToggleDeepSearch(true) }
            )
        }

        if (isSearchingDeep) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = palette.accent,
                trackColor = palette.surfaceSubtle
            )
        }
    }
}

@Composable
private fun SearchModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) palette.accent else palette.textSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun TransferProgressBanner(
    task: TransferTask,
    onCancel: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val verb = when (task.type) {
        TransferOpType.COPY -> "正在复制"
        TransferOpType.MOVE -> "正在移动"
        TransferOpType.DELETE -> "正在删除"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.accentSoft.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$verb (${task.completedItems}/${task.totalItems}) · ${task.currentItemName}",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "取消",
                style = MaterialTheme.typography.labelMedium,
                color = palette.danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        if (task.totalBytes > 0L || task.totalItems > 1) {
            LinearProgressIndicator(
                progress = { task.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = palette.accent,
                trackColor = palette.surfaceSubtle
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = palette.accent,
                trackColor = palette.surfaceSubtle
            )
        }
    }
}
