package com.folio.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import com.folio.files.BuildConfig
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics
import com.folio.files.update.GitHubReleaseItem
import com.folio.files.update.GitHubUpdateEngine
import com.folio.files.update.VersionRelation
import com.folio.files.util.FileFormatters
import java.io.File

@Immutable
data class AppUpdateUiState(
    val isVisible: Boolean = false,
    val isLoading: Boolean = false,
    val releases: List<GitHubReleaseItem> = emptyList(),
    val sourceLabel: String = "",
    val latestAvailableRelease: GitHubReleaseItem? = null,
    val selectedTag: String? = null,
    val autoCheckEnabled: Boolean = true,
    val errorMessage: String? = null,
    val downloadingTag: String? = null,
    val downloadingFileName: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val readyApkFile: File? = null,
    val readyApkTag: String? = null,
    val readyApkFileName: String? = null,
    val readyApkIsOlder: Boolean = false,
    val needsInstallPermission: Boolean = false
) {
    val isDownloading: Boolean get() = downloadingTag != null
    val hasUpdateBadge: Boolean get() = latestAvailableRelease != null
}

/**
 * Full-featured in-app GitHub Release picker & updater overlay (Release APKs only).
 * Users can browse all published versions, inspect each version's changelog, select any version,
 * download with live progress/speed, and trigger Android's system PackageInstaller directly.
 */
@Composable
fun AppUpdateOverlay(
    state: AppUpdateUiState,
    onRefresh: () -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onSelectRelease: (String) -> Unit,
    onDownloadRelease: (GitHubReleaseItem) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReadyApk: () -> Unit,
    onSaveReadyApkToDownloads: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val maxSheetWidth = LocalFolioAdaptiveMetrics.current.centeredSheetMaxWidthDp
    var showNewerOnly by remember { mutableStateOf(false) }

    val newerCount = remember(state.releases) {
        state.releases.count {
            GitHubUpdateEngine.relationToCurrent(it.versionName, BuildConfig.VERSION_NAME) == VersionRelation.NEWER
        }
    }
    val displayedReleases = remember(state.releases, showNewerOnly) {
        if (showNewerOnly && newerCount > 0) {
            state.releases.filter {
                GitHubUpdateEngine.relationToCurrent(it.versionName, BuildConfig.VERSION_NAME) == VersionRelation.NEWER
            }
        } else {
            state.releases
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = palette.canvas
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "检查更新 · 版本列表",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (state.sourceLabel.isNotBlank()) {
                            "当前 v${BuildConfig.VERSION_NAME} · ${state.sourceLabel}"
                        } else {
                            "当前 v${BuildConfig.VERSION_NAME} · 仅拉取 Release 正式版（免 API 限流）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isLoading
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新版本列表",
                        tint = palette.textSecondary
                    )
                }
                IconButton(onClick = { onOpenInBrowser(GitHubUpdateEngine.RELEASES_PAGE_URL) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "在浏览器中打开 GitHub Releases",
                        tint = palette.textSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.textPrimary
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            // Compact silent auto-check preference bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated.copy(alpha = 0.65f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "启动时静默检查新版本",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "有外网时仅显示侧边栏提醒；无外网自动静默跳过",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
                Switch(
                    checked = state.autoCheckEnabled,
                    onCheckedChange = onToggleAutoCheck
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            // Active download progress / permission / install ready card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .let { m -> if (maxSheetWidth > 0) m.widthIn(max = maxSheetWidth.dp) else m }
                ) {
            AnimatedVisibility(
                visible = state.isDownloading || state.readyApkFile != null || state.needsInstallPermission,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                UpdateTransferBanner(
                    state = state,
                    onCancelDownload = onCancelDownload,
                    onInstallReadyApk = onInstallReadyApk,
                    onSaveReadyApkToDownloads = onSaveReadyApkToDownloads,
                    onOpenInstallPermissionSettings = onOpenInstallPermissionSettings
                )
            }

            // Main content area
            when {
                state.isLoading && state.releases.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(32.dp)
                        ) {
                            CircularProgressIndicator(color = palette.accent)
                            Text(
                                text = "正在从 GitHub 获取版本列表...",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "数据源：github.com/Numenort/Folio/releases（需可访问 GitHub 的外网环境）",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textMuted
                            )
                        }
                    }
                }

                state.errorMessage != null && state.releases.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.surfaceElevated)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(18.dp))
                                .padding(22.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(palette.warning.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = palette.warning,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Text(
                                text = "无法连接 GitHub 版本服务",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = onRefresh,
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("重试")
                                }
                                OutlinedButton(
                                    onClick = { onOpenInBrowser(GitHubUpdateEngine.RELEASES_PAGE_URL) },
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("浏览器打开")
                                }
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        // Optional inline error if refresh failed while stale cached list is visible
                        if (state.errorMessage != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.warning.copy(alpha = 0.12f))
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = palette.warning,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = state.errorMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("重试", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        // Filter & summary header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChipPill(
                                label = "全部版本 (${state.releases.size})",
                                selected = !showNewerOnly,
                                onClick = { showNewerOnly = false }
                            )
                            if (newerCount > 0) {
                                FilterChipPill(
                                    label = "可更新 ($newerCount)",
                                    selected = showNewerOnly,
                                    accentColor = palette.success,
                                    onClick = { showNewerOnly = true }
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent
                                )
                            } else {
                                Text(
                                    text = if (newerCount > 0) "发现 $newerCount 个新版" else "已是最新",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (newerCount > 0) palette.success else palette.textMuted
                                )
                            }
                        }

                        if (displayedReleases.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "暂无可用的 GitHub Release 版本",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textMuted
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(
                                    items = displayedReleases,
                                    key = { it.tagName }
                                ) { release ->
                                    val relation = GitHubUpdateEngine.relationToCurrent(
                                        release.versionName,
                                        BuildConfig.VERSION_NAME
                                    )
                                    val isExpanded = state.selectedTag == release.tagName
                                    val isThisDownloading = state.downloadingTag == release.tagName
                                    ReleaseVersionCard(
                                        release = release,
                                        relation = relation,
                                        isExpanded = isExpanded,
                                        isAnyDownloading = state.isDownloading,
                                        isThisDownloading = isThisDownloading,
                                        onToggleExpand = { onSelectRelease(release.tagName) },
                                        onDownload = { onDownloadRelease(release) },
                                        onOpenInBrowser = { onOpenInBrowser(release.htmlUrl) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
                }
            }
        }
    }
}

@Composable
private fun UpdateTransferBanner(
    state: AppUpdateUiState,
    onCancelDownload: () -> Unit,
    onInstallReadyApk: () -> Unit,
    onSaveReadyApkToDownloads: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val borderColor = when {
        state.needsInstallPermission -> palette.warning.copy(alpha = 0.55f)
        state.readyApkFile != null -> palette.success.copy(alpha = 0.5f)
        else -> palette.accent.copy(alpha = 0.45f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when {
            state.isDownloading -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "正在下载 ${state.downloadingTag} (${state.downloadingFileName.orEmpty()})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onCancelDownload,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("取消", color = palette.danger)
                    }
                }
                val rawProgress = if (state.totalBytes > 0L) {
                    (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    -1f
                }
                val smoothProgress by animateFloatAsState(
                    targetValue = rawProgress.coerceAtLeast(0f),
                    animationSpec = tween(durationMillis = 110, easing = LinearEasing),
                    label = "updateDownloadProgress"
                )
                if (rawProgress >= 0f) {
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = palette.accent,
                        trackColor = palette.surfaceSubtle
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = palette.accent,
                        trackColor = palette.surfaceSubtle
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val dlStr = FileFormatters.formatSize(state.downloadedBytes)
                    val totalStr = if (state.totalBytes > 0L) FileFormatters.formatSize(state.totalBytes) else "未知大小"
                    val pct = if (rawProgress >= 0f) " · ${(smoothProgress * 100f).toInt()}%" else ""
                    Text(
                        text = "$dlStr / $totalStr$pct",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = palette.textSecondary
                    )
                    if (state.speedBytesPerSec > 0L) {
                        Text(
                            text = "${FileFormatters.formatSize(state.speedBytesPerSec)}/s",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent
                        )
                    }
                }
            }

            state.needsInstallPermission -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = palette.warning,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "需要授权「安装未知应用」权限",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                }
                Text(
                    text = "已下载 ${state.readyApkTag.orEmpty()} 安装包，请在系统设置中允许 Folio 安装应用，开启后返回本页面将自动唤起安装。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenInstallPermissionSettings,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("前往开启权限")
                    }
                    OutlinedButton(
                        onClick = onSaveReadyApkToDownloads,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("存到 Download")
                    }
                }
            }

            state.readyApkFile != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = palette.success,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "安装包已就绪：${state.readyApkTag.orEmpty()}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "${state.readyApkFileName.orEmpty()} · ${FileFormatters.formatSize(state.readyApkFile.length())}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
                if (state.readyApkIsOlder) {
                    Text(
                        text = "提示：所选为历史版本，Android 系统不允许直接降级覆盖安装。建议先点「存到 Download」，卸载当前版本后再安装。",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.warning
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onInstallReadyApk,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.InstallMobile,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("立即安装")
                    }
                    OutlinedButton(
                        onClick = onSaveReadyApkToDownloads,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("存到 Download")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseVersionCard(
    release: GitHubReleaseItem,
    relation: VersionRelation,
    isExpanded: Boolean,
    isAnyDownloading: Boolean,
    isThisDownloading: Boolean,
    onToggleExpand: () -> Unit,
    onDownload: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val isNewer = relation == VersionRelation.NEWER
    val isCurrent = relation == VersionRelation.CURRENT
    val borderColor = when {
        isExpanded -> palette.accent
        isNewer -> palette.success.copy(alpha = 0.55f)
        else -> palette.hairline
    }
    val containerBg = if (isNewer && isExpanded) {
        palette.accentSoft.copy(alpha = 0.25f)
    } else {
        palette.surfaceElevated
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(containerBg)
            .border(if (isExpanded || isNewer) 1.dp else 0.5.dp, borderColor, RoundedCornerShape(15.dp))
            .clickable(onClick = onToggleExpand)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header row: version pill, relation badge, date, expand icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (isNewer) palette.accent else palette.surfaceSubtle)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = release.tagName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isNewer) palette.surfaceElevated else palette.textPrimary
                )
            }

            val (badgeText, badgeColor) = when (relation) {
                VersionRelation.NEWER -> "新版本" to palette.success
                VersionRelation.CURRENT -> "当前版本" to palette.accent
                VersionRelation.OLDER -> "历史版本" to palette.textMuted
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor
                )
            }

            if (release.isPrerelease) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.warning.copy(alpha = 0.15f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "预发布",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.warning
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            val dateText = GitHubUpdateEngine.formatPublishedDate(release.publishedAt)
            if (dateText.isNotEmpty()) {
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
            Icon(
                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }

        // Release title + Release APK summary line
        if (release.title.isNotBlank() && !release.title.equals(release.tagName, ignoreCase = true)) {
            Text(
                text = release.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = if (isExpanded) 3 else 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val apk = release.releaseApk
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (apk != null) {
                val sizeStr = if (apk.sizeBytes > 0L) FileFormatters.formatSize(apk.sizeBytes) else ""
                Text(
                    text = buildString {
                        append(apk.name)
                        if (sizeStr.isNotEmpty()) append(" · ").append(sizeStr)
                        if (apk.isUnsigned) append(" · 未签名")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (apk.isUnsigned) palette.warning else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else if (!release.assetChecked) {
                Text(
                    text = if (isExpanded) "正在检测 Release 安装包..." else "点此展开并检测 Release 安装包",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Text(
                    text = "该版本未附带 Release APK 安装包",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    modifier = Modifier.weight(1f)
                )
            }

            if (!isExpanded && apk != null && !apk.isUnsigned && isNewer) {
                FilledTonalButton(
                    onClick = onDownload,
                    enabled = !isAnyDownloading,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(
                        text = if (isThisDownloading) "下载中" else "更新",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Expanded details: changelog notes + action buttons
        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

                val cleanedNotes = remember(release.body) { cleanReleaseNotes(release.body) }
                if (cleanedNotes.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.surfaceSubtle.copy(alpha = 0.65f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "版本说明",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textMuted
                        )
                        Text(
                            text = cleanedNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }

                if (apk?.isUnsigned == true) {
                    Text(
                        text = "注意：此版本仅包含未签名 APK，Android 系统无法直接安装。",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.warning
                    )
                } else if (relation == VersionRelation.OLDER) {
                    Text(
                        text = "说明：下载历史版本后，如需降级安装请先卸载当前版本（可点下载后「存到 Download」备用）。",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (apk != null || !release.assetChecked) {
                        val actionText = when {
                            isThisDownloading -> "正在下载..."
                            apk == null -> "检测并下载 ${release.tagName}"
                            isNewer -> "下载并更新 ${release.tagName}"
                            isCurrent -> "重新下载安装"
                            else -> "下载 ${release.tagName}"
                        }
                        if (isNewer) {
                            Button(
                                onClick = onDownload,
                                enabled = !isAnyDownloading && apk?.isUnsigned != true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(actionText, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onDownload,
                                enabled = !isAnyDownloading && apk?.isUnsigned != true,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = palette.surfaceSubtle,
                                    contentColor = palette.textPrimary
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(actionText, fontWeight = FontWeight.Medium)
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    OutlinedButton(
                        onClick = onOpenInBrowser,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("GitHub", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    accentColor: Color? = null,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val activeColor = accentColor ?: palette.accent
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) activeColor.copy(alpha = 0.16f) else palette.surfaceElevated)
            .border(
                width = if (selected) 1.dp else 0.5.dp,
                color = if (selected) activeColor else palette.hairline,
                shape = RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) activeColor else palette.textSecondary
        )
    }
}

private fun cleanReleaseNotes(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace("\r\n", "\n")
        .lines()
        .map { line ->
            line.trimEnd()
                .replace(Regex("^#{1,6}\\s+"), "")
                .replace(Regex("^\\*\\s+"), "• ")
                .replace(Regex("^-\\s+"), "• ")
        }
        .filterNot { it.startsWith("**Full Changelog**") }
        .joinToString("\n")
        .trim()
        .take(1500)
}
