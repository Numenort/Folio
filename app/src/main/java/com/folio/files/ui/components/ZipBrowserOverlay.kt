package com.folio.files.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.engine.ZipArchiveIndex
import com.folio.files.engine.ZipVirtualItem
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters

@Immutable
data class ZipBrowserUiState(
    val sourceNode: FileNode,
    val resolvedZipFilePath: String? = null,
    val password: String? = null,
    val index: ZipArchiveIndex? = null,
    val currentSubPath: String = "",
    val visibleItems: List<ZipVirtualItem> = emptyList(),
    val selectedEntryPaths: Set<String> = emptySet(),
    val isLoading: Boolean = true,
    val isExtracting: Boolean = false,
    val extractProgressText: String? = null,
    val error: String? = null
)

/**
 * Zero-disk-residue ZIP Archive Browser overlay.
 * Browses folders and previews images/text purely in memory; cleans any ephemeral PDF cache on exit.
 */
@Composable
fun ZipBrowserOverlay(
    state: ZipBrowserUiState?,
    onClose: () -> Unit,
    onNavigateSubPath: (String) -> Unit,
    onEntryClick: (ZipVirtualItem) -> Unit,
    onToggleSelectEntry: (String) -> Unit,
    onExtractAll: () -> Unit,
    onExtractSelected: () -> Unit
) {
    if (state == null) return
    val palette = FolioThemeTokens.palette
    val crumbScroll = rememberScrollState()

    LaunchedEffect(state.currentSubPath) {
        crumbScroll.animateScrollTo(crumbScroll.maxValue)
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
                    Icon(Icons.Rounded.Close, contentDescription = "关闭压缩包浏览", tint = palette.textPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.sourceNode.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = state.index?.let { idx ->
                        val fmtTag = if (idx.formatLabel == "ZIP") "ZIP (${idx.charsetName})" else idx.formatLabel
                        "$fmtTag · ${idx.totalFileCount} 个文件 · 解压约 ${FileFormatters.formatSize(idx.totalUncompressedBytes)} · 免解压预览"
                    } ?: "正在索引压缩包..."
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Internal ZIP breadcrumbs
            val segments = if (state.currentSubPath.isEmpty()) emptyList() else state.currentSubPath.split('/')
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(crumbScroll)
                    .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val atRoot = segments.isEmpty()
                ZipCrumbChip(
                    label = "压缩包根目录",
                    active = atRoot,
                    onClick = { onNavigateSubPath("") }
                )
                var running = ""
                segments.forEachIndexed { idx, seg ->
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = palette.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    running = if (running.isEmpty()) seg else "$running/$seg"
                    val target = running
                    ZipCrumbChip(
                        label = seg,
                        active = idx == segments.lastIndex,
                        onClick = { onNavigateSubPath(target) }
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
        }

        // Body
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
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
                state.visibleItems.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = palette.textMuted.copy(alpha = 0.6f),
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("此目录为空", color = palette.textMuted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(top = 6.dp, bottom = 92.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = state.visibleItems,
                            key = { it.entryPath }
                        ) { item ->
                            val selected = item.entryPath in state.selectedEntryPaths
                            ZipEntryRow(
                                item = item,
                                isSelected = selected,
                                onClick = { onEntryClick(item) },
                                onToggleSelect = { onToggleSelectEntry(item.entryPath) }
                            )
                        }
                    }
                }
            }

            // Bottom extract bar
            if (!state.isLoading && state.error == null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceElevated,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (state.isExtracting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = state.extractProgressText ?: "正在解压...",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        } else if (state.selectedEntryPaths.isNotEmpty()) {
                            Text(
                                text = "已选 ${state.selectedEntryPaths.size} 项",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = onExtractSelected,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                            ) {
                                Icon(Icons.Rounded.Unarchive, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("解压选中项")
                            }
                        } else {
                            Text(
                                text = "关闭即自动释放零占用",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textMuted,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = onExtractAll,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                            ) {
                                Icon(Icons.Rounded.Unarchive, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("全部解压到同名文件夹")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZipCrumbChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) palette.accentSoft else palette.surfaceSubtle)
            .clickable(enabled = !active, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) palette.accent else palette.textSecondary,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun ZipEntryRow(
    item: ZipVirtualItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val virtualNode = FileNode(
        path = item.entryPath,
        name = item.name,
        parentPath = "",
        isDirectory = item.isDirectory,
        size = item.uncompressedSize,
        lastModified = item.lastModified,
        extension = item.extension,
        isHidden = item.name.startsWith("."),
        category = item.category
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) palette.accentSoft.copy(alpha = 0.55f) else palette.surfaceElevated)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleSelect)
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                } else {
                    FileIconBadge(
                        node = virtualNode,
                        isSelected = false,
                        size = 38.dp
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (item.isDirectory) FontWeight.Medium else FontWeight.Normal,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = if (item.isDirectory) {
                    "文件夹"
                } else {
                    val raw = FileFormatters.formatSize(item.uncompressedSize)
                    val date = FileFormatters.formatRelativeDate(item.lastModified)
                    if (date.isNotEmpty()) "$raw · $date" else raw
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1
                )
            }
            if (item.isDirectory) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 64.dp),
            thickness = 0.5.dp,
            color = palette.hairline
        )
    }
}
