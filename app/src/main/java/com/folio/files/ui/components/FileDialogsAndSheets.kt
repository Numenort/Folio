package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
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
import com.folio.files.data.CustomFontManager
import com.folio.files.engine.UniversalArchiveEngine
import com.folio.files.model.FileNode
import com.folio.files.model.InstalledAppEntry
import com.folio.files.model.SortConfig
import com.folio.files.model.SortDirection
import com.folio.files.model.SortField
import com.folio.files.model.StorageBackend
import com.folio.files.model.ViewDensity
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics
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
    FolioElegantBottomSheet(onDismissRequest = onDismiss) {
        FolioSheetHeader(
            title = "排序与显示",
            subtitle = "自定义视图密度、排序字段与隐藏项",
            icon = Icons.Rounded.Tune
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Text("视图密度", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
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
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (selected) palette.surfaceElevated else Color.Transparent)
                            .border(
                                width = if (selected) 0.5.dp else 0.dp,
                                color = if (selected) palette.hairline else Color.Transparent,
                                shape = RoundedCornerShape(11.dp)
                            )
                            .clickable { onSelectDensity(density) }
                            .padding(vertical = 9.dp),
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
                    SortField.DATE to "时间",
                    SortField.SIZE to "大小",
                    SortField.TYPE to "类型"
                ).forEach { (field, label) ->
                    val active = sortConfig.field == field
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) palette.accentSoft else palette.surfaceSubtle)
                            .border(
                                width = if (active) 1.dp else 0.dp,
                                color = if (active) palette.accent.copy(alpha = 0.4f) else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            )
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
                            .padding(vertical = 10.dp),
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

            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .background(palette.surfaceSubtle.copy(alpha = 0.55f))
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(15.dp))
                    .padding(horizontal = 14.dp, vertical = 2.dp)
            ) {
                SheetSwitchRow(
                    title = "文件夹优先置顶",
                    checked = sortConfig.foldersFirst,
                    onCheckedChange = { checked -> onUpdateSort { it.copy(foldersFirst = checked) } }
                )
                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                SheetSwitchRow(
                    title = "显示隐藏文件（. 开头）",
                    checked = sortConfig.showHidden,
                    onCheckedChange = { checked -> onUpdateSort { it.copy(showHidden = checked) } }
                )
            }
            Spacer(Modifier.height(10.dp))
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
            .padding(vertical = 8.dp),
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
    onApplyFontFile: () -> Unit = {},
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
    val sideBySide = LocalFolioAdaptiveMetrics.current.useSideBySideSplitPane
    FolioElegantBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.surfaceSubtle.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileIconBadge(node = node, isSelected = false, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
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

            Spacer(Modifier.height(10.dp))

            if (showLocateFolder) {
                ContextMenuRow(Icons.Rounded.FolderOpen, "打开所在文件夹", palette.accent) {
                    onDismiss(); onLocateFolder()
                }
            }

            if (node.isDirectory) {
                ContextMenuRow(Icons.Rounded.Tab, "在新标签页中打开", palette.accent) {
                    onDismiss(); onOpenInNewTab()
                }
                ContextMenuRow(
                    Icons.Rounded.ViewAgenda,
                    if (sideBySide) "在双栏右侧打开" else "在双栏下半屏打开",
                    Color(0xFF6366F1)
                ) {
                    onDismiss(); onOpenInBottomSplit()
                }
                ContextMenuRow(
                    Icons.Rounded.PushPin,
                    if (isPinned) "从侧边收藏夹移除" else "固定到侧边收藏夹",
                    Color(0xFFF59E0B)
                ) {
                    onDismiss(); onTogglePin()
                }
            } else {
                if (CustomFontManager.isSupportedFontFileName(node.name)) {
                    ContextMenuRow(Icons.Rounded.TextFields, "设为 Folio 应用字体", palette.accent) {
                        onDismiss(); onApplyFontFile()
                    }
                }
                if (UniversalArchiveEngine.isSupportedArchive(node.name)) {
                    ContextMenuRow(Icons.Rounded.FolderZip, "免解压浏览内容", palette.accent) {
                        onDismiss(); onBrowseZip()
                    }
                    ContextMenuRow(Icons.Rounded.Unarchive, "解压到同名文件夹", Color(0xFF0EA5E9)) {
                        onDismiss(); onExtractZip()
                    }
                }
                if (node.isImage) {
                    ContextMenuRow(Icons.Rounded.GppMaybe, "照片 EXIF / 抹除定位隐私", Color(0xFF10B981)) {
                        onDismiss(); onInspectExif()
                    }
                    ContextMenuRow(Icons.Rounded.Image, "图片压缩 / 转换格式", palette.accent) {
                        onDismiss(); onCompressImage()
                    }
                    ContextMenuRow(Icons.Rounded.PictureAsPdf, "转为 PDF 文档", Color(0xFFF43F5E)) {
                        onDismiss(); onImageToPdf()
                    }
                }
                if (node.isVideo) {
                    ContextMenuRow(Icons.Rounded.ContentCut, "无损截取视频片段", palette.accent) {
                        onDismiss(); onTrimVideo()
                    }
                    ContextMenuRow(Icons.Rounded.AudioFile, "无损提取纯音频（M4A）", Color(0xFF8B5CF6)) {
                        onDismiss(); onExtractVideoAudio()
                    }
                }
                ContextMenuRow(Icons.Rounded.Lock, "移入隐私保险箱（AES-256）", Color(0xFFEC4899)) {
                    onDismiss(); onMoveToVault()
                }
                ContextMenuRow(Icons.AutoMirrored.Rounded.OpenInNew, "用其他应用打开", palette.textPrimary) {
                    onDismiss(); onOpenExternally()
                }
                ContextMenuRow(Icons.Rounded.Share, "分享文件", palette.textPrimary) {
                    onDismiss(); onShare()
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), thickness = 0.5.dp, color = palette.hairline)

            ContextMenuRow(Icons.AutoMirrored.Rounded.Label, "彩色标签", Color(0xFFF59E0B)) {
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
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), thickness = 0.5.dp, color = palette.hairline)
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
    FolioElegantBottomSheet(onDismissRequest = onDismiss) {
        FolioSheetHeader(
            title = "新建项目",
            subtitle = "在当前目录快速创建文件夹或空白文本",
            icon = Icons.Rounded.CreateNewFolder
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CreateActionTile(
                icon = Icons.Rounded.CreateNewFolder,
                title = "新建文件夹",
                subtitle = "整理分类目录",
                tint = palette.accent,
                onClick = { onDismiss(); onNewFolder() },
                modifier = Modifier.weight(1f)
            )
            CreateActionTile(
                icon = Icons.AutoMirrored.Rounded.NoteAdd,
                title = "新建空白文件",
                subtitle = "支持文本 / 代码",
                tint = Color(0xFF10B981),
                onClick = { onDismiss(); onNewFile() },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun CreateActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(tint.copy(alpha = 0.13f), palette.surfaceSubtle.copy(alpha = 0.65f))
                )
            )
            .border(0.7.dp, tint.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(palette.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textMuted
        )
    }
}

@Composable
private fun ContextMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val iconBg = if (tint == palette.textPrimary) palette.surfaceSubtle else tint.copy(alpha = 0.13f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (tint == palette.danger || tint == palette.accent) FontWeight.Medium else FontWeight.Normal,
            color = if (tint == palette.danger) palette.danger else palette.textPrimary
        )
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

    FolioElegantDialog(
        onDismissRequest = onDismiss,
        title = title,
        icon = Icons.Rounded.Edit,
        content = {
            OutlinedTextField(
                value = fieldValue,
                onValueChange = { fieldValue = it },
                singleLine = true,
                shape = RoundedCornerShape(13.dp),
                placeholder = { Text(placeholder) },
                modifier = Modifier.fillMaxWidth()
            )
        },
        actions = {
            FolioDialogActionBar(
                confirmLabel = confirmLabel,
                confirmEnabled = fieldValue.text.trim().isNotEmpty(),
                onDismiss = onDismiss,
                onConfirm = {
                    val trimmed = fieldValue.text.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                    onDismiss()
                }
            )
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
    val palette = FolioThemeTokens.palette
    val clipboardManager = LocalClipboardManager.current
    var text by remember(currentPath) { mutableStateOf(currentPath) }

    FolioElegantDialog(
        onDismissRequest = onDismiss,
        title = "路径直达与复制",
        subtitle = "输入目标绝对路径或一键复制当前路径",
        icon = Icons.Rounded.Route,
        content = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                shape = RoundedCornerShape(13.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accentSoft.copy(alpha = 0.6f))
                    .clickable {
                        clipboardManager.setText(AnnotatedString(currentPath))
                        onCopiedToast()
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "复制当前路径",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent
                )
            }
        },
        actions = {
            FolioDialogActionBar(
                dismissLabel = "关闭",
                confirmLabel = "前往目录",
                confirmEnabled = text.trim().isNotEmpty(),
                onDismiss = onDismiss,
                onConfirm = {
                    onJump(text)
                    onDismiss()
                }
            )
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

    FolioElegantDialog(
        onDismissRequest = onDismiss,
        title = titleOverride ?: if (permanentMode) "彻底永久删除" else "移入本地回收站",
        subtitle = if (permanentMode) "不可撤销 · 请二次确认防误删" else "保留 30 天，随时可一键还原",
        icon = if (permanentMode) Icons.Rounded.DeleteForever else Icons.Rounded.DeleteOutline,
        iconTint = if (permanentMode) palette.danger else palette.warning,
        titleColor = if (permanentMode) palette.danger else palette.textPrimary,
        content = {
            if (!permanentMode) {
                Text(
                    text = "将$itemDesc 移入本地回收站，原路径信息会被妥善保留。",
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.danger.copy(alpha = 0.08f))
                        .border(0.6.dp, palette.danger.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "即将彻底永久删除$itemDesc，此操作不可撤销且无法从回收站找回。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "请输入「$DELETE_CONFIRM_PHRASE」以继续：",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirmInput,
                    onValueChange = { confirmInput = it },
                    singleLine = true,
                    shape = RoundedCornerShape(13.dp),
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
        },
        actions = {
            if (!permanentMode && onMoveToTrash != null) {
                FolioDialogActionBar(
                    confirmLabel = "移入回收站",
                    confirmContainerColor = palette.accent,
                    onDismiss = onDismiss,
                    onConfirm = {
                        onMoveToTrash()
                        onDismiss()
                    }
                )
            } else {
                FolioDialogActionBar(
                    confirmLabel = "执行彻底删除",
                    confirmEnabled = isConfirmed,
                    confirmContainerColor = palette.danger,
                    onDismiss = onDismiss,
                    onConfirm = {
                        if (confirmInput.trim() == DELETE_CONFIRM_PHRASE) {
                            onConfirmPermanent()
                            onDismiss()
                        }
                    }
                )
            }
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

    FolioElegantBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceSubtle.copy(alpha = 0.65f))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileIconBadge(node = node, isSelected = false, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (node.isDirectory) "文件夹" else "${node.extension.uppercase().ifEmpty { "文件" }} · ${node.category.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceSubtle.copy(alpha = 0.45f))
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                InspectorRow(
                    label = "路径（点击复制）",
                    value = node.path,
                    trailingClick = {
                        clipboard.setText(AnnotatedString(node.path))
                        onCopiedToast()
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                InspectorRow(
                    label = "大小",
                    value = when {
                        state.isCalculatingSize -> "正在统计..."
                        state.calculatedSize != null -> "${FileFormatters.formatSize(state.calculatedSize)} (${state.calculatedSize} 字节)"
                        else -> "-"
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                InspectorRow(
                    label = "修改时间",
                    value = FileFormatters.formatExactDateTime(node.lastModified)
                )
                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                InspectorRow(
                    label = "访问引擎",
                    value = when (node.backend) {
                        StorageBackend.LOCAL_POSIX -> "原生 POSIX/NIO 直读"
                        StorageBackend.SD_CARD -> "外置 SD 卡引擎"
                        StorageBackend.SAF_DOCUMENT -> "系统 SAF 文档授权"
                        StorageBackend.SHIZUKU -> "Shizuku UserService"
                    }
                )
            }

            if (!node.isDirectory) {
                Spacer(Modifier.height(14.dp))
                when {
                    state.checksums != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.surfaceSubtle.copy(alpha = 0.45f))
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            InspectorRow("MD5（点击复制）", state.checksums.md5, monospace = true) {
                                clipboard.setText(AnnotatedString(state.checksums.md5))
                                onCopiedToast()
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                            InspectorRow("SHA-256（点击复制）", state.checksums.sha256, monospace = true) {
                                clipboard.setText(AnnotatedString(state.checksums.sha256))
                                onCopiedToast()
                            }
                        }
                    }
                    state.isCalculatingChecksums -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(13.dp))
                                .background(palette.surfaceSubtle)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent)
                            Spacer(Modifier.width(10.dp))
                            Text("正在计算 MD5 与 SHA-256...", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                    else -> {
                        OutlinedButton(
                            onClick = onComputeChecksums,
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            Text("计算 MD5 / SHA-256 校验和", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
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
            .padding(vertical = 8.dp)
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

    FolioElegantBottomSheet(onDismissRequest = onDismiss) {
        FolioSheetHeader(
            title = "按应用授权 ${if (isObb) "Android/obb" else "Android/data"}",
            subtitle = "点选应用并授权该目录即可永久访问",
            icon = Icons.Rounded.Security
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                shape = RoundedCornerShape(13.dp),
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
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = palette.accent)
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
                                .clip(RoundedCornerShape(11.dp))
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
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.accentSoft)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "授权",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accent
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
