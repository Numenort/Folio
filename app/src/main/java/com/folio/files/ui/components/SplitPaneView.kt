package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.data.FinderTagColor
import com.folio.files.engine.PathRouter
import com.folio.files.model.BreadcrumbSegment
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics

enum class SplitPaneSide {
    TOP,
    BOTTOM
}

@Immutable
data class SecondaryPaneState(
    val currentPath: String = PathRouter.DEFAULT_PRIMARY_ROOT,
    val breadcrumbs: List<BreadcrumbSegment> = emptyList(),
    val items: List<FileNode> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val accessState: DirectoryAccessState = DirectoryAccessState.ACCESSIBLE
)

/**
 * Portrait-first Top/Bottom Dual-Pane Split View with draggable divider and 1-tap cross-pane Copy/Move.
 */
@Composable
fun SplitPaneView(
    topPath: String,
    topTitle: String,
    topCanGoUp: Boolean,
    topItems: List<FileNode>,
    topSelectedPaths: Set<String>,
    topLoading: Boolean,
    bottomState: SecondaryPaneState,
    activePane: SplitPaneSide,
    tagsByPath: Map<String, Set<FinderTagColor>>,
    onActivatePane: (SplitPaneSide) -> Unit,
    onTopNavigateUp: () -> Unit,
    onTopItemClick: (FileNode) -> Unit,
    onTopItemLongClick: (FileNode) -> Unit,
    onTopClearSelection: () -> Unit,
    onBottomNavigateUp: () -> Unit,
    onBottomItemClick: (FileNode) -> Unit,
    onBottomItemLongClick: (FileNode) -> Unit,
    onBottomClearSelection: () -> Unit,
    onCopyTopToBottom: () -> Unit,
    onMoveTopToBottom: () -> Unit,
    onCopyBottomToTop: () -> Unit,
    onMoveBottomToTop: () -> Unit,
    onSwapPanes: () -> Unit,
    onSyncBottomToTop: () -> Unit,
    onOpenFolderDiff: () -> Unit = {},
    onCloseSplitMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    var splitFraction by remember { mutableFloatStateOf(0.5f) }
    var containerWidthPx by remember { mutableFloatStateOf(1200f) }
    var containerHeightPx by remember { mutableFloatStateOf(1000f) }

    val topSelCount = topSelectedPaths.size
    val bottomSelCount = bottomState.selectedPaths.size

    if (adaptive.useSideBySideSplitPane) {
        // TABLET / LANDSCAPE: Desktop-grade Side-by-Side Left / Right Dual Pane!
        Row(
            modifier = modifier
                .fillMaxSize()
                .background(palette.canvas)
                .navigationBarsPadding()
                .onSizeChanged { if (it.width > 0) containerWidthPx = it.width.toFloat() }
        ) {
            SplitPaneHalf(
                label = "左栏",
                title = topTitle,
                pathSubtitle = topPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" },
                canGoUp = topCanGoUp,
                items = topItems,
                selectedPaths = topSelectedPaths,
                isLoading = topLoading,
                isActive = activePane == SplitPaneSide.TOP,
                tagsByPath = tagsByPath,
                onActivate = { onActivatePane(SplitPaneSide.TOP) },
                onNavigateUp = onTopNavigateUp,
                onItemClick = onTopItemClick,
                onItemLongClick = onTopItemLongClick,
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(splitFraction.coerceIn(0.28f, 0.72f))
            )

            // Vertical draggable divider & cross-pane action bridge
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .fillMaxHeight()
                    .background(palette.surfaceSubtle)
                    .border(0.5.dp, palette.hairline)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, dragAmount ->
                            change.consume()
                            val deltaFrac = dragAmount / containerWidthPx.coerceAtLeast(400f)
                            splitFraction = (splitFraction + deltaFrac).coerceIn(0.28f, 0.72f)
                        }
                    }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragIndicator,
                    contentDescription = "左右拖动调整双栏宽度",
                    tint = palette.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                when {
                    topSelCount > 0 -> {
                        Text(
                            text = "左 $topSelCount",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent
                        )
                        VerticalBridgeActionButton(Icons.Rounded.ContentCopy, "复制→", palette.accent, onCopyTopToBottom)
                        VerticalBridgeActionButton(Icons.AutoMirrored.Rounded.DriveFileMove, "移动→", palette.textPrimary, onMoveTopToBottom)
                        VerticalBridgeActionButton(Icons.Rounded.Close, "取消", palette.textMuted, onTopClearSelection)
                    }
                    bottomSelCount > 0 -> {
                        Text(
                            text = "右 $bottomSelCount",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent
                        )
                        VerticalBridgeActionButton(Icons.Rounded.ContentCopy, "←复制", palette.accent, onCopyBottomToTop)
                        VerticalBridgeActionButton(Icons.AutoMirrored.Rounded.DriveFileMove, "←移动", palette.textPrimary, onMoveBottomToTop)
                        VerticalBridgeActionButton(Icons.Rounded.Close, "取消", palette.textMuted, onBottomClearSelection)
                    }
                    else -> {
                        VerticalBridgeActionButton(Icons.AutoMirrored.Rounded.CompareArrows, "对比", palette.accent, onOpenFolderDiff)
                        VerticalBridgeActionButton(Icons.Rounded.SwapHoriz, "互换", palette.textSecondary, onSwapPanes)
                        VerticalBridgeActionButton(Icons.Rounded.Sync, "同步", palette.textSecondary, onSyncBottomToTop)
                        VerticalBridgeActionButton(Icons.Rounded.Close, "退出", palette.textMuted, onCloseSplitMode)
                    }
                }
            }

            SplitPaneHalf(
                label = "右栏",
                title = bottomState.breadcrumbs.lastOrNull()?.label ?: "内部存储",
                pathSubtitle = bottomState.currentPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" },
                canGoUp = bottomState.breadcrumbs.size > 1,
                items = bottomState.items,
                selectedPaths = bottomState.selectedPaths,
                isLoading = bottomState.isLoading,
                isActive = activePane == SplitPaneSide.BOTTOM,
                tagsByPath = tagsByPath,
                onActivate = { onActivatePane(SplitPaneSide.BOTTOM) },
                onNavigateUp = onBottomNavigateUp,
                onItemClick = onBottomItemClick,
                onItemLongClick = onBottomItemLongClick,
                modifier = Modifier
                    .fillMaxHeight()
                    .weight((1f - splitFraction).coerceIn(0.28f, 0.72f))
            )
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .onSizeChanged { if (it.height > 0) containerHeightPx = it.height.toFloat() }
    ) {
        // TOP PANE
        SplitPaneHalf(
            label = "上栏",
            title = topTitle,
            pathSubtitle = topPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" },
            canGoUp = topCanGoUp,
            items = topItems,
            selectedPaths = topSelectedPaths,
            isLoading = topLoading,
            isActive = activePane == SplitPaneSide.TOP,
            tagsByPath = tagsByPath,
            onActivate = { onActivatePane(SplitPaneSide.TOP) },
            onNavigateUp = onTopNavigateUp,
            onItemClick = onTopItemClick,
            onItemLongClick = onTopItemLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .weight(splitFraction.coerceIn(0.28f, 0.72f))
        )

        // CENTER DRAGGABLE TRANSFER BRIDGE BAR
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceSubtle)
                .border(0.5.dp, palette.hairline)
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val deltaFrac = dragAmount / containerHeightPx.coerceAtLeast(300f)
                        splitFraction = (splitFraction + deltaFrac).coerceIn(0.28f, 0.72f)
                    }
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "上下拖动调整分屏比例",
                    tint = palette.textMuted,
                    modifier = Modifier.size(18.dp)
                )

                when {
                    topSelCount > 0 -> {
                        Text(
                            text = "上栏已选 $topSelCount 项",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.weight(1f)
                        )
                        BridgeActionPill(Icons.Rounded.ContentCopy, "复制到下栏 ↓", palette.accent, onCopyTopToBottom)
                        BridgeActionPill(Icons.AutoMirrored.Rounded.DriveFileMove, "移动 ↓", palette.textPrimary, onMoveTopToBottom)
                        IconButton(onClick = onTopClearSelection, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "取消", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    bottomSelCount > 0 -> {
                        Text(
                            text = "下栏已选 $bottomSelCount 项",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.weight(1f)
                        )
                        BridgeActionPill(Icons.Rounded.ContentCopy, "复制到上栏 ↑", palette.accent, onCopyBottomToTop)
                        BridgeActionPill(Icons.AutoMirrored.Rounded.DriveFileMove, "移动 ↑", palette.textPrimary, onMoveBottomToTop)
                        IconButton(onClick = onBottomClearSelection, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "取消", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    else -> {
                        Text(
                            text = "双栏分屏",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        BridgeActionPill(Icons.AutoMirrored.Rounded.CompareArrows, "差异对比", palette.accent, onOpenFolderDiff)
                        BridgeActionPill(Icons.Rounded.SwapVert, "互换", palette.textSecondary, onSwapPanes)
                        BridgeActionPill(Icons.Rounded.Sync, "同步", palette.textSecondary, onSyncBottomToTop)
                        IconButton(onClick = onCloseSplitMode, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "退出分屏", tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // BOTTOM PANE
        SplitPaneHalf(
            label = "下栏",
            title = bottomState.breadcrumbs.lastOrNull()?.label ?: "内部存储",
            pathSubtitle = bottomState.currentPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" },
            canGoUp = bottomState.breadcrumbs.size > 1,
            items = bottomState.items,
            selectedPaths = bottomState.selectedPaths,
            isLoading = bottomState.isLoading,
            isActive = activePane == SplitPaneSide.BOTTOM,
            tagsByPath = tagsByPath,
            onActivate = { onActivatePane(SplitPaneSide.BOTTOM) },
            onNavigateUp = onBottomNavigateUp,
            onItemClick = onBottomItemClick,
            onItemLongClick = onBottomItemLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .weight((1f - splitFraction).coerceIn(0.28f, 0.72f))
        )
    }
}

@Composable
private fun SplitPaneHalf(
    label: String,
    title: String,
    pathSubtitle: String,
    canGoUp: Boolean,
    items: List<FileNode>,
    selectedPaths: Set<String>,
    isLoading: Boolean,
    isActive: Boolean,
    tagsByPath: Map<String, Set<FinderTagColor>>,
    onActivate: () -> Unit,
    onNavigateUp: () -> Unit,
    onItemClick: (FileNode) -> Unit,
    onItemLongClick: (FileNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    Column(modifier = modifier.background(palette.canvas)) {
        // Compact pane header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isActive) palette.accentSoft.copy(alpha = 0.45f) else palette.surfaceElevated)
                .clickable(onClick = onActivate)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canGoUp) {
                IconButton(
                    onClick = { onActivate(); onNavigateUp() },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回上级",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Spacer(Modifier.width(6.dp))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isActive) palette.accent else palette.surfaceSubtle)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) Color.White else palette.textMuted,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$pathSubtitle · ${items.size} 项",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

        when {
            isLoading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
            items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = palette.textMuted.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("空目录", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(items, key = { it.path }) { node ->
                        val selected = node.path in selectedPaths
                        val nodeTags = tagsByPath[PathRouter.normalize(node.path)].orEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) palette.accentSoft.copy(alpha = 0.55f) else palette.surfaceElevated)
                                .combinedClickable(
                                    onClick = { onActivate(); onItemClick(node) },
                                    onLongClick = { onActivate(); onItemLongClick(node) }
                                )
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileIconBadge(node = node, isSelected = selected, size = 32.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = node.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (node.isDirectory) FontWeight.Medium else FontWeight.Normal,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (nodeTags.isNotEmpty()) {
                                        Spacer(Modifier.width(5.dp))
                                        FinderTagDots(tags = nodeTags, dotSize = 6.dp)
                                    }
                                }
                                if (node.displayMeta.isNotEmpty()) {
                                    Text(
                                        text = node.displayMeta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 54.dp),
                            thickness = 0.5.dp,
                            color = palette.hairline
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BridgeActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.surfaceElevated)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}

@Composable
private fun VerticalBridgeActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surfaceElevated)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1
        )
    }
}
