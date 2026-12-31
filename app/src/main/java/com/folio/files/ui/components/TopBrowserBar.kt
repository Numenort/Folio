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
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.folio.files.data.AppThemeStyle
import com.folio.files.data.FinderTagColor
import com.folio.files.model.BreadcrumbSegment
import com.folio.files.model.BrowserTab
import com.folio.files.model.CategoryFilterPreset
import com.folio.files.model.FileSearchFilter
import com.folio.files.model.SearchScopeMode
import com.folio.files.model.SizeFilterPreset
import com.folio.files.model.TimeFilterPreset
import com.folio.files.model.TransferOpType
import com.folio.files.model.TransferTask
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics

@Composable
fun TopBrowserBar(
    breadcrumbs: List<BreadcrumbSegment>,
    tabs: List<BrowserTab>,
    activeTabId: String,
    isSearchActive: Boolean,
    searchQuery: String,
    searchScopeMode: SearchScopeMode = SearchScopeMode.CURRENT_DIR,
    searchFilter: FileSearchFilter = FileSearchFilter(),
    contentSearchCaseSensitive: Boolean = false,
    contentSearchRegex: Boolean = false,
    isSearchingDeep: Boolean,
    searchLocationLabel: String = "当前目录",
    canIncludeRestrictedInSearch: Boolean = false,
    searchIncludeRestricted: Boolean = false,
    searchElapsedMs: Long = 0L,
    searchResultTruncated: Boolean = false,
    itemCount: Int,
    transferTask: TransferTask?,
    showTabStrip: Boolean,
    isUsageChartMode: Boolean,
    isRecentsMode: Boolean = false,
    isTrashMode: Boolean = false,
    isVaultMode: Boolean = false,
    isSplitPaneMode: Boolean = false,
    activeTagTitle: String? = null,
    isLanServerRunning: Boolean = false,
    hasAppUpdate: Boolean = false,
    isPermanentSidebarShown: Boolean = false,
    activeRemoteTab: BrowserTab? = null,
    hasAnyRemoteTab: Boolean = false,
    onOpenDrawer: () -> Unit,
    onOpenLanTransfer: () -> Unit = {},
    onOpenQrScanner: () -> Unit = {},
    onSwitchToLocalHome: () -> Unit = {},
    onReloadRemoteTab: () -> Unit = {},
    onCloseRemoteTab: () -> Unit = {},
    onToggleSplitPane: () -> Unit = {},
    onBreadcrumbClick: (String) -> Unit,
    onBreadcrumbLongClick: () -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectSearchScope: (SearchScopeMode) -> Unit = {},
    onUpdateSearchFilter: ((FileSearchFilter) -> FileSearchFilter) -> Unit = {},
    onToggleContentCaseSensitive: () -> Unit = {},
    onToggleContentRegex: () -> Unit = {},
    onToggleSearchIncludeRestricted: () -> Unit = {},
    onOpenSortSheet: () -> Unit,
    onToggleUsageChart: () -> Unit,
    onToggleTabStrip: () -> Unit,
    onLongClickTabBadge: () -> Unit = {},
    onSwitchTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onAddTab: () -> Unit,
    onCancelTransfer: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val themeStyle = FolioThemeTokens.style
    val adaptive = LocalFolioAdaptiveMetrics.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceElevated)
    ) {
        if (themeStyle != AppThemeStyle.DEFAULT) {
            TopBarSeasonalBackdrop(
                style = themeStyle,
                modifier = Modifier.matchParentSize()
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
        if (activeRemoteTab != null) {
            // Sleek Remote LAN Web Tab Bar — stays docked above the WebView (even during screen control!)
            // so switching back to local Home or any other tab is ALWAYS 1 tap away.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenDrawer, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = if (adaptive.usePermanentSidebar) Icons.AutoMirrored.Rounded.ViewSidebar else Icons.Rounded.Menu,
                        contentDescription = if (adaptive.usePermanentSidebar) "切换左侧边栏" else "打开侧边栏",
                        tint = if (adaptive.usePermanentSidebar && isPermanentSidebarShown) palette.accent else palette.textPrimary
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(palette.success)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = activeRemoteTab.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (activeRemoteTab.isRemoteScreenActive) {
                            "实时控屏中 · 可随时切换标签页"
                        } else {
                            activeRemoteTab.remoteHostLabel ?: "局域网远程设备"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeRemoteTab.isRemoteScreenActive) palette.success else palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 1-tap instant switch back to local Home tab without closing the remote connection!
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.accentSoft)
                        .clickable(onClick = onSwitchToLocalHome)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "切回主页",
                        tint = palette.accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "主页",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                }

                Spacer(Modifier.width(2.dp))

                // Tab count badge (always accessible even while controlling screen!)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = onToggleTabStrip,
                            onLongClick = onLongClickTabBadge
                        )
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .border(
                                width = 1.6.dp,
                                color = palette.success,
                                shape = RoundedCornerShape(6.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${tabs.size}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.success
                        )
                    }
                }

                IconButton(onClick = onReloadRemoteTab, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新远程页面",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(onClick = onOpenQrScanner, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = "扫码连接新设备",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                if (tabs.size > 1) {
                    IconButton(onClick = onCloseRemoteTab, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭远程标签页",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        } else if (isSearchActive) {
            SearchTopRow(
                query = searchQuery,
                scopeMode = searchScopeMode,
                filter = searchFilter,
                contentCaseSensitive = contentSearchCaseSensitive,
                contentRegex = contentSearchRegex,
                isSearchingDeep = isSearchingDeep,
                locationLabel = searchLocationLabel,
                canIncludeRestricted = canIncludeRestrictedInSearch,
                includeRestricted = searchIncludeRestricted,
                resultCount = itemCount,
                elapsedMs = searchElapsedMs,
                resultTruncated = searchResultTruncated,
                onQueryChange = onSearchQueryChange,
                onSelectScope = onSelectSearchScope,
                onUpdateFilter = onUpdateSearchFilter,
                onToggleContentCaseSensitive = onToggleContentCaseSensitive,
                onToggleContentRegex = onToggleContentRegex,
                onToggleIncludeRestricted = onToggleSearchIncludeRestricted,
                onClose = { onToggleSearch(false) }
            )
        } else {
            // Primary compact header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenDrawer, modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (adaptive.usePermanentSidebar) Icons.AutoMirrored.Rounded.ViewSidebar else Icons.Rounded.Menu,
                            contentDescription = if (adaptive.usePermanentSidebar) "切换左侧边栏" else "打开侧边栏",
                            tint = if (adaptive.usePermanentSidebar && isPermanentSidebarShown) palette.accent else palette.textPrimary
                        )
                        if (hasAppUpdate && !isPermanentSidebarShown) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.success)
                            )
                        }
                    }
                }

                // Active folder title + count
                val isSpecialView = isRecentsMode || isTrashMode || isVaultMode || activeTagTitle != null
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = { if (!isSpecialView) onBreadcrumbLongClick() },
                            onLongClick = { if (!isSpecialView) onBreadcrumbLongClick() }
                        )
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (themeStyle != AppThemeStyle.DEFAULT) {
                            ThemeStyleBadgeIcon(style = themeStyle, size = 18.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = when {
                                isVaultMode -> "隐私保险箱"
                                isTrashMode -> "本地回收站"
                                isRecentsMode -> "最近文件"
                                activeTagTitle != null -> "标签 · $activeTagTitle"
                                isSplitPaneMode -> if (adaptive.useSideBySideSplitPane) "左右双栏分屏" else "上下双栏分屏"
                                else -> breadcrumbs.lastOrNull()?.label ?: "Folio"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = when {
                            isVaultMode -> "AES-256-GCM 硬件加密 · 防截屏"
                            isTrashMode -> "保留 30 天 · $itemCount 项"
                            isRecentsMode -> "按修改时间排序 · $itemCount 项"
                            activeTagTitle != null -> "跨目录聚合 · $itemCount 项"
                            isSplitPaneMode -> if (adaptive.useSideBySideSplitPane) "拖动中轴调宽 · 选中可一键左右互传" else "长按选中后可一键跨栏复制/移动"
                            else -> "$itemCount 项"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1
                    )
                }

                IconButton(onClick = onToggleSplitPane, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ViewAgenda,
                        contentDescription = "上下双栏分屏",
                        tint = if (isSplitPaneMode) palette.accent else palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(onClick = onOpenLanTransfer, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Devices,
                        contentDescription = "局域网快传",
                        tint = if (isLanServerRunning) palette.success else palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Browser-style tab count badge: tap opens visual Multi-Page Switcher, long-press spawns new page
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = onToggleTabStrip,
                            onLongClick = onLongClickTabBadge
                        )
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box {
                        Box(
                            modifier = Modifier
                                .size(21.dp)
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
                        if (hasAnyRemoteTab) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.success)
                            )
                        }
                    }
                }

                IconButton(onClick = onToggleUsageChart, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DonutLarge,
                        contentDescription = "空间占用圆环",
                        tint = if (isUsageChartMode) palette.accent else palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(onClick = { onToggleSearch(true) }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "搜索",
                        tint = if (searchFilter.isActive) palette.accent else palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(onClick = onOpenSortSheet, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "排序与视图",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Desktop-style horizontal Breadcrumb Bar
            if (!isRecentsMode && !isTrashMode && !isVaultMode && activeTagTitle == null && !isSplitPaneMode) {
                BreadcrumbStrip(
                    breadcrumbs = breadcrumbs,
                    onSegmentClick = onBreadcrumbClick,
                    onLongClick = onBreadcrumbLongClick
                )
            }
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
private fun SearchTopRow(
    query: String,
    scopeMode: SearchScopeMode,
    filter: FileSearchFilter,
    contentCaseSensitive: Boolean,
    contentRegex: Boolean,
    isSearchingDeep: Boolean,
    locationLabel: String,
    canIncludeRestricted: Boolean,
    includeRestricted: Boolean,
    resultCount: Int,
    elapsedMs: Long,
    resultTruncated: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectScope: (SearchScopeMode) -> Unit,
    onUpdateFilter: ((FileSearchFilter) -> FileSearchFilter) -> Unit,
    onToggleContentCaseSensitive: () -> Unit,
    onToggleContentRegex: () -> Unit,
    onToggleIncludeRestricted: () -> Unit,
    onClose: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val focusRequester = remember { FocusRequester() }
    var showFilterPanel by remember { mutableStateOf(filter.isActive) }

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
                        text = when (scopeMode) {
                            SearchScopeMode.CURRENT_DIR -> "筛选当前目录文件名..."
                            SearchScopeMode.SUBDIRS -> "递归搜索当前及子目录..."
                            SearchScopeMode.CONTENT_GREP -> "输入全文关键词或正则（Grep）..."
                        },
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
                Spacer(Modifier.width(6.dp))
            }
        }

        // Scope chips + Filter toggle or Grep options
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchScopeMode.entries.forEach { mode ->
                SearchModeChip(
                    label = mode.label,
                    selected = scopeMode == mode,
                    onClick = { onSelectScope(mode) }
                )
            }
            if (scopeMode == SearchScopeMode.CONTENT_GREP) {
                SearchModeChip(
                    label = "区分大小写",
                    selected = contentCaseSensitive,
                    onClick = onToggleContentCaseSensitive
                )
                SearchModeChip(
                    label = "正则",
                    selected = contentRegex,
                    onClick = onToggleContentRegex
                )
            } else {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (showFilterPanel || filter.isActive) palette.accentSoft else palette.surfaceSubtle)
                        .clickable { showFilterPanel = !showFilterPanel }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FilterList,
                        contentDescription = "高级条件筛选",
                        tint = if (showFilterPanel || filter.isActive) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (filter.isActive) "条件 (${filter.activeCount})" else "条件筛选",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (filter.isActive) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (showFilterPanel || filter.isActive) palette.accent else palette.textSecondary
                    )
                }
                if (scopeMode == SearchScopeMode.SUBDIRS && canIncludeRestricted) {
                    SearchModeChip(
                        label = "含 Android/data",
                        selected = includeRestricted,
                        onClick = onToggleIncludeRestricted
                    )
                }
            }
        }

        // Concise search scope & speed telemetry line
        if (scopeMode != SearchScopeMode.CONTENT_GREP) {
            val hasCriteria = query.isNotBlank() || filter.isActive
            val statusLine = when (scopeMode) {
                SearchScopeMode.CURRENT_DIR -> {
                    "范围：$locationLabel（仅当前目录） · $resultCount 项"
                }
                SearchScopeMode.SUBDIRS -> {
                    if (!hasCriteria) {
                        "范围：$locationLabel 及子目录 · 索引 + 多线程极速搜索"
                    } else {
                        val restrictedNote = when {
                            canIncludeRestricted && includeRestricted -> " + Android/data"
                            canIncludeRestricted -> "，不含 Android/data"
                            else -> ""
                        }
                        val countStr = if (resultTruncated) "$resultCount+" else "$resultCount"
                        val timeStr = if (elapsedMs > 0L) {
                            if (elapsedMs < 1000L) " · ${elapsedMs}ms"
                            else " · ${"%.2f".format(elapsedMs / 1000.0)}s"
                        } else ""
                        val stateStr = if (isSearchingDeep) "正在搜索 · " else ""
                        "${stateStr}范围：$locationLabel（含子目录$restrictedNote）· $countStr 项$timeStr"
                    }
                }
                SearchScopeMode.CONTENT_GREP -> ""
            }
            if (statusLine.isNotEmpty()) {
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
                )
            }
        }

        // Collapsible Advanced Multi-Criteria Filter Panel
        AnimatedVisibility(
            visible = scopeMode != SearchScopeMode.CONTENT_GREP && showFilterPanel,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // Category filter row
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("类型", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    CategoryFilterPreset.entries.forEach { cat ->
                        SearchModeChip(
                            label = cat.label,
                            selected = filter.category == cat,
                            onClick = { onUpdateFilter { it.copy(category = cat) } }
                        )
                    }
                }
                // Size + Time filter row
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("大小", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    SizeFilterPreset.entries.forEach { sz ->
                        SearchModeChip(
                            label = sz.label,
                            selected = filter.sizePreset == sz,
                            onClick = { onUpdateFilter { it.copy(sizePreset = sz) } }
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("时间", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    TimeFilterPreset.entries.forEach { tm ->
                        SearchModeChip(
                            label = tm.label,
                            selected = filter.timePreset == tm,
                            onClick = { onUpdateFilter { it.copy(timePreset = tm) } }
                        )
                    }
                }
                // Tag color filter + Reset row
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("标签", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    SearchModeChip(
                        label = "不限",
                        selected = filter.tagColor == null,
                        onClick = { onUpdateFilter { it.copy(tagColor = null) } }
                    )
                    FinderTagColor.entries.forEach { tag ->
                        val active = filter.tagColor == tag
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) tag.color.copy(alpha = 0.18f) else palette.surfaceSubtle)
                                .clickable { onUpdateFilter { it.copy(tagColor = if (active) null else tag) } }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(tag.color)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = tag.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) tag.color else palette.textSecondary,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                    if (filter.isActive) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.danger.copy(alpha = 0.12f))
                                .clickable { onUpdateFilter { FileSearchFilter() } }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text("重置", style = MaterialTheme.typography.labelSmall, color = palette.danger)
                        }
                    }
                }
            }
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
