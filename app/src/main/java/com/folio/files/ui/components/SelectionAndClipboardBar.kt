package com.folio.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.folio.files.model.ClipboardOperation
import com.folio.files.model.ClipboardState
import com.folio.files.ui.theme.FolioThemeTokens

@Composable
fun SelectionActionDock(
    selectedCount: Int,
    canRenameSingle: Boolean,
    canImageTools: Boolean = false,
    canTextDiff: Boolean = false,
    isRangePickMode: Boolean = false,
    onRangeSelect: () -> Unit = {},
    onInvertSelection: () -> Unit = {},
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onCompressZip: () -> Unit,
    onEditTags: () -> Unit = {},
    onRename: () -> Unit,
    onBatchRename: () -> Unit = {},
    onCompressImages: () -> Unit = {},
    onImagesToPdf: () -> Unit = {},
    onCompareTextFiles: () -> Unit = {},
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onInspect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette

    AnimatedVisibility(
        visible = selectedCount > 0,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            shape = RoundedCornerShape(18.dp),
            color = palette.surfaceElevated,
            shadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(18.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "已选 $selectedCount 项",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                        modifier = Modifier.weight(1f)
                    )
                    // Range selection pill: 1-tap fills min..max if >=2 selected, or enters endpoint-pick mode if 1 selected
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isRangePickMode) palette.accent else palette.accentSoft)
                            .clickable(onClick = onRangeSelect)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LinearScale,
                            contentDescription = "区间连选",
                            tint = if (isRangePickMode) Color.White else palette.accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isRangePickMode) "点选终点..." else "区间连选",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isRangePickMode) Color.White else palette.accent
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.surfaceSubtle)
                            .clickable(onClick = onInvertSelection)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "反选",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    IconButton(onClick = onSelectAll, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = "全选",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onClearSelection, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "取消选择",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (isRangePickMode) {
                    Text(
                        text = "提示：点击任意另一项即可连选区间；多选状态下长按某项也可直接连选",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                if (canImageTools || canTextDiff) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (canImageTools) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.accentSoft)
                                    .clickable(onClick = onImagesToPdf)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("合成 PDF", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = palette.accent)
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.accentSoft)
                                    .clickable(onClick = onCompressImages)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("压缩 / 转格式", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = palette.accent)
                            }
                        }
                        if (canTextDiff) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.accentSoft)
                                    .clickable(onClick = onCompareTextFiles)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Difference, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("文本行级对比 (Diff)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = palette.accent)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    DockActionItem(Icons.Rounded.ContentCopy, "复制", palette.textPrimary, onCopy)
                    DockActionItem(Icons.Rounded.ContentCut, "剪切", palette.textPrimary, onCut)
                    DockActionItem(Icons.Rounded.FolderZip, "压缩", palette.textPrimary, onCompressZip)
                    DockActionItem(Icons.AutoMirrored.Rounded.Label, "标签", palette.textPrimary, onEditTags)
                    if (canRenameSingle) {
                        DockActionItem(Icons.Rounded.DriveFileRenameOutline, "改名", palette.textPrimary, onRename)
                        DockActionItem(Icons.Rounded.Info, "属性", palette.textPrimary, onInspect)
                    } else {
                        DockActionItem(Icons.Rounded.DriveFileRenameOutline, "批量改名", palette.accent, onBatchRename)
                        DockActionItem(Icons.Rounded.Share, "分享", palette.textPrimary, onShare)
                    }
                    DockActionItem(Icons.Rounded.DeleteOutline, "删除", palette.danger, onDelete)
                }
            }
        }
    }
}

@Composable
fun ClipboardFloatingPill(
    clipboard: ClipboardState?,
    visible: Boolean,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette

    AnimatedVisibility(
        visible = visible && clipboard != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        clipboard?.let { clip ->
            val verb = if (clip.operation == ClipboardOperation.COPY) "已复制" else "已剪切"
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceElevated,
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "$verb ${clip.items.size} 项",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accent)
                            .clickable(onClick = onPaste)
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "粘贴到此",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = onClear, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空剪贴板",
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CreateActionFab(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        FloatingActionButton(
            onClick = onClick,
            shape = CircleShape,
            containerColor = palette.accent,
            contentColor = Color.White,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            modifier = Modifier
                .navigationBarsPadding()
                .padding(end = 18.dp, bottom = 18.dp)
                .size(52.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "新建",
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun DockActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
