package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestoreFromTrash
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
import com.folio.files.engine.TrashManager
import com.folio.files.engine.TrashedItem
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters

@Composable
fun TrashScreen(
    items: List<TrashedItem>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onRestoreItems: (List<TrashedItem>) -> Unit,
    onRequestPermanentDelete: (List<TrashedItem>) -> Unit,
    onRequestEmptyTrash: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    var selectedIds by remember(items) { mutableStateOf<Set<String>>(emptySet()) }

    val totalBytes = remember(items) { items.sumOf { it.sizeBytes.coerceAtLeast(0L) } }
    val selectedItems = remember(items, selectedIds) { items.filter { it.id in selectedIds } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        Column(Modifier.fillMaxSize()) {
            // Summary + batch header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (items.isEmpty()) {
                            "回收站为空"
                        } else {
                            "${items.size} 项 · 占用 ${FileFormatters.formatSize(totalBytes)}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "文件保留 ${TrashManager.DEFAULT_RETENTION_DAYS} 天后自动永久清理，已屏蔽系统相册扫描",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
                if (items.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == items.size) {
                                emptySet()
                            } else {
                                items.map { it.id }.toSet()
                            }
                        }
                    ) {
                        Text(
                            text = if (selectedIds.size == items.size) "取消全选" else "全选",
                            color = palette.accent
                        )
                    }
                    TextButton(onClick = onRequestEmptyTrash) {
                        Text("清空", color = palette.danger, fontWeight = FontWeight.SemiBold)
                    }
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新回收站",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            when {
                isLoading && items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }
                }
                items.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            tint = palette.textMuted.copy(alpha = 0.55f),
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "回收站很干净",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "删除普通目录文件时可选择安全移入这里",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = if (selectedItems.isNotEmpty()) 112.dp else 84.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(items, key = { it.id }) { item ->
                            val selected = item.id in selectedIds
                            TrashItemRow(
                                item = item,
                                isSelected = selected,
                                onToggleSelect = {
                                    selectedIds = if (selected) selectedIds - item.id else selectedIds + item.id
                                },
                                onRestore = { onRestoreItems(listOf(item)) },
                                onDeleteForever = { onRequestPermanentDelete(listOf(item)) }
                            )
                        }
                    }
                }
            }
        }

        if (selectedItems.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "已选 ${selectedItems.size} 项",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            onRestoreItems(selectedItems)
                            selectedIds = emptySet()
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("恢复")
                    }
                    Button(
                        onClick = {
                            onRequestPermanentDelete(selectedItems)
                            selectedIds = emptySet()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger)
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("彻底删除")
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashItemRow(
    item: TrashedItem,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val previewNode = remember(item) { item.toPreviewNode() }
    val remainingDays = remember(item) { item.remainingDays() }
    val origFolder = remember(item.originalParentPath) {
        item.originalParentPath.removePrefix("/storage/emulated/0").ifEmpty { "内部存储" }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) palette.accentSoft.copy(alpha = 0.4f) else palette.surfaceElevated)
            .clickable(onClick = onToggleSelect)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileIconBadge(node = previewNode, isSelected = isSelected, size = 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.originalName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                if (remainingDays <= 5) palette.danger.copy(alpha = 0.14f)
                                else palette.surfaceSubtle
                            )
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "剩 ${remainingDays} 天",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (remainingDays <= 5) palette.danger else palette.textMuted
                        )
                    }
                }
                Text(
                    text = "${FileFormatters.formatSize(item.sizeBytes)} · 原路径: $origFolder",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRestore, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.RestoreFromTrash,
                    contentDescription = "恢复到原路径",
                    tint = palette.accent,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = onDeleteForever, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = "彻底删除",
                    tint = palette.danger,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 64.dp),
            thickness = 0.5.dp,
            color = palette.hairline
        )
    }
}
