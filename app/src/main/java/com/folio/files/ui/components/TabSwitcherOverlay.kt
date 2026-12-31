package com.folio.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.model.BrowserTab
import com.folio.files.model.FavoriteItem
import com.folio.files.model.FileCategory
import com.folio.files.model.StorageVolumeInfo
import com.folio.files.model.TabPreviewRow
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics

/**
 * Mobile browser-style visual Multi-Page Tab Switcher (Chrome / Safari inspired).
 * Displays every open directory tab as a live miniature page card in a 2-column grid with
 * real folder contents preview, 1-tap switching, close/duplicate, close-others, and quick new-page launchers.
 */
@Composable
fun TabSwitcherOverlay(
    visible: Boolean,
    tabs: List<BrowserTab>,
    activeTabId: String,
    volumes: List<StorageVolumeInfo>,
    quickShortcuts: List<FavoriteItem>,
    maxTabs: Int = 12,
    onSwitchTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onCloseOtherTabs: (String) -> Unit,
    onDuplicateTab: (String) -> Unit,
    onOpenNewTabAt: (String?) -> Unit,
    onOpenQrScanner: () -> Unit = {},
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(200)),
        exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.95f, animationSpec = tween(150))
    ) {
        val palette = FolioThemeTokens.palette
        val primaryRoot = volumes.firstOrNull { it.isPrimary }?.rootPath ?: "/storage/emulated/0"

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Browser Switcher Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .border(1.8.dp, palette.accent, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${tabs.size}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "多页面切换",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "点击页面卡片立即切换 · 最多 $maxTabs 个页面",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
                if (tabs.size > 1) {
                    TextButton(onClick = { onCloseOtherTabs(activeTabId) }) {
                        Text("仅留当前", fontSize = 12.5.sp, color = palette.textSecondary)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("完成", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            // Adaptive Multi-Column Visual Page Cards Grid (2 on phone, 3-4 on tablets)
            val tabColumns = LocalFolioAdaptiveMetrics.current.tabSwitcherColumns
            LazyVerticalGrid(
                columns = GridCells.Fixed(tabColumns),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                items(
                    items = tabs,
                    key = { it.id }
                ) { tab ->
                    val isActive = tab.id == activeTabId
                    BrowserTabPageCard(
                        tab = tab,
                        isActive = isActive,
                        canClose = tabs.size > 1,
                        canDuplicate = tabs.size < maxTabs,
                        primaryRoot = primaryRoot,
                        onSelect = { onSwitchTab(tab.id) },
                        onClose = { onCloseTab(tab.id) },
                        onDuplicate = { onDuplicateTab(tab.id) }
                    )
                }

                // Inline "+ 新建页面" ghost card right in the grid when below maxTabs
                if (tabs.size < maxTabs) {
                    item(key = "__add_tab_card__") {
                        NewTabGhostCard(
                            onClick = { onOpenNewTabAt(primaryRoot) }
                        )
                    }
                }
            }

            // Bottom Browser Quick-Launch + Action Dock
            Surface(
                color = palette.surfaceElevated,
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, palette.hairline)
                        .padding(top = 10.dp, bottom = 12.dp)
                ) {
                    // Quick-open in new page strip
                    val quickTargets = buildList<Pair<String, String>> {
                        volumes.forEach { vol ->
                            add(vol.name to vol.rootPath)
                        }
                        quickShortcuts.take(6).forEach { fav ->
                            if (none { it.second == fav.path }) {
                                add(fav.label to fav.path)
                            }
                        }
                    }
                    if (quickTargets.isNotEmpty() && tabs.size < maxTabs) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "新页直达",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textMuted
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.success.copy(alpha = 0.14f))
                                    .border(0.6.dp, palette.success.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                    .clickable(onClick = onOpenQrScanner)
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCodeScanner,
                                    contentDescription = null,
                                    tint = palette.success,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "扫码连设备",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.success,
                                    maxLines = 1
                                )
                            }
                            quickTargets.forEach { (label, path) ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.surfaceSubtle)
                                        .clickable { onOpenNewTabAt(path) }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    // Bottom main buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onDuplicateTab(activeTabId) },
                            enabled = tabs.size < maxTabs,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("复制当前页", fontSize = 13.sp, maxLines = 1)
                        }
                        Button(
                            onClick = { onOpenNewTabAt(primaryRoot) },
                            enabled = tabs.size < maxTabs,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier.weight(1.25f)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("新建页面", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserTabPageCard(
    tab: BrowserTab,
    isActive: Boolean,
    canClose: Boolean,
    canDuplicate: Boolean,
    primaryRoot: String,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onDuplicate: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val cardShape = RoundedCornerShape(16.dp)
    val isRemote = tab.isRemoteWebTab
    val shortPath = if (isRemote) {
        tab.remoteHostLabel ?: tab.remoteUrl.orEmpty()
    } else {
        formatTabShortPath(tab.currentPath, primaryRoot)
    }
    val headerIcon = when {
        isRemote -> Icons.Rounded.Devices
        tab.currentPath == primaryRoot -> Icons.Rounded.Smartphone
        tab.currentPath.contains("/Android/data") || tab.currentPath.contains("/Android/obb") -> Icons.Rounded.Android
        !tab.currentPath.startsWith(primaryRoot) -> Icons.Rounded.SdStorage
        else -> Icons.Rounded.Folder
    }
    val accentForCard = if (isRemote) palette.success else palette.accent

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(cardShape)
            .background(palette.surfaceElevated)
            .border(
                width = if (isActive) 2.dp else if (isRemote) 1.dp else 0.8.dp,
                color = if (isActive) accentForCard else if (isRemote) palette.success.copy(alpha = 0.4f) else palette.hairline,
                shape = cardShape
            )
            .combinedClickable(
                onClick = onSelect,
                onLongClick = { if (canDuplicate) onDuplicate() }
            )
    ) {
        // Miniature Browser Tab Title Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    when {
                        isRemote -> palette.success.copy(alpha = if (isActive) 0.18f else 0.1f)
                        isActive -> palette.accentSoft.copy(alpha = 0.72f)
                        else -> palette.surfaceSubtle
                    }
                )
                .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = headerIcon,
                contentDescription = null,
                tint = if (isRemote) palette.success else if (isActive) palette.accent else Color(0xFFF59E0B),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = tab.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) accentForCard else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isActive) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(accentForCard)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text("当前", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Spacer(Modifier.width(2.dp))
            }
            if (canClose) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭页面",
                        tint = palette.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        // Miniature Breadcrumb & Count Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = shortPath,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.5.sp,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (isRemote) {
                    if (tab.isRemoteScreenActive) "控屏中" else "远程页"
                } else {
                    "${tab.itemCount} 项"
                },
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = if (isRemote) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isRemote) palette.success else palette.textMuted
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

        // Miniature Live Page Preview Body (real folder items or remote device card)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(palette.canvas.copy(alpha = 0.45f))
        ) {
            if (isRemote) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.success.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Devices,
                            contentDescription = null,
                            tint = palette.success,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (tab.isRemoteScreenActive) "实时屏幕操控保活中" else "局域网互传控制台",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (tab.isRemoteScreenActive) palette.success else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "点击无缝切回 · 不断连",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.5.sp,
                        color = palette.textMuted
                    )
                }
            } else if (tab.previewRows.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = palette.textMuted.copy(alpha = 0.45f),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (tab.itemCount == 0) "空目录" else "点击查看目录",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.5.sp,
                        color = palette.textMuted.copy(alpha = 0.7f)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    tab.previewRows.take(5).forEach { row ->
                        MiniPreviewFileRow(row = row)
                    }
                }
                // Subtle browser-card bottom fade gradient
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, palette.surfaceElevated.copy(alpha = 0.92f))
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun MiniPreviewFileRow(row: TabPreviewRow) {
    val palette = FolioThemeTokens.palette
    val cat = FileCategory.from(row.extension, row.isDirectory)
    val (icon, tint) = when {
        row.isDirectory -> Icons.Rounded.Folder to Color(0xFFF59E0B)
        cat == FileCategory.IMAGE -> Icons.Rounded.Image to Color(0xFF10B981)
        cat == FileCategory.VIDEO -> Icons.Rounded.Movie to Color(0xFF8B5CF6)
        cat == FileCategory.AUDIO -> Icons.Rounded.AudioFile to Color(0xFFEC4899)
        cat == FileCategory.PDF -> Icons.Rounded.PictureAsPdf to Color(0xFFEF4444)
        cat == FileCategory.ARCHIVE -> Icons.Rounded.FolderZip to Color(0xFFF97316)
        cat == FileCategory.APK -> Icons.Rounded.Android to Color(0xFF22C55E)
        else -> Icons.Rounded.Description to palette.accent
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = row.name,
            fontSize = 11.sp,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun NewTabGhostCard(onClick: () -> Unit) {
    val palette = FolioThemeTokens.palette
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(shape)
            .background(palette.surfaceElevated.copy(alpha = 0.55f))
            .border(1.dp, palette.hairline, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "新建页面",
                    tint = palette.accent,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "新建页面",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.accent
            )
            Text(
                text = "从内部存储打开",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
        }
    }
}

private fun formatTabShortPath(path: String, primaryRoot: String): String {
    if (path == primaryRoot) return "内部存储根目录"
    if (path.startsWith("$primaryRoot/")) {
        val rel = path.removePrefix("$primaryRoot/")
        val parts = rel.split('/').filter { it.isNotEmpty() }
        return if (parts.size <= 2) "/$rel" else "/${parts.first()}/…/${parts.last()}"
    }
    return path
}
