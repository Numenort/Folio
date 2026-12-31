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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.engine.ImageOutputFormat
import com.folio.files.engine.MediaToolkitEngine
import com.folio.files.engine.PdfPageFitMode
import com.folio.files.engine.VideoMediaInfo
import com.folio.files.engine.ZipEncryptionMode
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Dialog for packing files into a standard or password-protected ZIP (WinZip AES-256 or ZipCrypto).
 */
@Composable
fun CompressZipOptionsDialog(
    defaultArchiveName: String,
    itemCount: Int,
    onConfirm: (archiveName: String, password: String?, mode: ZipEncryptionMode) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var nameField by remember(defaultArchiveName) {
        val dot = defaultArchiveName.lastIndexOf('.')
        val sel = if (dot > 0) TextRange(0, dot) else TextRange(0, defaultArchiveName.length)
        mutableStateOf(TextFieldValue(defaultArchiveName, selection = sel))
    }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var encMode by remember { mutableStateOf(ZipEncryptionMode.AES_256) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Text(
                text = "打包为 ZIP（$itemCount 项）",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameField,
                    onValueChange = { nameField = it },
                    singleLine = true,
                    label = { Text("压缩包名称") },
                    placeholder = { Text("例如 backup.zip") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    label = { Text("加密密码（留空则不加密）") },
                    placeholder = { Text("可选：设置解压密码") },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "显示/隐藏密码",
                                tint = palette.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (password.isNotEmpty()) {
                    Text("加密算法", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
                    listOf(ZipEncryptionMode.AES_256, ZipEncryptionMode.ZIP_CRYPTO).forEach { mode ->
                        val selected = encMode == mode
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                                .border(
                                    width = if (selected) 1.dp else 0.5.dp,
                                    color = if (selected) palette.accent else palette.hairline,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { encMode = mode }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) palette.accent else palette.textPrimary
                            )
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textMuted
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消", color = palette.textSecondary)
                }
                Button(
                    onClick = {
                        val trimmedName = nameField.text.trim()
                        if (trimmedName.isNotEmpty()) {
                            val pwd = password.takeIf { it.isNotEmpty() }
                            val effectiveMode = if (pwd != null) encMode else ZipEncryptionMode.NONE
                            onConfirm(trimmedName, pwd, effectiveMode)
                            onDismiss()
                        }
                    },
                    enabled = nameField.text.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (password.isNotEmpty()) "加密打包" else "开始打包")
                }
            }
        }
    )
}

/**
 * Prompts the user for a password when browsing or extracting an encrypted ZIP / 7z / RAR archive.
 */
@Composable
fun ArchivePasswordDialog(
    archiveName: String,
    errorMessage: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        icon = {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
            }
        },
        title = {
            Text(
                text = "输入压缩包密码",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "「$archiveName」已加密，请输入解压密码（仅保存在本次会话内存中）",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    placeholder = { Text("输入解压密码") },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "显示/隐藏",
                                tint = palette.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    isError = !errorMessage.isNullOrBlank(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.danger
                    )
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消", color = palette.textSecondary)
                }
                Button(
                    onClick = { if (password.isNotEmpty()) onConfirm(password) },
                    enabled = password.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("解锁")
                }
            }
        }
    )
}

/**
 * BottomSheet for 4-way parallel batch image compression & format conversion (JPG / WebP / PNG).
 */
@Composable
fun ImageCompressSheet(
    targets: List<FileNode>,
    onConfirm: (format: ImageOutputFormat, quality: Int, maxEdgePx: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var format by remember { mutableStateOf(ImageOutputFormat.JPEG) }
    var quality by remember { mutableFloatStateOf(82f) }
    var maxEdgePx by remember { mutableIntStateOf(0) }
    val totalOrig = remember(targets) { targets.sumOf { it.size.coerceAtLeast(0L) } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("图片压缩 / 格式转换", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(
                        text = "已选 ${targets.size} 张 · 原总大小 ${FileFormatters.formatSize(totalOrig)} · 4 路并发处理",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            Text("输出格式", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ImageOutputFormat.entries.forEach { fmt ->
                    val selected = format == fmt
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                            .border(if (selected) 1.dp else 0.dp, if (selected) palette.accent else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable { format = fmt }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = fmt.extension.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) palette.accent else palette.textSecondary
                        )
                    }
                }
            }

            if (format != ImageOutputFormat.PNG) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("压缩画质", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
                    Text("${quality.roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = palette.accent)
                }
                Slider(
                    value = quality,
                    onValueChange = { quality = it },
                    valueRange = 45f..95f,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Text("分辨率缩放（限制最长边）", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(0 to "原尺寸", 2560 to "2560px", 1920 to "1920px", 1280 to "1280px").forEach { (edge, label) ->
                    val selected = maxEdgePx == edge
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                            .clickable { maxEdgePx = edge }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) palette.accent else palette.textSecondary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消", color = palette.textSecondary)
                }
                Button(
                    onClick = {
                        onConfirm(format, quality.roundToInt(), maxEdgePx)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("开始处理")
                }
            }
        }
    }
}

/**
 * BottomSheet for combining 1 or more images into a crisp multi-page PDF with drag-free reordering.
 */
@Composable
fun ImagesToPdfSheet(
    targets: List<FileNode>,
    onConfirm: (orderedNodes: List<FileNode>, pdfFileName: String, fitMode: PdfPageFitMode) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var ordered by remember(targets) { mutableStateOf(targets) }
    var fileName by remember(targets) {
        val defaultName = if (targets.size == 1) {
            "${targets.first().name.substringBeforeLast('.')}.pdf"
        } else {
            "Folio_图集_${targets.size}页.pdf"
        }
        mutableStateOf(defaultName)
    }
    var fitMode by remember { mutableStateOf(PdfPageFitMode.FIT_IMAGE) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("多图一键合成 PDF", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text("共 ${ordered.size} 页 · 自动校正拍照 EXIF 旋转", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                }
            }

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                singleLine = true,
                label = { Text("输出 PDF 文件名") },
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PdfPageFitMode.entries.forEach { mode ->
                    val selected = fitMode == mode
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                            .border(if (selected) 1.dp else 0.dp, if (selected) palette.accent else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable { fitMode = mode }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (mode == PdfPageFitMode.FIT_IMAGE) "原图比例" else "标准 A4",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) palette.accent else palette.textPrimary
                        )
                        Text(
                            text = if (mode == PdfPageFitMode.FIT_IMAGE) "紧贴无白边" else "统一打印纸",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
            }

            if (ordered.size > 1) {
                Text("页面顺序（可上下微调）", style = MaterialTheme.typography.labelMedium, color = palette.textMuted)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surfaceSubtle)
                ) {
                    itemsIndexed(ordered, key = { _, n -> n.path }) { idx, node ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}.",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.accent,
                                modifier = Modifier.width(24.dp)
                            )
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    if (idx > 0) {
                                        val m = ordered.toMutableList()
                                        val item = m.removeAt(idx)
                                        m.add(idx - 1, item)
                                        ordered = m
                                    }
                                },
                                enabled = idx > 0,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = {
                                    if (idx < ordered.lastIndex) {
                                        val m = ordered.toMutableList()
                                        val item = m.removeAt(idx)
                                        m.add(idx + 1, item)
                                        ordered = m
                                    }
                                },
                                enabled = idx < ordered.lastIndex,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消", color = palette.textSecondary)
                }
                Button(
                    onClick = {
                        if (fileName.isNotBlank()) {
                            onConfirm(ordered, fileName.trim(), fitMode)
                            onDismiss()
                        }
                    },
                    enabled = fileName.isNotBlank() && ordered.isNotEmpty(),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("生成 PDF")
                }
            }
        }
    }
}

/**
 * BottomSheet for lossless zero-reencode video trimming (MediaExtractor + MediaMuxer).
 */
@Composable
fun VideoTrimSheet(
    node: FileNode,
    onConfirmTrim: (startMs: Long, endMs: Long, outputFileName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var info by remember(node.path) { mutableStateOf<VideoMediaInfo?>(null) }
    var probeError by remember(node.path) { mutableStateOf<String?>(null) }
    var range by remember(node.path) { mutableStateOf(0f..1f) }
    var outName by remember(node.path) {
        val stem = node.name.substringBeforeLast('.').ifBlank { node.name }
        mutableStateOf("${stem}_clip.mp4")
    }

    LaunchedEffect(node.path) {
        val res = MediaToolkitEngine.probeVideoInfo(File(node.path))
        res.fold(
            onSuccess = {
                info = it
                if (it.durationMs <= 1000L) {
                    probeError = "视频时长过短，无法截取"
                }
            },
            onFailure = { probeError = "无法读取视频信息：${it.message}" }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("视频无损截取片段", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(
                        text = "${node.name} · 零重编码直拷轨道，原画秒裁",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when {
                probeError != null -> {
                    Text(probeError.orEmpty(), color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
                info == null -> {
                    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                else -> {
                    val durMs = info!!.durationMs
                    val startMs = (range.start * durMs).roundToLong().coerceIn(0L, durMs)
                    val endMs = (range.endInclusive * durMs).roundToLong().coerceIn(startMs + 500L, durMs)
                    val clipMs = (endMs - startMs).coerceAtLeast(0L)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceSubtle)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("起点", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                            Text(formatTrimTime(startMs), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = palette.accent)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("截取时长", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                            Text(formatTrimTime(clipMs), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("终点", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                            Text(formatTrimTime(endMs), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = palette.accent)
                        }
                    }

                    RangeSlider(
                        value = range,
                        onValueChange = { next ->
                            if (next.endInclusive - next.start >= (1000f / durMs.toFloat()).coerceAtMost(0.5f)) {
                                range = next
                            }
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = outName,
                        onValueChange = { outName = it },
                        singleLine = true,
                        label = { Text("输出文件名") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("取消", color = palette.textSecondary)
                        }
                        Button(
                            onClick = {
                                if (outName.isNotBlank() && endMs > startMs) {
                                    onConfirmTrim(startMs, endMs, outName.trim())
                                    onDismiss()
                                }
                            },
                            enabled = outName.isNotBlank() && endMs > startMs,
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("无损秒截")
                        }
                    }
                }
            }
        }
    }
}

private fun formatTrimTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
