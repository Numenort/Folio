package com.folio.files.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.BuildConfig
import com.folio.files.R
import com.folio.files.data.AppFontConfig
import com.folio.files.data.AppFontPreset
import com.folio.files.data.AppThemeMode
import com.folio.files.data.AppThemeStyle
import com.folio.files.data.FinderTagColor
import com.folio.files.data.MediaOpenBehavior
import com.folio.files.engine.TrashSummary
import com.folio.files.model.FavoriteItem
import com.folio.files.model.ShizukuStatus
import com.folio.files.model.StorageVolumeInfo
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics
import com.folio.files.util.FileFormatters
import com.folio.files.vault.VaultUiState

@Composable
fun SidebarDrawer(
    currentPath: String,
    volumes: List<StorageVolumeInfo>,
    builtInShortcuts: List<FavoriteItem>,
    customFavorites: List<FavoriteItem>,
    shizukuStatus: ShizukuStatus,
    themeMode: AppThemeMode,
    themeStyle: AppThemeStyle = AppThemeStyle.DEFAULT,
    fontConfig: AppFontConfig = AppFontConfig(),
    customFontDisplayName: String? = null,
    mediaOpenBehavior: MediaOpenBehavior = MediaOpenBehavior.ASK,
    isUsageChartMode: Boolean,
    isRecentsMode: Boolean = false,
    isTrashMode: Boolean = false,
    isVaultMode: Boolean = false,
    vaultState: VaultUiState = VaultUiState(),
    isSplitPaneMode: Boolean = false,
    activeTagView: FinderTagColor? = null,
    tagCounts: Map<FinderTagColor, Int> = emptyMap(),
    trashSummary: TrashSummary = TrashSummary(),
    isLanServerRunning: Boolean = false,
    currentRefreshRateHz: Int = 60,
    maxRefreshRateHz: Int = 60,
    onNavigate: (String) -> Unit,
    onOpenRecents: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: () -> Unit = {},
    onOpenLanTransfer: () -> Unit,
    onOpenQrScanner: () -> Unit = {},
    onToggleSplitPane: () -> Unit = {},
    onOpenTag: (FinderTagColor) -> Unit = {},
    onOpenStorageAnalyzer: (String) -> Unit,
    onRemoveCustomFavorite: (String) -> Unit,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onThemeStyleSelected: (AppThemeStyle) -> Unit = {},
    onOpenFontStudio: () -> Unit = {},
    onMediaOpenBehaviorSelected: (MediaOpenBehavior) -> Unit = {},
    latestUpdateTag: String? = null,
    onOpenAppUpdates: () -> Unit = {},
    onOpenChangelog: () -> Unit = {}
) {
    val palette = FolioThemeTokens.palette

    ModalDrawerSheet(
        modifier = Modifier
            .width(304.dp)
            .fillMaxHeight(),
        drawerContainerColor = palette.surfaceElevated,
        drawerContentColor = palette.textPrimary,
        drawerShape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
    ) {
        SidebarPanelBody(
            currentPath = currentPath,
            volumes = volumes,
            builtInShortcuts = builtInShortcuts,
            customFavorites = customFavorites,
            shizukuStatus = shizukuStatus,
            themeMode = themeMode,
            themeStyle = themeStyle,
            fontConfig = fontConfig,
            customFontDisplayName = customFontDisplayName,
            mediaOpenBehavior = mediaOpenBehavior,
            isUsageChartMode = isUsageChartMode,
            isRecentsMode = isRecentsMode,
            isTrashMode = isTrashMode,
            isVaultMode = isVaultMode,
            vaultState = vaultState,
            isSplitPaneMode = isSplitPaneMode,
            activeTagView = activeTagView,
            tagCounts = tagCounts,
            trashSummary = trashSummary,
            isLanServerRunning = isLanServerRunning,
            currentRefreshRateHz = currentRefreshRateHz,
            maxRefreshRateHz = maxRefreshRateHz,
            onNavigate = onNavigate,
            onOpenRecents = onOpenRecents,
            onOpenTrash = onOpenTrash,
            onOpenVault = onOpenVault,
            onOpenLanTransfer = onOpenLanTransfer,
            onOpenQrScanner = onOpenQrScanner,
            onToggleSplitPane = onToggleSplitPane,
            onOpenTag = onOpenTag,
            onOpenStorageAnalyzer = onOpenStorageAnalyzer,
            onRemoveCustomFavorite = onRemoveCustomFavorite,
            onThemeModeSelected = onThemeModeSelected,
            onThemeStyleSelected = onThemeStyleSelected,
            onOpenFontStudio = onOpenFontStudio,
            onMediaOpenBehaviorSelected = onMediaOpenBehaviorSelected,
            latestUpdateTag = latestUpdateTag,
            onOpenAppUpdates = onOpenAppUpdates,
            onOpenChangelog = onOpenChangelog
        )
    }
}

/**
 * Permanent docked left sidebar for Android tablets (>= 840dp), matching iPadOS Files / macOS Finder.
 */
@Composable
fun PermanentTabletSidebar(
    currentPath: String,
    volumes: List<StorageVolumeInfo>,
    builtInShortcuts: List<FavoriteItem>,
    customFavorites: List<FavoriteItem>,
    shizukuStatus: ShizukuStatus,
    themeMode: AppThemeMode,
    themeStyle: AppThemeStyle = AppThemeStyle.DEFAULT,
    fontConfig: AppFontConfig = AppFontConfig(),
    customFontDisplayName: String? = null,
    mediaOpenBehavior: MediaOpenBehavior = MediaOpenBehavior.ASK,
    isUsageChartMode: Boolean,
    isRecentsMode: Boolean = false,
    isTrashMode: Boolean = false,
    isVaultMode: Boolean = false,
    vaultState: VaultUiState = VaultUiState(),
    isSplitPaneMode: Boolean = false,
    activeTagView: FinderTagColor? = null,
    tagCounts: Map<FinderTagColor, Int> = emptyMap(),
    trashSummary: TrashSummary = TrashSummary(),
    isLanServerRunning: Boolean = false,
    currentRefreshRateHz: Int = 60,
    maxRefreshRateHz: Int = 60,
    onNavigate: (String) -> Unit,
    onOpenRecents: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: () -> Unit = {},
    onOpenLanTransfer: () -> Unit,
    onOpenQrScanner: () -> Unit = {},
    onToggleSplitPane: () -> Unit = {},
    onOpenTag: (FinderTagColor) -> Unit = {},
    onOpenStorageAnalyzer: (String) -> Unit,
    onRemoveCustomFavorite: (String) -> Unit,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onThemeStyleSelected: (AppThemeStyle) -> Unit = {},
    onOpenFontStudio: () -> Unit = {},
    onMediaOpenBehaviorSelected: (MediaOpenBehavior) -> Unit = {},
    latestUpdateTag: String? = null,
    onOpenAppUpdates: () -> Unit = {},
    onOpenChangelog: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    Row(
        modifier = modifier
            .width(276.dp)
            .fillMaxHeight()
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            color = palette.surfaceElevated,
            contentColor = palette.textPrimary
        ) {
            SidebarPanelBody(
                currentPath = currentPath,
                volumes = volumes,
                builtInShortcuts = builtInShortcuts,
                customFavorites = customFavorites,
                shizukuStatus = shizukuStatus,
                themeMode = themeMode,
                themeStyle = themeStyle,
                fontConfig = fontConfig,
                customFontDisplayName = customFontDisplayName,
                mediaOpenBehavior = mediaOpenBehavior,
                isUsageChartMode = isUsageChartMode,
                isRecentsMode = isRecentsMode,
                isTrashMode = isTrashMode,
                isVaultMode = isVaultMode,
                vaultState = vaultState,
                isSplitPaneMode = isSplitPaneMode,
                activeTagView = activeTagView,
                tagCounts = tagCounts,
                trashSummary = trashSummary,
                isLanServerRunning = isLanServerRunning,
                currentRefreshRateHz = currentRefreshRateHz,
                maxRefreshRateHz = maxRefreshRateHz,
                onNavigate = onNavigate,
                onOpenRecents = onOpenRecents,
                onOpenTrash = onOpenTrash,
                onOpenVault = onOpenVault,
                onOpenLanTransfer = onOpenLanTransfer,
                onOpenQrScanner = onOpenQrScanner,
                onToggleSplitPane = onToggleSplitPane,
                onOpenTag = onOpenTag,
                onOpenStorageAnalyzer = onOpenStorageAnalyzer,
                onRemoveCustomFavorite = onRemoveCustomFavorite,
                onThemeModeSelected = onThemeModeSelected,
                onThemeStyleSelected = onThemeStyleSelected,
                onOpenFontStudio = onOpenFontStudio,
                onMediaOpenBehaviorSelected = onMediaOpenBehaviorSelected,
                latestUpdateTag = latestUpdateTag,
                onOpenAppUpdates = onOpenAppUpdates,
                onOpenChangelog = onOpenChangelog
            )
        }
        VerticalDivider(thickness = 0.5.dp, color = palette.hairline)
    }
}

@Composable
private fun SidebarPanelBody(
    currentPath: String,
    volumes: List<StorageVolumeInfo>,
    builtInShortcuts: List<FavoriteItem>,
    customFavorites: List<FavoriteItem>,
    shizukuStatus: ShizukuStatus,
    themeMode: AppThemeMode,
    themeStyle: AppThemeStyle,
    fontConfig: AppFontConfig,
    customFontDisplayName: String?,
    mediaOpenBehavior: MediaOpenBehavior,
    isUsageChartMode: Boolean,
    isRecentsMode: Boolean,
    isTrashMode: Boolean,
    isVaultMode: Boolean,
    vaultState: VaultUiState,
    isSplitPaneMode: Boolean,
    activeTagView: FinderTagColor?,
    tagCounts: Map<FinderTagColor, Int>,
    trashSummary: TrashSummary,
    isLanServerRunning: Boolean,
    currentRefreshRateHz: Int,
    maxRefreshRateHz: Int,
    onNavigate: (String) -> Unit,
    onOpenRecents: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenLanTransfer: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onToggleSplitPane: () -> Unit,
    onOpenTag: (FinderTagColor) -> Unit,
    onOpenStorageAnalyzer: (String) -> Unit,
    onRemoveCustomFavorite: (String) -> Unit,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onThemeStyleSelected: (AppThemeStyle) -> Unit,
    onOpenFontStudio: () -> Unit,
    onMediaOpenBehaviorSelected: (MediaOpenBehavior) -> Unit,
    latestUpdateTag: String?,
    onOpenAppUpdates: () -> Unit,
    onOpenChangelog: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current
    val primaryRoot = volumes.firstOrNull { it.isPrimary }?.rootPath ?: "/storage/emulated/0"

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
            // Brand header with playful seasonal hat overlay & corner illustration
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(44.dp)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .align(Alignment.BottomStart)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Color.White)
                            .border(0.5.dp, palette.hairline, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                            contentDescription = "Folio",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .scale(1.45f)
                        )
                    }
                    if (themeStyle != AppThemeStyle.DEFAULT) {
                        BrandLogoSeasonalHat(
                            style = themeStyle,
                            modifier = Modifier.align(Alignment.TopEnd)
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Folio",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        text = when (themeStyle) {
                            AppThemeStyle.CHRISTMAS -> "圣诞限定 · 本地文件"
                            AppThemeStyle.SPRING -> "春日樱风 · 本地文件"
                            AppThemeStyle.SUMMER -> "盛夏晴海 · 本地文件"
                            AppThemeStyle.AUTUMN -> "秋意流金 · 本地文件"
                            AppThemeStyle.WINTER -> "冬日霜雪 · 本地文件"
                            AppThemeStyle.DEFAULT -> "本地文件系统"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (themeStyle != AppThemeStyle.DEFAULT) palette.accent else palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (themeStyle != AppThemeStyle.DEFAULT) {
                    SidebarHeaderSeasonalArt(style = themeStyle)
                }
            }

            Spacer(Modifier.height(10.dp))
            SectionHeader("存储位置")

            volumes.forEach { volume ->
                val isSelected = !isUsageChartMode && !isRecentsMode && !isTrashMode && !isVaultMode &&
                    !isSplitPaneMode && activeTagView == null && currentPath == volume.rootPath
                VolumeCardRow(
                    volume = volume,
                    selected = isSelected,
                    onClick = { onNavigate(volume.rootPath) }
                )
            }

            Spacer(Modifier.height(4.dp))
            DrawerNavItem(
                icon = Icons.Rounded.ViewAgenda,
                iconTint = Color(0xFF6366F1),
                label = if (adaptive.useSideBySideSplitPane) "左右双栏分屏" else "上下双栏分屏",
                badge = if (isSplitPaneMode) "已开启" else "跨栏快传",
                badgeColor = Color(0xFF6366F1),
                selected = isSplitPaneMode,
                onClick = onToggleSplitPane
            )
            DrawerNavItem(
                icon = Icons.Rounded.Devices,
                iconTint = if (isLanServerRunning) palette.success else Color(0xFF10B981),
                label = "局域网快传",
                badge = if (isLanServerRunning) "运行中" else "互传/控屏",
                badgeColor = if (isLanServerRunning) palette.success else Color(0xFF10B981),
                selected = false,
                onClick = onOpenLanTransfer
            )
            DrawerNavItem(
                icon = Icons.Rounded.QrCodeScanner,
                iconTint = Color(0xFF059669),
                label = "扫码连设备",
                badge = "新标签页",
                badgeColor = Color(0xFF059669),
                selected = false,
                onClick = onOpenQrScanner
            )
            DrawerNavItem(
                icon = Icons.Rounded.History,
                iconTint = Color(0xFF0EA5E9),
                label = "最近文件",
                selected = isRecentsMode,
                onClick = onOpenRecents
            )
            DrawerNavItem(
                icon = Icons.Rounded.DonutLarge,
                iconTint = Color(0xFF8B5CF6),
                label = "空间分析",
                badge = "圆环/大文件",
                badgeColor = Color(0xFF8B5CF6),
                selected = isUsageChartMode,
                onClick = { onOpenStorageAnalyzer(primaryRoot) }
            )
            DrawerNavItem(
                icon = Icons.Rounded.DeleteOutline,
                iconTint = Color(0xFFF59E0B),
                label = "本地回收站",
                badge = if (trashSummary.itemCount > 0) "${trashSummary.itemCount} 项" else "空",
                badgeColor = if (trashSummary.itemCount > 0) Color(0xFFF59E0B) else palette.textMuted,
                selected = isTrashMode,
                onClick = onOpenTrash
            )
            DrawerNavItem(
                icon = Icons.Rounded.Lock,
                iconTint = Color(0xFFEC4899),
                label = "隐私保险箱",
                badge = when {
                    vaultState.isUnlocked -> "已解锁 · ${vaultState.entries.size}"
                    vaultState.isInitialized -> "已锁定"
                    else -> "AES-256"
                },
                badgeColor = if (vaultState.isUnlocked) palette.success else Color(0xFFEC4899),
                selected = isVaultMode,
                onClick = onOpenVault
            )

            Spacer(Modifier.height(10.dp))
            SectionHeader("彩色标签")
            FinderTagColor.entries.forEach { tag ->
                val count = tagCounts[tag] ?: 0
                val isSelected = activeTagView == tag
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 1.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) tag.color.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { onOpenTag(tag) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(tag.color)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = tag.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) tag.color else palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (count > 0) {
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            SectionHeader("应用数据目录")

            val dataPath = "$primaryRoot/Android/data"
            val obbPath = "$primaryRoot/Android/obb"
            val badgeText = when (shizukuStatus) {
                ShizukuStatus.READY -> "Shizuku"
                ShizukuStatus.PERMISSION_REQUIRED -> "待授权"
                ShizukuStatus.CONNECTING -> "连接中"
                else -> "SAF"
            }
            val badgeColor = when (shizukuStatus) {
                ShizukuStatus.READY -> palette.success
                ShizukuStatus.PERMISSION_REQUIRED -> palette.warning
                else -> palette.accent
            }

            DrawerNavItem(
                icon = Icons.Rounded.Android,
                iconTint = Color(0xFF22C55E),
                label = "Android / data",
                badge = badgeText,
                badgeColor = badgeColor,
                selected = currentPath == dataPath || currentPath.startsWith("$dataPath/"),
                onClick = { onNavigate(dataPath) }
            )
            DrawerNavItem(
                icon = Icons.Rounded.Android,
                iconTint = Color(0xFF0EA5E9),
                label = "Android / obb",
                badge = badgeText,
                badgeColor = badgeColor,
                selected = currentPath == obbPath || currentPath.startsWith("$obbPath/"),
                onClick = { onNavigate(obbPath) }
            )

            Spacer(Modifier.height(10.dp))
            SectionHeader("常用位置")

            builtInShortcuts.forEach { item ->
                DrawerNavItem(
                    icon = Icons.Rounded.Folder,
                    iconTint = Color(0xFF3B82F6),
                    label = item.label,
                    selected = currentPath == item.path,
                    onClick = { onNavigate(item.path) }
                )
            }

            if (customFavorites.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                SectionHeader("我的收藏")
                customFavorites.forEach { fav ->
                    DrawerNavItem(
                        icon = Icons.Rounded.PushPin,
                        iconTint = palette.accent,
                        label = fav.label,
                        selected = currentPath == fav.path,
                        trailingAction = {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "移除收藏",
                                tint = palette.textMuted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .clickable { onRemoveCustomFavorite(fav.path) }
                            )
                        },
                        onClick = { onNavigate(fav.path) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
            Spacer(Modifier.height(12.dp))

            SectionHeader("外观与主题")
            ThemeModeSelector(
                selectedMode = themeMode,
                selectedStyle = themeStyle,
                onSelectMode = onThemeModeSelected,
                onSelectStyle = onThemeStyleSelected
            )

            Spacer(Modifier.height(10.dp))
            FontStudioSidebarCard(
                fontConfig = fontConfig,
                customFontDisplayName = customFontDisplayName,
                onClick = onOpenFontStudio
            )

            Spacer(Modifier.height(12.dp))
            RefreshRateBadge(
                currentHz = currentRefreshRateHz,
                maxHz = maxRefreshRateHz
            )
            Spacer(Modifier.height(10.dp))
            SectionHeader("音视频打开方式")
            MediaOpenBehaviorSelector(
                selected = mediaOpenBehavior,
                onSelect = onMediaOpenBehaviorSelected
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (latestUpdateTag != null) palette.success.copy(alpha = 0.12f)
                        else palette.surfaceSubtle.copy(alpha = 0.65f)
                    )
                    .clickable(onClick = onOpenAppUpdates)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = if (latestUpdateTag != null) palette.success else palette.accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "检查更新 · 版本列表",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (latestUpdateTag != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.success)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "新 $latestUpdateTag",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                } else {
                    Text(
                        text = "GitHub",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceSubtle.copy(alpha = 0.65f))
                    .clickable(onClick = onOpenChangelog)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Folio v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "更新日志",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent
                )
            }
            Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun MediaOpenBehaviorSelector(
    selected: MediaOpenBehavior,
    onSelect: (MediaOpenBehavior) -> Unit
) {
    val palette = FolioThemeTokens.palette
    val options = listOf(
        MediaOpenBehavior.ASK to "每次询问",
        MediaOpenBehavior.BUILT_IN to "内置播放",
        MediaOpenBehavior.EXTERNAL to "其他应用"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(palette.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (mode, title) ->
            val isSelected = mode == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) palette.surfaceElevated else Color.Transparent)
                    .clickable { onSelect(mode) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) palette.textPrimary else palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    val palette = FolioThemeTokens.palette
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = palette.textMuted,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun VolumeCardRow(
    volume: StorageVolumeInfo,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.accentSoft.copy(alpha = 0.55f) else palette.surfaceSubtle.copy(alpha = 0.65f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (volume.isPrimary) Icons.Rounded.Smartphone else Icons.Rounded.SdStorage,
                contentDescription = null,
                tint = if (selected) palette.accent else palette.textPrimary,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = volume.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (selected) palette.accent else palette.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (volume.totalBytes > 0L) {
                Text(
                    text = "剩 ${FileFormatters.formatSize(volume.freeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
        }
        if (volume.totalBytes > 0L) {
            Spacer(Modifier.height(7.dp))
            LinearProgressIndicator(
                progress = { volume.usedFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = if (volume.usedFraction > 0.9f) palette.danger else palette.accent,
                trackColor = palette.hairline
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${FileFormatters.formatSize(volume.usedBytes)} / ${FileFormatters.formatSize(volume.totalBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
        }
    }
}

@Composable
private fun DrawerNavItem(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    selected: Boolean,
    badge: String? = null,
    badgeColor: Color = iconTint,
    trailingAction: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) palette.accentSoft.copy(alpha = 0.65f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) palette.accent else iconTint,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(11.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) palette.accent else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor
                )
            }
        }
        if (trailingAction != null) {
            Spacer(Modifier.width(6.dp))
            trailingAction()
        }
    }
}

@Composable
private fun ThemeModeSelector(
    selectedMode: AppThemeMode,
    selectedStyle: AppThemeStyle,
    onSelectMode: (AppThemeMode) -> Unit,
    onSelectStyle: (AppThemeStyle) -> Unit
) {
    val palette = FolioThemeTokens.palette
    val brightnessOptions = listOf(
        AppThemeMode.SYSTEM to "自动",
        AppThemeMode.LIGHT to "浅色",
        AppThemeMode.DARK to "深色",
        AppThemeMode.OLED_BLACK to "纯黑"
    )
    data class StyleOption(
        val style: AppThemeStyle,
        val label: String,
        val dotColor: Color
    )
    val styleOptions = listOf(
        StyleOption(AppThemeStyle.DEFAULT, "默认", Color(0xFF2563EB)),
        StyleOption(AppThemeStyle.CHRISTMAS, "圣诞", Color(0xFFC41E3A)),
        StyleOption(AppThemeStyle.SPRING, "春季", Color(0xFFDB4B7E)),
        StyleOption(AppThemeStyle.SUMMER, "夏季", Color(0xFF0284C7)),
        StyleOption(AppThemeStyle.AUTUMN, "秋季", Color(0xFFC2410C)),
        StyleOption(AppThemeStyle.WINTER, "冬季", Color(0xFF38BDF8))
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Orthogonal Brightness Mode (works with ALL seasonal styles!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .background(palette.surfaceSubtle)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            brightnessOptions.forEach { (mode, title) ->
                val isSelected = mode == selectedMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) palette.surfaceElevated else Color.Transparent)
                        .clickable { onSelectMode(mode) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) palette.accent else palette.textSecondary
                    )
                }
            }
        }

        // Festive & Four Seasons Style Grid (2 rows x 3 cols with bespoke vector mini-icons)
        val rows = listOf(styleOptions.take(3), styleOptions.drop(3))
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowItems.forEach { opt ->
                    val isSelected = opt.style == selectedStyle
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) palette.accentSoft else palette.surfaceSubtle.copy(alpha = 0.72f))
                            .border(
                                width = if (isSelected) 1.2.dp else 0.5.dp,
                                color = if (isSelected) palette.accent else palette.hairline,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectStyle(opt.style) }
                            .padding(horizontal = 7.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (opt.style == AppThemeStyle.DEFAULT) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(opt.dotColor)
                            )
                        } else {
                            ThemeStyleBadgeIcon(style = opt.style, size = 16.dp)
                        }
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = opt.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) palette.accent else palette.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FontStudioSidebarCard(
    fontConfig: AppFontConfig,
    customFontDisplayName: String?,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val activeLabel = when {
        fontConfig.preset == AppFontPreset.CUSTOM && !customFontDisplayName.isNullOrBlank() -> customFontDisplayName
        else -> fontConfig.preset.label
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(palette.surfaceSubtle.copy(alpha = 0.78f))
            .border(0.6.dp, palette.hairline, RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.accentSoft)
                .border(0.6.dp, palette.accent.copy(alpha = 0.28f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Aa",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.accent
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "字体与排版",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            Text(
                text = "$activeLabel · ${fontConfig.fontScale.label}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(palette.accentSoft)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = "${(fontConfig.fontScale.scale * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.accent
            )
        }
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = palette.textMuted,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun RefreshRateBadge(
    currentHz: Int,
    maxHz: Int
) {
    val palette = FolioThemeTokens.palette
    val isHighActive = currentHz >= 90
    val isSystemCapped = maxHz >= 90 && currentHz < 90
    val pillColor = when {
        isHighActive -> palette.success
        isSystemCapped -> palette.warning
        else -> palette.textMuted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.surfaceSubtle.copy(alpha = 0.65f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "当前帧率",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(pillColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (maxHz > currentHz) "${currentHz}Hz / 最高 ${maxHz}Hz" else "${currentHz}Hz",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = pillColor
                )
            }
        }
        if (isSystemCapped) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "系统当前将本应用限制在 ${currentHz}Hz，可在系统「显示和亮度 → 屏幕刷新率」中设为高刷或为 Folio 单独开启。",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
        }
    }
}
