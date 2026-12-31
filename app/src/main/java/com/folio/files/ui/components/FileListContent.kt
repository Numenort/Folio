package com.folio.files.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.folio.files.data.FinderTagColor
import com.folio.files.engine.FastFileSearchEngine
import com.folio.files.engine.PathRouter
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.model.ShizukuStatus
import com.folio.files.model.ViewDensity
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics
import com.folio.files.util.FileFormatters
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun FileListContent(
    currentPath: String,
    items: List<FileNode>,
    selectedPaths: Set<String>,
    tagsByPath: Map<String, Set<FinderTagColor>> = emptyMap(),
    viewDensity: ViewDensity,
    isLoading: Boolean,
    isDeepSearch: Boolean,
    showLocateFolderActions: Boolean = false,
    highlightedPath: String? = null,
    accessState: DirectoryAccessState,
    shizukuStatus: ShizukuStatus,
    listState: LazyListState,
    gridState: LazyGridState,
    bottomPaddingDp: Int,
    onRefresh: () -> Unit,
    onItemClick: (FileNode) -> Unit,
    onItemLongClick: (FileNode) -> Unit,
    onIconClick: (FileNode) -> Unit,
    onItemMenuClick: (FileNode) -> Unit,
    onLocateFolder: ((FileNode) -> Unit)? = null,
    onRequestAllFilesPermission: () -> Unit,
    onOpenAppSafPicker: () -> Unit,
    onRequestDirectSafGrant: () -> Unit,
    onRequestShizuku: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current

    when (accessState) {
        DirectoryAccessState.NEEDS_STORAGE_PERMISSION -> {
            StoragePermissionPrompt(
                onRequestPermission = onRequestAllFilesPermission,
                modifier = modifier
            )
            return
        }
        DirectoryAccessState.NEEDS_RESTRICTED_ACCESS -> {
            RestrictedDirectoryPrompt(
                currentPath = currentPath,
                shizukuStatus = shizukuStatus,
                onOpenAppSafPicker = onOpenAppSafPicker,
                onRequestDirectSafGrant = onRequestDirectSafGrant,
                onRequestShizuku = onRequestShizuku,
                modifier = modifier
            )
            return
        }
        else -> Unit
    }

    PullToRefreshBox(
        isRefreshing = isLoading && items.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        if (isLoading && items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                    color = palette.accent
                )
            }
        } else if (items.isEmpty()) {
            EmptyFolderState(
                isSearch = isDeepSearch,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize()) {
                when (viewDensity) {
                    ViewDensity.GRID -> {
                        val gridCols = adaptive.gridColumns
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(gridCols),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = if (accessState == DirectoryAccessState.PARTIAL_SAF_ACCESS) 8.dp else 12.dp,
                                bottom = bottomPaddingDp.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (accessState == DirectoryAccessState.PARTIAL_SAF_ACCESS) {
                                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(gridCols) }) {
                                    PartialSafBanner(
                                        count = items.size,
                                        onOpenAppSafPicker = onOpenAppSafPicker,
                                        onRequestDirectSafGrant = onRequestDirectSafGrant
                                    )
                                }
                            }
                            items(
                                items = items,
                                key = { it.path },
                                contentType = {
                                    when {
                                        it.isDirectory -> "dir_grid"
                                        it.isImage || it.isVideo -> "media_grid"
                                        else -> "file_grid"
                                    }
                                }
                            ) { node ->
                                val normNodePath = PathRouter.normalize(node.path)
                                FileGridCell(
                                    node = node,
                                    isSelected = node.path in selectedPaths,
                                    isHighlighted = highlightedPath != null && normNodePath == highlightedPath,
                                    tags = tagsByPath[normNodePath].orEmpty(),
                                    showLocateFolder = showLocateFolderActions && onLocateFolder != null,
                                    searchRootPath = if (showLocateFolderActions) currentPath else null,
                                    onItemClick = onItemClick,
                                    onItemLongClick = onItemLongClick,
                                    onLocateFolder = onLocateFolder
                                )
                            }
                        }
                    }
                    ViewDensity.COMFORTABLE, ViewDensity.COMPACT -> {
                        val compact = viewDensity == ViewDensity.COMPACT
                        val wideColumns = adaptive.useWideListColumns
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (wideColumns) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surfaceSubtle.copy(alpha = 0.72f))
                                        .padding(start = 70.dp, end = 52.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "名称",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textMuted,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "大小",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textMuted,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.width(88.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = "修改日期",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textMuted,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.width(114.dp)
                                    )
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                            }
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    top = if (wideColumns) 2.dp else 6.dp,
                                    bottom = bottomPaddingDp.dp
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                if (accessState == DirectoryAccessState.PARTIAL_SAF_ACCESS) {
                                    item(key = "__partial_saf_banner__", contentType = "banner") {
                                        PartialSafBanner(
                                            count = items.size,
                                            onOpenAppSafPicker = onOpenAppSafPicker,
                                            onRequestDirectSafGrant = onRequestDirectSafGrant,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                items(
                                    items = items,
                                    key = { it.path },
                                    contentType = {
                                        when {
                                            it.isDirectory -> "dir"
                                            it.isImage || it.isVideo -> "media"
                                            else -> "file"
                                        }
                                    }
                                ) { node ->
                                    val normNodePath = PathRouter.normalize(node.path)
                                    FileListRow(
                                        node = node,
                                        isSelected = node.path in selectedPaths,
                                        isHighlighted = highlightedPath != null && normNodePath == highlightedPath,
                                        tags = tagsByPath[normNodePath].orEmpty(),
                                        compact = compact,
                                        wideColumns = wideColumns,
                                        showParentSubpath = showLocateFolderActions,
                                        searchRootPath = if (showLocateFolderActions) currentPath else null,
                                        onItemClick = onItemClick,
                                        onItemLongClick = onItemLongClick,
                                        onIconClick = onIconClick,
                                        onItemMenuClick = onItemMenuClick,
                                        onLocateFolder = if (showLocateFolderActions) onLocateFolder else null
                                    )
                                }
                            }
                        }

                        // Curved-screen-safe fast scroller for large folders (> 35 items)
                        if (items.size > 35) {
                            FastScrollerOverlay(
                                listState = listState,
                                totalItems = items.size,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(top = 12.dp, bottom = (bottomPaddingDp + 8).dp, end = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private val RowIconClipShape = RoundedCornerShape(11.dp)
private val AppLabelBadgeShape = RoundedCornerShape(5.dp)
private val GridCellShape = RoundedCornerShape(14.dp)

@Composable
private fun FileListRow(
    node: FileNode,
    isSelected: Boolean,
    isHighlighted: Boolean,
    tags: Set<FinderTagColor>,
    compact: Boolean,
    wideColumns: Boolean = false,
    showParentSubpath: Boolean,
    searchRootPath: String?,
    onItemClick: (FileNode) -> Unit,
    onItemLongClick: (FileNode) -> Unit,
    onIconClick: (FileNode) -> Unit,
    onItemMenuClick: (FileNode) -> Unit,
    onLocateFolder: ((FileNode) -> Unit)?
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    val iconSize = if (compact) 34.dp else 42.dp
    val verticalPad = if (compact) 7.dp else 10.dp
    val targetBg = when {
        isSelected -> palette.accentSoft.copy(alpha = 0.55f)
        isHighlighted -> palette.accentSoft.copy(alpha = 0.78f)
        else -> palette.surfaceElevated
    }
    val rowBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(durationMillis = 360),
        label = "rowHighlightBg"
    )
    val accentBarColor = palette.accent
    val dividerColor = palette.hairline
    val dividerStartDp = if (compact) 61.dp else 69.dp

    // Flattened single-container row: hairline divider & locate highlight bar drawn in drawBehind
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .drawBehind {
                val stroke = 0.5.dp.toPx()
                val y = size.height - stroke / 2f
                drawLine(
                    color = dividerColor,
                    start = Offset(dividerStartDp.toPx(), y),
                    end = Offset(size.width, y),
                    strokeWidth = stroke
                )
                if (isHighlighted) {
                    drawRect(
                        color = accentBarColor,
                        topLeft = Offset.Zero,
                        size = androidx.compose.ui.geometry.Size(3.5.dp.toPx(), size.height)
                    )
                }
            }
            .combinedClickable(
                onClick = { onItemClick(node) },
                onLongClick = { onItemLongClick(node) }
            )
            .padding(start = 14.dp, end = 6.dp, top = verticalPad, bottom = verticalPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val iconModifier = Modifier
            .clip(RowIconClipShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onIconClick(node) }
            )
            .let { base ->
                if (node.isHidden && !isSelected) base.alpha(0.62f) else base
            }

        Box(modifier = iconModifier) {
            FileIconBadge(
                node = node,
                isSelected = isSelected,
                size = iconSize
            )
        }

        Spacer(Modifier.width(13.dp))

        Column(modifier = Modifier.weight(1f)) {
            if (node.appLabel == null && tags.isEmpty()) {
                SmartFileNameText(
                    name = node.name,
                    isDirectory = node.isDirectory,
                    isHidden = node.isHidden,
                    compact = compact
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SmartFileNameText(
                        name = node.name,
                        isDirectory = node.isDirectory,
                        isHidden = node.isHidden,
                        compact = compact,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (tags.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        FinderTagDots(tags = tags)
                    }
                    if (node.appLabel != null) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(AppLabelBadgeShape)
                                .background(palette.accentSoft)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = node.appLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (!wideColumns) {
                Spacer(Modifier.height(if (compact) 1.dp else 3.dp))

                val baseMeta = remember(node.displayMeta, node.size, node.lastModified, node.isDirectory) {
                    node.displayMeta.ifEmpty {
                        buildString(32) {
                            if (!node.isDirectory && node.size >= 0L) {
                                append(FileFormatters.formatSize(node.size))
                            } else if (node.isDirectory && node.childCount >= 0) {
                                append(node.childCount)
                                append(" 项")
                            }
                            val date = FileFormatters.formatRelativeDate(node.lastModified)
                            if (date.isNotEmpty()) {
                                if (isNotEmpty()) append(" · ")
                                append(date)
                            }
                        }
                    }
                }

                if (baseMeta.isNotEmpty()) {
                    Text(
                        text = baseMeta,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (showParentSubpath) {
                val relParent = remember(node.parentPath, searchRootPath) {
                    FastFileSearchEngine.formatRelativeParentPath(node.parentPath, searchRootPath)
                }
                if (relParent.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .let { m ->
                                if (onLocateFolder != null) {
                                    m.clickable { onLocateFolder(node) }
                                } else m
                            }
                            .padding(end = 4.dp, top = 1.dp, bottom = 1.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = "打开所在文件夹",
                            tint = palette.accent.copy(alpha = 0.85f),
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = relParent,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (wideColumns) {
            val sizeText = remember(node.isDirectory, node.size, node.childCount) {
                when {
                    !node.isDirectory && node.size >= 0L -> FileFormatters.formatSize(node.size)
                    node.isDirectory && node.childCount >= 0 -> "${node.childCount} 项"
                    else -> "—"
                }
            }
            val dateText = remember(node.lastModified) {
                FileFormatters.formatRelativeDate(node.lastModified).ifEmpty { "—" }
            }
            Text(
                text = sizeText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = palette.textSecondary,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(88.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = dateText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = palette.textMuted,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(114.dp)
            )
            Spacer(Modifier.width(6.dp))
        }

        if (showParentSubpath && onLocateFolder != null) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accentSoft.copy(alpha = 0.8f))
                    .clickable { onLocateFolder(node) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = "打开所在文件夹",
                    tint = palette.accent,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
        }

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onItemMenuClick(node) }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = "更多操作",
                tint = palette.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Preserves the file extension (e.g. ".pdf", ".mp4") on long filenames while using a fast
 * single-Text layout for normal-length filenames to minimize 120Hz scroll measure passes.
 */
@Composable
private fun SmartFileNameText(
    name: String,
    isDirectory: Boolean,
    isHidden: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    val textColor = if (isHidden) palette.textSecondary else palette.textPrimary
    val style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
    val dotIdx = if (isDirectory || name.length <= 26) -1 else name.lastIndexOf('.')

    if (dotIdx <= 0 || dotIdx >= name.length - 1 || name.length - dotIdx > 8) {
        Text(
            text = name,
            style = style,
            fontWeight = if (isDirectory) FontWeight.Medium else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
    } else {
        val stem = name.substring(0, dotIdx)
        val ext = name.substring(dotIdx)
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stem,
                style = style,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = ext,
                style = style,
                color = palette.textSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FileGridCell(
    node: FileNode,
    isSelected: Boolean,
    isHighlighted: Boolean,
    tags: Set<FinderTagColor>,
    showLocateFolder: Boolean,
    searchRootPath: String?,
    onItemClick: (FileNode) -> Unit,
    onItemLongClick: (FileNode) -> Unit,
    onLocateFolder: ((FileNode) -> Unit)?
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    val cellBg = when {
        isSelected -> palette.accentSoft.copy(alpha = 0.7f)
        isHighlighted -> palette.accentSoft.copy(alpha = 0.85f)
        else -> palette.surfaceElevated
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GridCellShape)
            .background(cellBg)
            .let { m ->
                if (isHighlighted) m.border(1.5.dp, palette.accent, GridCellShape) else m
            }
            .combinedClickable(
                onClick = { onItemClick(node) },
                onLongClick = { onItemLongClick(node) }
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            contentAlignment = Alignment.Center
        ) {
            FileIconBadge(
                node = node,
                isSelected = isSelected,
                size = 64.dp
            )
            if (tags.isNotEmpty()) {
                FinderTagDots(
                    tags = tags,
                    dotSize = 7.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = node.appLabel ?: node.name,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (showLocateFolder && onLocateFolder != null) {
            val relParent = remember(node.parentPath, searchRootPath) {
                FastFileSearchEngine.formatRelativeParentPath(node.parentPath, searchRootPath)
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.accentSoft)
                    .clickable { onLocateFolder(node) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = "打开所在文件夹",
                    tint = palette.accent,
                    modifier = Modifier.size(11.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = relParent.ifEmpty { "打开目录" },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FastScrollerOverlay(
    listState: LazyListState,
    totalItems: Int,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    val scope = rememberCoroutineScope()
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    val scrollFraction by remember(totalItems) {
        derivedStateOf {
            if (totalItems <= 1) 0f
            else (listState.firstVisibleItemIndex.toFloat() / (totalItems - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
    }
    val thumbHeightPx = 110f

    Box(
        modifier = modifier
            .width(24.dp)
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(totalItems) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val usable = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                    val fraction = ((change.position.y - thumbHeightPx / 2f) / usable).coerceIn(0f, 1f)
                    val targetIdx = (fraction * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
                    scope.launch {
                        listState.scrollToItem(targetIdx)
                    }
                }
            },
        contentAlignment = Alignment.TopEnd
    ) {
        // Read scrollFraction inside Modifier.offset lambda -> layout-phase only, ZERO recompositions during scroll!
        Box(
            modifier = Modifier
                .offset {
                    val usable = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                    IntOffset(0, (scrollFraction * usable).roundToInt())
                }
                .width(5.dp)
                .height(42.dp)
                .clip(CircleShape)
                .background(palette.textMuted.copy(alpha = 0.45f))
        )
    }
}

@Composable
private fun PartialSafBanner(
    count: Int,
    onOpenAppSafPicker: () -> Unit,
    onRequestDirectSafGrant: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceElevated)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.LockOpen,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "已授权 $count 个应用目录",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textPrimary
            )
            Text(
                text = "点右侧可继续按应用添加授权",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
        }
        TextButton(onClick = onOpenAppSafPicker) {
            Text("添加应用", color = palette.accent)
        }
        TextButton(onClick = onRequestDirectSafGrant) {
            Text("整目录", color = palette.textSecondary)
        }
    }
}

@Composable
private fun StoragePermissionPrompt(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(palette.surfaceElevated)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "需要所有文件访问权限",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Folio 仅访问你的本地存储与外置 SD 卡，不联网、不上传数据。授予「所有文件访问权限」后即可以桌面级速度管理所有文件。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onRequestPermission,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("前往系统设置授权")
            }
        }
    }
}

@Composable
private fun RestrictedDirectoryPrompt(
    currentPath: String,
    shizukuStatus: ShizukuStatus,
    onOpenAppSafPicker: () -> Unit,
    onRequestDirectSafGrant: () -> Unit,
    onRequestShizuku: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    val folderLabel = if (currentPath.contains("/obb")) "Android/obb" else "Android/data"

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(palette.surfaceElevated)
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "访问 $folderLabel 目录",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = when (shizukuStatus) {
                    ShizukuStatus.PERMISSION_REQUIRED ->
                        "已检测到 Shizuku 服务正在运行！点击下方按钮完成授权，即可像普通文件夹一样高速浏览与管理 $folderLabel。"
                    ShizukuStatus.CONNECTING ->
                        "正在连接 Shizuku 文件服务，请稍候..."
                    ShizukuStatus.ERROR ->
                        "Shizuku 服务绑定失败，请确认 Shizuku 正在运行后点击重试。"
                    ShizukuStatus.NOT_RUNNING ->
                        "已检测到安装 Shizuku，但尚未收到运行中的服务连接。请先打开 Shizuku 确认服务状态为「正在运行」，再返回此页面。"
                    else ->
                        "Android 11+ 系统对应用私有目录启用了隔离保护。Android 14/15 推荐通过 Shizuku 无线调试解锁完整读写；旧版系统也可尝试使用系统 SAF 授权。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))

            when (shizukuStatus) {
                ShizukuStatus.PERMISSION_REQUIRED -> {
                    Button(
                        onClick = onRequestShizuku,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("一键授权 Shizuku 访问")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenAppSafPicker,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("改用 SAF 按应用授权", color = palette.textPrimary)
                    }
                }
                ShizukuStatus.CONNECTING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                        color = palette.accent
                    )
                }
                ShizukuStatus.NOT_RUNNING, ShizukuStatus.ERROR -> {
                    Button(
                        onClick = onRequestShizuku,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (shizukuStatus == ShizukuStatus.ERROR) "重新连接 Shizuku 服务"
                            else "打开 Shizuku 检查服务"
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenAppSafPicker,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("按应用授权子目录（SAF）", color = palette.textPrimary)
                    }
                }
                else -> {
                    Button(
                        onClick = onOpenAppSafPicker,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("按应用授权子目录（SAF）")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onRequestDirectSafGrant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("尝试直接授权整个 $folderLabel", color = palette.textPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyFolderState(
    isSearch: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.FolderOpen,
            contentDescription = null,
            tint = palette.textMuted.copy(alpha = 0.6f),
            modifier = Modifier.size(46.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (isSearch) "未找到匹配的文件" else "此文件夹为空",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textMuted
        )
    }
}
