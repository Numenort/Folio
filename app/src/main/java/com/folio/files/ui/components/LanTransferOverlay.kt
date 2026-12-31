package com.folio.files.ui.components

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.StopScreenShare
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.lan.LanServerState
import com.folio.files.lan.LanTransferDirection
import com.folio.files.lan.QrCodeGenerator
import com.folio.files.lan.RemoteControlBackend
import com.folio.files.lan.ScreenMirrorStats
import com.folio.files.lan.ScreenResolutionPreset
import com.folio.files.lan.ScreenStreamCodecMode
import com.folio.files.model.ShizukuStatus
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics
import com.folio.files.util.FileFormatters

/**
 * Full-screen Phone Control Panel for zero-client LAN Web Transfer & WebDAV Workstation
 * (Android <-> Mac / Windows / Tablet).
 */
@Composable
fun LanTransferOverlay(
    visible: Boolean,
    serverState: LanServerState,
    screenMirrorStats: ScreenMirrorStats = ScreenMirrorStats(),
    remoteControlEnabled: Boolean = true,
    remoteControlBackend: RemoteControlBackend = RemoteControlBackend.NONE,
    shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_INSTALLED,
    currentFolderPath: String,
    currentFolderLabel: String,
    primaryRootPath: String,
    canShareCurrentFolder: Boolean,
    onClose: () -> Unit,
    onStartServer: (shareWholeStorage: Boolean) -> Unit,
    onStopServer: () -> Unit,
    onRefreshIp: () -> Unit,
    onSwitchScope: (shareWholeStorage: Boolean) -> Unit,
    onTogglePin: (Boolean) -> Unit,
    onRegeneratePin: () -> Unit,
    onRegenerateQr: () -> Unit,
    onToggleReadOnly: (Boolean) -> Unit,
    onToggleWebDav: (Boolean) -> Unit,
    onSelectIdleTimeout: (Int) -> Unit,
    onKickClient: (String) -> Unit,
    onSendClipboard: (String) -> Unit,
    onRequestStartScreenMirror: () -> Unit = {},
    onStopScreenMirror: () -> Unit = {},
    onUpdateScreenMirrorConfig: (resolutionId: String?, fps: Int?, quality: Int?, bitrateMbps: Int?, codecId: String?) -> Unit = { _, _, _, _, _ -> },
    onToggleRemoteControl: (Boolean) -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit = {},
    onOpenAppDetailsSettings: () -> Unit = {},
    onRequestShizuku: () -> Unit = {},
    onOpenQrScanner: () -> Unit = {},
    onCopiedToast: (String) -> Unit
) {
    if (!visible) return
    val palette = FolioThemeTokens.palette
    val clipboardManager = LocalClipboardManager.current
    var shareWholeStorage by remember(serverState.sharedRootPath, primaryRootPath, canShareCurrentFolder) {
        mutableStateOf(
            if (serverState.isRunning) {
                serverState.sharedRootPath == primaryRootPath
            } else {
                !canShareCurrentFolder
            }
        )
    }
    var showQrExpanded by remember { mutableStateOf(true) }
    var clipDraft by remember { mutableStateOf(serverState.clipboardText) }
    LaunchedEffect(serverState.clipboardText) {
        clipDraft = serverState.clipboardText
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceElevated)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "局域网快传与互连",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Text(
                    text = "手机 ↔ 电脑 / 安卓设备互传文件、实时投屏与远程控屏",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
            Box(
                modifier = Modifier
                    .padding(end = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (serverState.isRunning) palette.success.copy(alpha = 0.14f)
                        else palette.surfaceSubtle
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (serverState.isRunning) palette.success else palette.textMuted)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (serverState.isRunning) "运行中" else "已停止",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (serverState.isRunning) palette.success else palette.textMuted
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

        val maxSheetWidth = LocalFolioAdaptiveMetrics.current.centeredSheetMaxWidthDp
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { m -> if (maxSheetWidth > 0) m.widthIn(max = maxSheetWidth.dp) else m }
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            // Auto-stopped gentle banner
            if (!serverState.isRunning && !serverState.autoStoppedMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = serverState.autoStoppedMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.accent
                    )
                }
            }

            // Scan-to-Connect Peer Android Device Card (works independently of local server!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.success.copy(alpha = 0.10f))
                    .border(0.8.dp, palette.success.copy(alpha = 0.34f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenQrScanner)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.success.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = palette.success,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "扫码连接另一台安卓设备",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "扫码即新增远程标签页，支持双向互传与操控对方屏幕，随时切回主页",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.success)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "扫一扫",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            // Hero Power + URL + QR Code Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (serverState.isRunning) palette.success.copy(alpha = 0.15f) else palette.accentSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (serverState.isRunning) Icons.Rounded.Wifi else Icons.Rounded.Devices,
                            contentDescription = null,
                            tint = if (serverState.isRunning) palette.success else palette.accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (serverState.isRunning) "快传服务已就绪" else "开启局域网快传",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (serverState.isRunning) {
                                "浏览器打开下方地址、扫码免密直连，或通过 WebDAV 挂载为本地磁盘"
                            } else {
                                "确保手机与 Mac / Windows 处于同一 Wi-Fi 或连接手机热点"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }

                if (serverState.isRunning) {
                    Spacer(Modifier.height(14.dp))
                    val primaryUrl = serverState.urls.firstOrNull()
                    if (primaryUrl != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.accentSoft.copy(alpha = 0.55f))
                                .clickable {
                                    clipboardManager.setText(AnnotatedString(primaryUrl))
                                    onCopiedToast("已复制访问地址：$primaryUrl")
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = primaryUrl,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.accent
                                )
                                if (serverState.urls.size > 1) {
                                    Text(
                                        text = "备用地址：${serverState.urls.drop(1).joinToString(" · ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                            IconButton(onClick = onRefreshIp, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "刷新 IP", tint = palette.accent, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(primaryUrl))
                                    onCopiedToast("已复制访问地址")
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "复制地址", tint = palette.accent, modifier = Modifier.size(18.dp))
                            }
                        }

                        // One-time Scannable QR Code Section
                        if (serverState.qrAuthUrl.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.surfaceSubtle)
                                    .padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showQrExpanded = !showQrExpanded },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (serverState.pinEnabled) "扫码免输地址与 PIN（一次性有效）" else "扫码直连二维码",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (showQrExpanded) "收起" else "展开",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.accent
                                    )
                                }
                                if (showQrExpanded) {
                                    Spacer(Modifier.height(10.dp))
                                    QrCodeBox(
                                        content = serverState.qrAuthUrl,
                                        sizeDp = 168.dp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (serverState.pinEnabled) {
                                            OutlinedButton(
                                                onClick = onRegenerateQr,
                                                shape = RoundedCornerShape(9.dp)
                                            ) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("刷新二维码", fontSize = 12.sp)
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(serverState.qrAuthUrl))
                                                onCopiedToast("已复制一键免密直连链接")
                                            },
                                            shape = RoundedCornerShape(9.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("复制免密链接", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.danger.copy(alpha = 0.1f))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = serverState.error ?: "未检测到局域网 IP，请先连接 Wi-Fi 或开启个人热点",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.danger,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onRefreshIp) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "刷新 IP", tint = palette.danger)
                            }
                        }
                    }

                    if (serverState.pinEnabled) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surfaceSubtle)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("访问 PIN 验证码（Web / WebDAV 通用）", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                                Text(
                                    text = serverState.pinCode.toCharArray().joinToString(" "),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                            }
                            OutlinedButton(onClick = onRegeneratePin, shape = RoundedCornerShape(10.dp)) {
                                Text("更换 PIN")
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        if (serverState.isRunning) onStopServer() else onStartServer(shareWholeStorage)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (serverState.isRunning) palette.danger else palette.accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (serverState.isRunning) "停止局域网快传服务" else "启动局域网快传服务",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Live HD Phone Screen Mirror Card (view real-time screen in Mac / Windows browser)
            if (serverState.isRunning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.surfaceElevated)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (screenMirrorStats.isSharing) palette.success.copy(alpha = 0.16f)
                                    else palette.accentSoft
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (screenMirrorStats.isSharing) Icons.AutoMirrored.Rounded.ScreenShare else Icons.AutoMirrored.Rounded.StopScreenShare,
                                contentDescription = null,
                                tint = if (screenMirrorStats.isSharing) palette.success else palette.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "实时屏幕共享（网页端投屏）",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (screenMirrorStats.isSharing) {
                                    val bps = screenMirrorStats.bitrateBytesPerSec
                                    val speed = if (bps >= 1024 * 1024) {
                                        "${"%.2f".format(bps / (1024.0 * 1024.0))} MB/s"
                                    } else {
                                        "${bps / 1024} KB/s"
                                    }
                                    val codecTag = if (screenMirrorStats.codecMode == ScreenStreamCodecMode.H264) "H.264" else "MJPEG"
                                    "$codecTag · ${screenMirrorStats.width}×${screenMirrorStats.height} · ${"%.1f".format(screenMirrorStats.actualFps)} FPS · $speed · ${screenMirrorStats.viewerCount} 人观看"
                                } else {
                                    "默认硬件 H.264 零拷贝编码（60 FPS / 省流 90%），电脑端可实时切分辨率与码率"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (screenMirrorStats.isSharing) palette.success else palette.textMuted
                            )
                        }
                    }

                    // Codec Mode Switcher (H.264 Hardware vs MJPEG Compat)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ScreenStreamCodecMode.entries.forEach { mode ->
                            val selected = screenMirrorStats.codecMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                                    .clickable { onUpdateScreenMirrorConfig(null, null, null, null, mode.id) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (mode == ScreenStreamCodecMode.H264) "H.264 极速省流" else "MJPEG 兼容",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) palette.accent else palette.textSecondary
                                )
                            }
                        }
                    }

                    // Quick resolution chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ScreenResolutionPreset.entries.forEach { preset ->
                            val selected = screenMirrorStats.resolutionPreset == preset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                                    .clickable { onUpdateScreenMirrorConfig(preset.id, null, null, null, null) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = preset.id.uppercase().let { if (it == "NATIVE") "原画" else it },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) palette.accent else palette.textSecondary
                                )
                            }
                        }
                    }

                    // Quick FPS & Bitrate chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(60, 30, 15).forEach { fps ->
                            val selected = screenMirrorStats.targetFps == fps
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                                    .clickable { onUpdateScreenMirrorConfig(null, fps, null, null, null) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$fps FPS",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) palette.accent else palette.textSecondary
                                )
                            }
                        }
                    }

                    if (screenMirrorStats.codecMode == ScreenStreamCodecMode.H264) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(2 to "2M 省流", 4 to "4M 均衡", 8 to "8M 高清", 14 to "14M 超清").forEach { (mbps, label) ->
                                val selected = screenMirrorStats.bitrateLimitMbps == mbps
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
                                        .clickable { onUpdateScreenMirrorConfig(null, null, null, mbps, null) }
                                        .padding(vertical = 6.dp),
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
                    }

                    // Remote phone control toggle + 1-tap direct authorization buttons
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceSubtle.copy(alpha = 0.72f))
                            .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "允许远程操控本机",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = when {
                                        serverState.readOnly -> "只读模式下已自动禁用远程操控"
                                        !remoteControlEnabled -> "已关闭（对方仅可观看屏幕）"
                                        else -> remoteControlBackend.label
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        !remoteControlEnabled || serverState.readOnly -> palette.textMuted
                                        remoteControlBackend != RemoteControlBackend.NONE -> palette.success
                                        else -> palette.warning
                                    }
                                )
                            }
                            Switch(
                                checked = remoteControlEnabled && !serverState.readOnly,
                                enabled = !serverState.readOnly,
                                onCheckedChange = onToggleRemoteControl
                            )
                        }

                        if (remoteControlEnabled && !serverState.readOnly && remoteControlBackend == RemoteControlBackend.NONE) {
                            if (shizukuStatus == ShizukuStatus.PERMISSION_REQUIRED || shizukuStatus == ShizukuStatus.NOT_RUNNING) {
                                Button(
                                    onClick = onRequestShizuku,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.success),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (shizukuStatus == ShizukuStatus.PERMISSION_REQUIRED) {
                                            "一键授权 Shizuku（推荐 · 毫秒级跟手）"
                                        } else {
                                            "一键启动 Shizuku（推荐 · 毫秒级跟手）"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onOpenAccessibilitySettings,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = "一键直达无障碍授权",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accent,
                                        maxLines = 1
                                    )
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    OutlinedButton(
                                        onClick = onOpenAppDetailsSettings,
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                                        modifier = Modifier.weight(0.9f)
                                    ) {
                                        Text(
                                            text = "解锁受限设置",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                Text(
                                    text = "若系统提示「受限制的设置」无法打开无障碍：点「解锁受限设置」→ 右上角 ⋮ → 允许受限制的设置，再回来一键开启即可。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textMuted
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (screenMirrorStats.isSharing) onStopScreenMirror()
                            else onRequestStartScreenMirror()
                        },
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (screenMirrorStats.isSharing) palette.danger else palette.accent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = if (screenMirrorStats.isSharing) Icons.AutoMirrored.Rounded.StopScreenShare else Icons.AutoMirrored.Rounded.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = if (screenMirrorStats.isSharing) "停止实时屏幕共享" else "开启实时屏幕共享",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // WebDAV Native Disk Mount Card (macOS Finder / Windows Explorer)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FolderShared, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("WebDAV 无线挂载为电脑本地磁盘", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        Text("支持 Mac 访达 (Cmd+K) 与 Windows 映射网络驱动器", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    }
                    Switch(checked = serverState.webDavEnabled, onCheckedChange = onToggleWebDav)
                }
                if (serverState.isRunning && serverState.webDavEnabled && serverState.webDavUrl.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.surfaceSubtle)
                            .clickable {
                                clipboardManager.setText(AnnotatedString(serverState.webDavUrl))
                                onCopiedToast("已复制 WebDAV 挂载地址")
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = serverState.webDavUrl,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent
                            )
                            Text(
                                text = if (serverState.pinEnabled) {
                                    "账号：${serverState.webDavUsername}   密码：${serverState.pinCode}"
                                } else {
                                    "已关闭 PIN，可直接以「客人 / 匿名」身份挂载"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制", tint = palette.accent, modifier = Modifier.size(17.dp))
                    }
                }
            }

            // Connected Clients Management Card
            if (serverState.isRunning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.surfaceElevated)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Computer, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "已连接设备 (${serverState.connectedClients.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (serverState.activeTransfers > 0) {
                            Text(
                                text = "传输中 (${serverState.activeTransfers})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.success
                            )
                        }
                    }
                    if (serverState.connectedClients.isEmpty()) {
                        Text(
                            text = "暂无已认证设备接入，电脑打开网址或挂载 WebDAV 后会显示在这里",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted
                        )
                    } else {
                        serverState.connectedClients.forEachIndexed { idx, client ->
                            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(palette.accentSoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (client.viaWebDav) Icons.Rounded.FolderShared else Icons.Rounded.Devices,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = client.deviceLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${client.ip} · 最近活跃 ${FileFormatters.formatRelativeDate(client.lastSeenAtMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textMuted
                                    )
                                }
                                TextButton(onClick = { onKickClient(client.id) }) {
                                    Icon(Icons.Rounded.LinkOff, contentDescription = null, tint = palette.danger, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("断开", color = palette.danger, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            // Share Scope, Security & Idle Auto-Stop Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("共享范围、安全与省电", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                Text(
                    text = "共享路径：${if (shareWholeStorage) primaryRootPath else currentFolderPath}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surfaceSubtle)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val scopeOptions = buildList {
                        if (canShareCurrentFolder) {
                            add(false to "当前目录 ($currentFolderLabel)")
                        }
                        add(true to "全部内部存储")
                    }
                    scopeOptions.forEach { (whole, title) ->
                        val active = shareWholeStorage == whole
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) palette.surfaceElevated else Color.Transparent)
                                .clickable {
                                    shareWholeStorage = whole
                                    if (serverState.isRunning) onSwitchScope(whole)
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) palette.accent else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                LanToggleRow(
                    title = "4 位 PIN 码访问保护",
                    subtitle = "防止公共 Wi-Fi 他人访问（关闭后可免密直连）",
                    checked = serverState.pinEnabled,
                    onCheckedChange = onTogglePin
                )
                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                LanToggleRow(
                    title = "仅只读模式",
                    subtitle = "开启后电脑端只能浏览和下载，禁止上传、改名、编辑或删除",
                    checked = serverState.readOnly,
                    onCheckedChange = onToggleReadOnly
                )
                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

                // Idle Auto-Stop selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Timer, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("无操作自动停服（省电防忘关）", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    }
                    val presets = listOf(0 to "关闭", 10 to "10分", 15 to "15分", 30 to "30分", 60 to "60分")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.surfaceSubtle)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        presets.forEach { (mins, label) ->
                            val selected = serverState.idleTimeoutMinutes == mins
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) palette.surfaceElevated else Color.Transparent)
                                    .clickable { onSelectIdleTimeout(mins) }
                                    .padding(vertical = 7.dp),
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
                }
            }

            // Bidirectional Clipboard Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("跨设备快传剪贴板", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                OutlinedTextField(
                    value = clipDraft,
                    onValueChange = { clipDraft = it },
                    placeholder = { Text("输入链接或文本，Mac/Windows 网页端可一键拉取") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val pasted = clipboardManager.getText()?.text.orEmpty()
                            if (pasted.isNotEmpty()) {
                                clipDraft = pasted
                                onSendClipboard(pasted)
                                onCopiedToast("已粘贴并同步到电脑端")
                            } else {
                                onCopiedToast("手机剪贴板为空")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("粘贴发送")
                    }
                    OutlinedButton(
                        onClick = {
                            if (clipDraft.isNotEmpty()) {
                                clipboardManager.setText(AnnotatedString(clipDraft))
                                onCopiedToast("已复制到手机剪贴板")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("复制内容")
                    }
                    Button(
                        onClick = {
                            onSendClipboard(clipDraft)
                            onCopiedToast("已更新跨设备文本")
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("同步")
                    }
                }
            }

            // Live stats & recent activity log
            if (serverState.isRunning || serverState.recentLogs.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.surfaceElevated)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("传输记录", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        Text(
                            text = "发 ${FileFormatters.formatSize(serverState.bytesSent)} · 收 ${FileFormatters.formatSize(serverState.bytesReceived)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                    if (serverState.recentLogs.isEmpty()) {
                        Text(
                            text = "等待 Mac / Windows 浏览器或 WebDAV 客户端连接...",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted
                        )
                    } else {
                        serverState.recentLogs.take(12).forEach { log ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = when (log.direction) {
                                        LanTransferDirection.UPLOAD -> Icons.Rounded.ArrowDownward
                                        LanTransferDirection.DOWNLOAD -> Icons.Rounded.ArrowUpward
                                        LanTransferDirection.ACTION -> Icons.Rounded.Devices
                                    },
                                    contentDescription = null,
                                    tint = when (log.direction) {
                                        LanTransferDirection.UPLOAD -> palette.success
                                        LanTransferDirection.DOWNLOAD -> palette.accent
                                        LanTransferDirection.ACTION -> palette.textMuted
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = log.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${log.detail} · ${log.clientIp}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun QrCodeBox(
    content: String,
    sizeDp: Dp
) {
    val matrix = remember(content) {
        runCatching { QrCodeGenerator.encode(content) }.getOrNull()
    } ?: return

    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val quiet = 2
            val total = matrix.size + quiet * 2
            val cell = minOf(size.width, size.height) / total.toFloat()
            val offsetX = (size.width - cell * total) / 2f
            val offsetY = (size.height - cell * total) / 2f
            val darkColor = Color(0xFF0F172A)
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = darkColor,
                            topLeft = Offset(
                                x = offsetX + (x + quiet) * cell,
                                y = offsetY + (y + quiet) * cell
                            ),
                            size = Size(cell + 0.35f, cell + 0.35f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LanToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = FolioThemeTokens.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
