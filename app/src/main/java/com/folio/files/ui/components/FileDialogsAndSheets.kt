package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.engine.UniversalArchiveEngine
import com.folio.files.model.FileNode
import com.folio.files.model.InstalledAppEntry
import com.folio.files.model.SortConfig
import com.folio.files.model.SortDirection
import com.folio.files.model.SortField
import com.folio.files.model.StorageBackend
import com.folio.files.model.ViewDensity
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.viewmodel.InspectorState
import com.folio.files.util.FileFormatters

@Composable
fun SortAndViewBottomSheet(
    sortConfig: SortConfig,
    viewDensity: ViewDensity,
    onUpdateSort: ((SortConfig) -> SortConfig) -> Unit,
    onSelectDensity: (ViewDensity) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "排序与显示",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(16.dp))

            Text("视图密度", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceSubtle)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                listOf(
                    ViewDensity.COMFORTABLE to "舒适列表",
                    ViewDensity.COMPACT to "紧凑桌面",
                    ViewDensity.GRID to "网格预览"
                ).forEach { (density, label) ->
                    val selected = density == viewDensity
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) palette.surfaceElevated else Color.Transparent)
                            .clickable { onSelectDensity(density) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) palette.accent else palette.textSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("排序方式", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    SortField.NAME to "名称",
                    SortField.DATE to "修改时间",
                    SortField.SIZE to "大小",
                    SortField.TYPE to "类型"
                ).forEach { (field, label) ->
                    val active = sortConfig.field == field
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) palette.accentSoft else palette.surfaceSubtle)
                            .clickable {
                                onUpdateSort { cur ->
                                    if (cur.field == field) {
                                        cur.copy(
                                            direction = if (cur.direction == SortDirection.ASC) SortDirection.DESC else SortDirection.ASC
                                        )
                                    } else {
                                        cur.copy(field = field, direction = SortDirection.ASC)
                                    }
                                }
                            }
                            .padding(vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) palette.accent else palette.textSecondary,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (active) {
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                imageVector = if (sortConfig.direction == SortDirection.ASC) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            SheetSwitchRow(
                title = "文件夹优先置顶",
                checked = sortConfig.foldersFirst,
                onCheckedChange = { checked -> onUpdateSort { it.copy(foldersFirst = checked) } }
            )
            SheetSwitchRow(
                title = "显示隐藏文件（. 开头）",
                checked = sortConfig.showHidden,
                onCheckedChange = { checked -> onUpdateSort { it.copy(showHidden = checked) } }
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SheetSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = FolioThemeTokens.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun ItemContextMenuSheet(
    node: FileNode,
    isPinned: Boolean,
    showLocateFolder: Boolean = false,
    onLocateFolder: () -> Unit = {},
    onOpenInNewTab: () -> Unit,
    onOpenInBottomSplit: () -> Unit = {},
    onOpenExternally: () -> Unit,
    onBrowseZip: () -> Unit,
    onExtractZip: () -> Unit,
    onCompressZip: () -> Unit,
    onInspectExif: () -> Unit = {},
    onCompressImage: () -> Unit = {},
    onImageToPdf: () -> Unit = {},
    onTrimVideo: () -> Unit = {},
    onExtractVideoAudio: () -> Unit = {},
    onMoveToVault: () -> Unit = {},
    onEditTags: () -> Unit = {},
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onTogglePin: () -> Unit,
    onInspect: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileIconBadge(node = node, isSelected = false, size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (node.isDirectory) "文件夹" else FileFormatters.formatSize(node.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), thickness = 0.5.dp, color = palette.hairline)

            if (showLocateFolder) {
                ContextMenuRow(Icons.Rounded.FolderOpen, "打开所在文件夹", palette.accent) {
                    onDismiss(); onLocateFolder()
                }
            }

            if (node.isDirectory) {
                ContextMenuRow(Icons.Rounded.Tab, "在新标签页中打开", palette.textPrimary) {
                    onDismiss(); onOpenInNewTab()
                }
                ContextMenuRow(Icons.Rounded.ViewAgenda, "在双栏下半屏打开", palette.textPrimary) {
                    onDismiss(); onOpenInBottomSplit()
                }
                ContextMenuRow(
                    Icons.Rounded.PushPin,
                    if (isPinned) "从侧边收藏夹移除" else "固定到侧边收藏夹",
                    palette.textPrimary
                ) {
                    onDismiss(); onTogglePin()
                }
            } else {
                if (UniversalArchiveEngine.isSupportedArchive(node.name)) {
                    ContextMenuRow(Icons.Rounded.FolderZip, "免解压浏览内容", palette.accent) {
                        onDismiss(); onBrowseZip()
                    }
                    ContextMenuRow(Icons.Rounded.Unarchive, "解压到同名文件夹", palette.textPrimary) {
                        onDismiss(); onExtractZip()
                    }
                }
                if (node.isImage) {
                    ContextMenuRow(Icons.Rounded.GppMaybe, "照片 EXIF / 抹除定位隐私", palette.textPrimary) {
                        onDismiss(); onInspectExif()
                    }
                    ContextMenuRow(Icons.Rounded.Image, "图片压缩 / 转换格式", palette.textPrimary) {
                        onDismiss(); onCompressImage()
                    }
                    ContextMenuRow(Icons.Rounded.PictureAsPdf, "转为 PDF 文档", palette.textPrimary) {
                        onDismiss(); onImageToPdf()
                    }
                }
                if (node.isVideo) {
                    ContextMenuRow(Icons.Rounded.ContentCut, "无损截取视频片段", palette.accent) {
                        onDismiss(); onTrimVideo()
                    }
                    ContextMenuRow(Icons.Rounded.AudioFile, "无损提取纯音频（M4A）", palette.textPrimary) {
                        onDismiss(); onExtractVideoAudio()
                    }
                }
                ContextMenuRow(Icons.Rounded.Lock, "移入隐私保险箱（AES-256）", palette.textPrimary) {
                    onDismiss(); onMoveToVault()
                }
                ContextMenuRow(Icons.AutoMirrored.Rounded.OpenInNew, "用其他应用打开", palette.textPrimary) {
                    onDismiss(); onOpenExternally()
                }
                ContextMenuRow(Icons.Rounded.Share, "分享文件", palette.textPrimary) {
                    onDismiss(); onShare()
                }
            }
            ContextMenuRow(Icons.AutoMirrored.Rounded.Label, "彩色标签", palette.textPrimary) {
                onDismiss(); onEditTags()
            }
            ContextMenuRow(Icons.Rounded.FolderZip, "打包压缩为 ZIP", palette.textPrimary) {
                onDismiss(); onCompressZip()
            }
            ContextMenuRow(Icons.Rounded.ContentCopy, "复制", palette.textPrimary) {
                onDismiss(); onCopy()
            }
            ContextMenuRow(Icons.Rounded.ContentCut, "剪切", palette.textPrimary) {
                onDismiss(); onCut()
            }
            ContextMenuRow(Icons.Rounded.DriveFileRenameOutline, "重命名", palette.textPrimary) {
                onDismiss(); onRename()
            }
            ContextMenuRow(Icons.Rounded.Info, "属性与校验和", palette.textPrimary) {
                onDismiss(); onInspect()
            }
            ContextMenuRow(Icons.Rounded.DeleteOutline, "删除", palette.danger) {
                onDismiss(); onDelete()
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun CreateNewMenuSheet(
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            ContextMenuRow(Icons.Rounded.CreateNewFolder, "新建文件夹", palette.textPrimary) {
                onDismiss(); onNewFolder()
            }
            ContextMenuRow(Icons.AutoMirrored.Rounded.NoteAdd, "新建空白文件", palette.textPrimary) {
                onDismiss(); onNewFile()
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ContextMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}

@Composable
fun TextInputDialog(
    title: String,
    initialValue: String,
    placeholder: String,
    confirmLabel: String,
    selectStemBeforeExtension: Boolean = false,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialSelection = remember(initialValue, selectStemBeforeExtension) {
        if (selectStemBeforeExtension) {
            val dot = initialValue.lastIndexOf('.')
            if (dot > 0) TextRange(0, dot) else TextRange(0, initialValue.length)
        } else {
            TextRange(initialValue.length)
        }
    }
    var fieldValue by remember(initialValue) {
        mutableStateOf(TextFieldValue(initialValue, selection = initialSelection))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = fieldValue,
                onValueChange = { fieldValue = it },
                singleLine = true,
                placeholder = { Text(placeholder) },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = fieldValue.text.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                    onDismiss()
                }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun PathJumpDialog(
    currentPath: String,
    onJump: (String) -> Unit,
    onCopiedToast: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var text by remember(currentPath) { mutableStateOf(currentPath) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("当前路径 / 跳转", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(currentPath))
                        onCopiedToast()
                    }
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("复制当前路径")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onJump(text); onDismiss() }) {
                Text("前往")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

private const val DELETE_CONFIRM_PHRASE = "确认删除"

@Composable
fun DeleteConfirmDialog(
    count: Int,
    firstName: String,
    canMoveToTrash: Boolean = false,
    titleOverride: String? = null,
    onMoveToTrash: (() -> Unit)? = null,
    onConfirmPermanent: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var permanentMode by remember(count, firstName, canMoveToTrash) {
        mutableStateOf(!canMoveToTrash || onMoveToTrash == null)
    }
    var confirmInput by remember(count, firstName, permanentMode) { mutableStateOf("") }
    val isConfirmed = confirmInput.trim() == DELETE_CONFIRM_PHRASE

    val itemDesc = if (count == 1) "「$firstName」" else "所选的 $count 项（含「$firstName」等）"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = titleOverride ?: if (permanentMode) "危险操作：彻底永久删除" else "删除文件",
                style = MaterialTheme.typography.titleMedium,
                color = if (permanentMode) palette.danger else palette.textPrimary
            )
        },
        text = {
            Column {
                if (!permanentMode) {
                    Text(
                        text = "将$itemDesc 移入本地回收站（保留 30 天，可随时一键还原到原目录）。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        onClick = { permanentMode = true },
                        modifier = Modifier.align(Alignment.Start)
                    ) {
                        Text(
                            text = "不进回收站，改为彻底永久删除 ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.danger
                        )
                    }
                } else {
                    Text(
                        text = "即将彻底永久删除$itemDesc，此操作不可撤销且无法从回收站找回。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "为防止误删，请在下方输入「$DELETE_CONFIRM_PHRASE」以执行删除：",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirmInput,
                        onValueChange = { confirmInput = it },
                        singleLine = true,
                        placeholder = { Text("输入：$DELETE_CONFIRM_PHRASE") },
                        isError = confirmInput.isNotEmpty() && !isConfirmed,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (canMoveToTrash && onMoveToTrash != null) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = { permanentMode = false }) {
                            Text("‹ 返回移入回收站", color = palette.accent)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!permanentMode && onMoveToTrash != null) {
                Button(
                    onClick = {
                        onMoveToTrash()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                ) {
                    Text("移入回收站")
                }
            } else {
                TextButton(
                    enabled = isConfirmed,
                    onClick = {
                        if (confirmInput.trim() == DELETE_CONFIRM_PHRASE) {
                            onConfirmPermanent()
                            onDismiss()
                        }
                    }
                ) {
                    Text(
                        text = "执行彻底删除",
                        color = if (isConfirmed) palette.danger else palette.textMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun FileInspectorSheet(
    state: InspectorState,
    onComputeChecksums: () -> Unit,
    onCopiedToast: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val clipboard = LocalClipboardManager.current
    val node = state.node

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileIconBadge(node = node, isSelected = false, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (node.isDirectory) "文件夹" else "${node.extension.uppercase().ifEmpty { "文件" }} · ${node.category.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
            Spacer(Modifier.height(12.dp))

            InspectorRow(
                label = "路径",
                value = node.path,
                trailingClick = {
                    clipboard.setText(AnnotatedString(node.path))
                    onCopiedToast()
                }
            )
            InspectorRow(
                label = "大小",
                value = when {
                    state.isCalculatingSize -> "正在统计..."
                    state.calculatedSize != null -> "${FileFormatters.formatSize(state.calculatedSize)} (${state.calculatedSize} 字节)"
                    else -> "-"
                }
            )
            InspectorRow(
                label = "修改时间",
                value = FileFormatters.formatExactDateTime(node.lastModified)
            )
            InspectorRow(
                label = "访问引擎",
                value = when (node.backend) {
                    StorageBackend.LOCAL_POSIX -> "原生 POSIX/NIO 直读"
                    StorageBackend.SD_CARD -> "外置 SD 卡引擎"
                    StorageBackend.SAF_DOCUMENT -> "系统 SAF 文档授权"
                    StorageBackend.SHIZUKU -> "Shizuku UserService"
                }
            )

            if (!node.isDirectory) {
                Spacer(Modifier.height(12.dp))
                when {
                    state.checksums != null -> {
                        InspectorRow("MD5", state.checksums.md5, monospace = true) {
                            clipboard.setText(AnnotatedString(state.checksums.md5))
                            onCopiedToast()
                        }
                        InspectorRow("SHA-256", state.checksums.sha256, monospace = true) {
                            clipboard.setText(AnnotatedString(state.checksums.sha256))
                            onCopiedToast()
                        }
                    }
                    state.isCalculatingChecksums -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("正在计算 MD5 与 SHA-256...", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                    else -> {
                        OutlinedButton(
                            onClick = onComputeChecksums,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("计算 MD5 / SHA-256 校验和")
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun InspectorRow(
    label: String,
    value: String,
    monospace: Boolean = false,
    trailingClick: (() -> Unit)? = null
) {
    val palette = FolioThemeTokens.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (trailingClick != null) Modifier.clickable(onClick = trailingClick) else Modifier)
            .padding(vertical = 6.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = palette.textPrimary
        )
    }
}

@Composable
fun AppSafPickerSheet(
    currentPath: String,
    apps: List<InstalledAppEntry>,
    isLoading: Boolean,
    onLoadApps: () -> Unit,
    onPickAppPath: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val isObb = currentPath.contains("/obb")
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        onLoadApps()
    }

    val filtered = remember(apps, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) apps
        else apps.filter {
            it.label.lowercase().contains(needle) || it.packageName.lowercase().contains(needle)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "按应用授权 ${if (isObb) "Android/obb" else "Android/data"}",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "点选应用后将跳转至系统文件选择器定位该应用目录，点底部「使用此文件夹」即可永久授权。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("搜索应用名或包名（如 微信 / com.tencent.mm）") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))

            if (isLoading && apps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(filtered, key = { it.packageName }) { appEntry ->
                        val targetPath = if (isObb) appEntry.obbPath else appEntry.dataPath
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onDismiss()
                                    onPickAppPath(targetPath)
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = appEntry.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = appEntry.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (appEntry.isGrantedSaf) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "已授权",
                                    tint = palette.success,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text(
                                    text = "授权",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accent
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
