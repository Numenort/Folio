package com.folio.files

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.ValueCallback
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.folio.files.engine.TrashedItem
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.FileNode
import com.folio.files.model.SearchScopeMode
import com.folio.files.model.TransferOpType
import com.folio.files.ui.components.AnalyticsSubTab
import com.folio.files.ui.components.AnalyticsTabStrip
import com.folio.files.ui.components.AppSafPickerSheet
import com.folio.files.ui.components.AppUpdateOverlay
import com.folio.files.ui.components.ArchivePasswordDialog
import com.folio.files.ui.components.BatchRenameSheet
import com.folio.files.ui.components.ChangelogDialog
import com.folio.files.ui.components.ClipboardFloatingPill
import com.folio.files.ui.components.CompressZipOptionsDialog
import com.folio.files.ui.components.ContentSearchResultsView
import com.folio.files.ui.components.CreateActionFab
import com.folio.files.ui.components.CreateNewMenuSheet
import com.folio.files.ui.components.DeleteConfirmDialog
import com.folio.files.ui.components.DuplicateFilesView
import com.folio.files.ui.components.FileInspectorSheet
import com.folio.files.ui.components.FileListContent
import com.folio.files.ui.components.FolderDiffOverlay
import com.folio.files.ui.components.FontStudioBottomSheet
import com.folio.files.ui.components.ImageCompressSheet
import com.folio.files.ui.components.ImagesToPdfSheet
import com.folio.files.ui.components.ItemContextMenuSheet
import com.folio.files.ui.components.LanTransferOverlay
import com.folio.files.ui.components.LargeFilesView
import com.folio.files.ui.components.MediaOpenChoiceDialog
import com.folio.files.ui.components.PathJumpDialog
import com.folio.files.ui.components.PermanentTabletSidebar
import com.folio.files.ui.components.PhotoExifBottomSheet
import com.folio.files.ui.components.QrScannerOverlay
import com.folio.files.ui.components.QuickLookOverlay
import com.folio.files.ui.components.RecentsFilesView
import com.folio.files.ui.components.RemoteWebTabHostLayer
import com.folio.files.ui.components.SelectionActionDock
import com.folio.files.ui.components.SidebarDrawer
import com.folio.files.ui.components.SortAndViewBottomSheet
import com.folio.files.ui.components.SplitPaneSide
import com.folio.files.ui.components.SplitPaneView
import com.folio.files.ui.components.StorageDonutView
import com.folio.files.ui.components.TabSwitcherOverlay
import com.folio.files.ui.components.TagPickerBottomSheet
import com.folio.files.ui.components.TaggedFilesScreen
import com.folio.files.ui.components.TextDiffOverlay
import com.folio.files.ui.components.TextInputDialog
import com.folio.files.ui.components.TopBrowserBar
import com.folio.files.ui.components.TrashScreen
import com.folio.files.ui.components.VaultScreen
import com.folio.files.ui.components.VideoTrimSheet
import com.folio.files.ui.components.ZipBrowserOverlay
import com.folio.files.ui.components.rememberRemoteWebTabPool
import com.folio.files.vault.VaultEntry
import com.folio.files.ui.theme.FolioAdaptiveMetrics
import com.folio.files.ui.theme.FolioTheme
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics
import com.folio.files.ui.viewmodel.FileBrowserViewModel
import com.folio.files.ui.viewmodel.PreviewModalState
import com.folio.files.util.HighRefreshRateHelper
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: FileBrowserViewModel by viewModels()

    private val legacyPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onResumeRefresh()
    }

    private val safTreeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri: Uri? = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null) {
            viewModel.onSafTreeGranted(uri)
        }
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            viewModel.startScreenMirror(result.resultCode, data)
        }
    }

    private val fontPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importCustomFontUri(uri)
        }
    }

    private var pendingWebFileCallback: ValueCallback<Array<Uri>>? = null
    private val webFileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = pendingWebFileCallback
        pendingWebFileCallback = null
        if (cb == null) return@registerForActivityResult
        if (result.resultCode != RESULT_OK || result.data == null) {
            cb.onReceiveValue(null)
            return@registerForActivityResult
        }
        val data = result.data!!
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) {
            data.data?.let { uris.add(it) }
        }
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    private var currentRefreshRateHz by mutableStateOf(60)
    private var maxRefreshRateHz by mutableStateOf(60)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshDisplayRate()

        (application as FolioApplication).shizukuController.register()
        handleIncomingViewIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            LaunchedEffect(state.isVaultMode) {
                if (state.isVaultMode) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            FolioTheme(
                themeMode = state.themeMode,
                themeStyle = state.themeStyle,
                fontConfig = state.fontConfig
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val adaptive = remember(maxWidth, maxHeight) {
                        FolioAdaptiveMetrics.compute(
                            widthDp = maxWidth.value.toInt(),
                            heightDp = maxHeight.value.toInt()
                        )
                    }
                    CompositionLocalProvider(LocalFolioAdaptiveMetrics provides adaptive) {
                        FolioBrowserScreen(
                            viewModel = viewModel,
                            currentRefreshRateHz = currentRefreshRateHz,
                            maxRefreshRateHz = maxRefreshRateHz,
                            onRequestAllFilesPermission = ::launchAllFilesPermissionSettings,
                            onLaunchSafTreePicker = ::launchSafTreePicker,
                            onLaunchScreenCapture = ::launchScreenCapturePrompt,
                            onLaunchFontFilePicker = ::launchFontFilePicker,
                            onLaunchWebFileChooser = ::launchWebFileChooser
                        )
                    }
                }
            }
        }
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent?): Boolean {
        val st = viewModel.uiState.value
        val modalBlocking = st.previewState !is PreviewModalState.None ||
            st.showQrScannerOverlay ||
            st.activeTab?.isRemoteWebTab == true ||
            st.appUpdateState.isVisible ||
            st.showLanTransferOverlay ||
            st.textDiffState != null
        if (modalBlocking) return super.onKeyShortcut(keyCode, event)

        return when (keyCode) {
            KeyEvent.KEYCODE_F -> {
                viewModel.setSearchActive(!st.isSearchActive)
                true
            }
            KeyEvent.KEYCODE_T -> {
                viewModel.openNewTab()
                true
            }
            KeyEvent.KEYCODE_W -> {
                if (st.tabs.size > 1) {
                    viewModel.closeTab(st.activeTabId)
                    true
                } else {
                    super.onKeyShortcut(keyCode, event)
                }
            }
            KeyEvent.KEYCODE_D -> {
                viewModel.toggleSplitPaneMode()
                true
            }
            KeyEvent.KEYCODE_R -> {
                viewModel.refreshCurrentDirectory(forceReload = true)
                true
            }
            KeyEvent.KEYCODE_A -> {
                viewModel.selectAll()
                true
            }
            KeyEvent.KEYCODE_C -> {
                if (st.isSelectionMode) {
                    viewModel.copySelected()
                    true
                } else false
            }
            KeyEvent.KEYCODE_X -> {
                if (st.isSelectionMode) {
                    viewModel.cutSelected()
                    true
                } else false
            }
            KeyEvent.KEYCODE_V -> {
                if (st.clipboard != null) {
                    viewModel.pasteIntoCurrentDir()
                    true
                } else false
            }
            else -> super.onKeyShortcut(keyCode, event)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingViewIntent(intent)
    }

    private fun handleIncomingViewIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val mime = (intent.type ?: contentResolver.getType(uri)).orEmpty().lowercase()
        val displayName = resolveDisplayNameFromUri(uri)
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val isVideo = mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "3gp", "ts", "flv")
        val isAudio = mime.startsWith("audio/") || ext in setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma")
        if (isVideo || isAudio) {
            viewModel.openExternalMediaUri(uri, displayName, isVideo)
        }
    }

    private fun resolveDisplayNameFromUri(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "媒体文件" } ?: "媒体文件"
    }

    override fun onResume() {
        super.onResume()
        refreshDisplayRate()
        viewModel.onResumeRefresh()
    }

    override fun onStop() {
        super.onStop()
        // Auto-lock Privacy Vault and wipe in-memory AES key whenever app goes to background
        if (!isChangingConfigurations) {
            viewModel.lockVault()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshDisplayRate()
        }
    }

    private fun refreshDisplayRate() {
        currentRefreshRateHz = HighRefreshRateHelper.enableAdaptiveHighRefreshRate(this)
        maxRefreshRateHz = HighRefreshRateHelper.getMaxSupportedRefreshRateHz(this)
    }

    override fun onDestroy() {
        if (isFinishing) {
            (application as FolioApplication).shizukuController.unregister()
        }
        super.onDestroy()
    }

    private fun launchAllFilesPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            runCatching { startActivity(intent) }.onFailure {
                runCatching { startActivity(fallback) }
            }
        } else {
            legacyPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    private fun launchSafTreePicker(targetPath: String) {
        val intent = viewModel.buildSafIntentForPath(targetPath)
        runCatching { safTreeLauncher.launch(intent) }
    }

    private fun launchScreenCapturePrompt() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        runCatching { screenCaptureLauncher.launch(mpm.createScreenCaptureIntent()) }
    }

    private fun launchFontFilePicker() {
        runCatching {
            fontPickerLauncher.launch(
                arrayOf(
                    "font/ttf",
                    "font/otf",
                    "font/collection",
                    "application/x-font-ttf",
                    "application/x-font-otf",
                    "application/octet-stream",
                    "*/*"
                )
            )
        }
    }

    private fun launchWebFileChooser(intent: Intent, callback: ValueCallback<Array<Uri>>) {
        pendingWebFileCallback?.onReceiveValue(null)
        pendingWebFileCallback = callback
        runCatching {
            webFileChooserLauncher.launch(intent)
        }.onFailure {
            pendingWebFileCallback = null
            callback.onReceiveValue(null)
        }
    }
}

@Composable
private fun FolioBrowserScreen(
    viewModel: FileBrowserViewModel,
    currentRefreshRateHz: Int,
    maxRefreshRateHz: Int,
    onRequestAllFilesPermission: () -> Unit,
    onLaunchSafTreePicker: (String) -> Unit,
    onLaunchScreenCapture: () -> Unit,
    onLaunchFontFilePicker: () -> Unit,
    onLaunchWebFileChooser: (Intent, ValueCallback<Array<Uri>>) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val adaptive = LocalFolioAdaptiveMetrics.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var permanentSidebarExpanded by remember { mutableStateOf(true) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    val remoteTabs = remember(state.tabs) { state.tabs.filter { it.isRemoteWebTab } }
    val activeRemoteTab = state.activeTab?.takeIf {
        it.isRemoteWebTab &&
            !state.isUsageChartMode &&
            !state.isRecentsMode &&
            !state.isTrashMode &&
            !state.isVaultMode &&
            !state.isSplitPaneMode &&
            state.activeTagView == null
    }
    val isImmersiveRemote = activeRemoteTab != null && state.isRemoteFullscreen
    val remoteWebPool = rememberRemoteWebTabPool(
        onLaunchFileChooser = onLaunchWebFileChooser,
        onScreenModalChanged = viewModel::setRemoteTabScreenActive,
        onFullscreenChanged = viewModel::setRemoteFullscreen,
        onDownloadSaved = viewModel::onRemoteDownloadSaved,
        onToast = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
    )

    var showSortSheet by remember { mutableStateOf(false) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showPathJumpDialog by remember { mutableStateOf(false) }
    var showAppSafPicker by remember { mutableStateOf(false) }
    var contextMenuNode by remember { mutableStateOf<FileNode?>(null) }
    var renameTarget by remember { mutableStateOf<FileNode?>(null) }
    var batchRenameTargets by remember { mutableStateOf<List<FileNode>?>(null) }
    var tagTargets by remember { mutableStateOf<List<FileNode>?>(null) }
    var deleteTargets by remember { mutableStateOf<List<FileNode>?>(null) }
    var trashPermanentTargets by remember { mutableStateOf<List<TrashedItem>?>(null) }
    var vaultDeleteTargets by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var compressTargets by remember { mutableStateOf<List<FileNode>?>(null) }
    var imageCompressTargets by remember { mutableStateOf<List<FileNode>?>(null) }
    var pdfImageTargets by remember { mutableStateOf<List<FileNode>?>(null) }
    var videoTrimTarget by remember { mutableStateOf<FileNode?>(null) }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Restore scroll index cleanly when switching folders or tabs (skip when auto-locating a specific item)
    LaunchedEffect(state.currentPath, state.activeTabId) {
        if (state.pendingScrollToPath == null) {
            val savedIndex = state.activeTab?.scrollIndexByPath?.get(state.currentPath) ?: 0
            listState.scrollToItem(savedIndex.coerceAtLeast(0))
            gridState.scrollToItem(savedIndex.coerceAtLeast(0))
        }
    }

    // Auto-scroll right to the located file when opening its containing folder from search/insights
    LaunchedEffect(state.currentPath, state.items, state.isLoading, state.pendingScrollToPath) {
        val pending = state.pendingScrollToPath ?: return@LaunchedEffect
        if (state.isLoading) return@LaunchedEffect
        val expectedParent = com.folio.files.engine.PathRouter.normalize(pending.substringBeforeLast('/', ""))
        val normCurrent = com.folio.files.engine.PathRouter.normalize(state.currentPath)
        if (expectedParent.isNotEmpty() && normCurrent != expectedParent) return@LaunchedEffect

        val idx = state.items.indexOfFirst {
            com.folio.files.engine.PathRouter.normalize(it.path) == pending
        }
        if (idx >= 0) {
            val targetIdx = (idx - 2).coerceAtLeast(0)
            listState.animateScrollToItem(targetIdx)
            gridState.animateScrollToItem(targetIdx)
            viewModel.consumePendingScrollToPath()
        } else if (state.items.isNotEmpty()) {
            // Confirm items belong to the new directory before giving up (avoids race before load starts)
            val firstParent = com.folio.files.engine.PathRouter.normalize(state.items.first().parentPath)
            if (firstParent == normCurrent) {
                viewModel.consumePendingScrollToPath()
            }
        }
    }

    val canHandleBack = drawerState.isOpen ||
        state.showQrScannerOverlay ||
        state.appUpdateState.isVisible ||
        state.previewState !is PreviewModalState.None ||
        state.isTabSwitcherVisible ||
        state.textDiffState != null ||
        state.folderDiffState != null ||
        state.showLanTransferOverlay ||
        state.zipBrowserState != null ||
        state.inspectorState != null ||
        activeRemoteTab != null ||
        state.isSelectionMode ||
        state.isSearchActive ||
        state.activeTagView != null ||
        state.isSplitPaneMode ||
        state.isVaultMode ||
        state.isTrashMode ||
        state.isRecentsMode ||
        state.isUsageChartMode ||
        (state.activeTab?.backStack?.isNotEmpty() == true) ||
        state.breadcrumbs.size > 1

    BackHandler(enabled = canHandleBack) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            state.showQrScannerOverlay -> viewModel.closeQrScanner()
            state.appUpdateState.isVisible ||
                state.previewState !is PreviewModalState.None ||
                state.isTabSwitcherVisible ||
                state.textDiffState != null ||
                state.folderDiffState != null ||
                state.showLanTransferOverlay ||
                state.zipBrowserState != null ||
                state.inspectorState != null -> viewModel.handleBackPress()
            activeRemoteTab != null -> remoteWebPool.handleBack(activeRemoteTab.id) {
                viewModel.switchToLocalHomeTab()
            }
            else -> viewModel.handleBackPress()
        }
    }

    val onSidebarNavigate: (String) -> Unit = { target ->
        if (state.isSplitPaneMode && state.activeSplitPane == SplitPaneSide.BOTTOM) {
            viewModel.navigateSecondaryPane(target)
        } else {
            viewModel.saveScrollIndex(state.currentPath, listState.firstVisibleItemIndex)
            viewModel.navigateTo(target)
        }
        if (!adaptive.usePermanentSidebar) scope.launch { drawerState.close() }
    }
    val closeDrawerIfModal: () -> Unit = {
        if (!adaptive.usePermanentSidebar) scope.launch { drawerState.close() }
    }

    val mainScaffold: @Composable () -> Unit = {
        Scaffold(
            topBar = {
                if (!isImmersiveRemote) {
                TopBrowserBar(
                    breadcrumbs = state.breadcrumbs,
                    tabs = state.tabs,
                    activeTabId = state.activeTabId,
                    isSearchActive = state.isSearchActive,
                    searchQuery = state.searchQuery,
                    searchScopeMode = state.searchScopeMode,
                    searchFilter = state.searchFilter,
                    contentSearchCaseSensitive = state.contentSearchState.caseSensitive,
                    contentSearchRegex = state.contentSearchState.useRegex,
                    isSearchingDeep = state.isSearchingDeep,
                    searchLocationLabel = state.breadcrumbs.lastOrNull()?.label ?: "当前目录",
                    canIncludeRestrictedInSearch = state.canIncludeRestrictedInSearch,
                    searchIncludeRestricted = state.searchIncludeRestricted,
                    searchElapsedMs = state.searchElapsedMs,
                    searchResultTruncated = state.searchResultTruncated,
                    itemCount = when {
                        state.isVaultMode -> state.vaultState.entries.size
                        state.isTrashMode -> state.trashedItems.size
                        state.isRecentsMode -> state.recentFiles.size
                        state.activeTagView != null -> state.taggedFiles.size
                        else -> state.items.size
                    },
                    transferTask = state.transferTask,
                    showTabStrip = state.isTabSwitcherVisible,
                    isUsageChartMode = state.isUsageChartMode,
                    isRecentsMode = state.isRecentsMode,
                    isTrashMode = state.isTrashMode,
                    isVaultMode = state.isVaultMode,
                    isSplitPaneMode = state.isSplitPaneMode,
                    activeTagTitle = state.activeTagView?.label,
                    isLanServerRunning = state.lanServerState.isRunning,
                    hasAppUpdate = state.appUpdateState.hasUpdateBadge,
                    isPermanentSidebarShown = adaptive.usePermanentSidebar && permanentSidebarExpanded,
                    activeRemoteTab = activeRemoteTab,
                    hasAnyRemoteTab = remoteTabs.isNotEmpty(),
                    onOpenDrawer = {
                        if (adaptive.usePermanentSidebar) {
                            permanentSidebarExpanded = !permanentSidebarExpanded
                        } else {
                            scope.launch { drawerState.open() }
                        }
                    },
                        onOpenLanTransfer = { viewModel.setLanTransferVisible(true) },
                        onOpenQrScanner = viewModel::openQrScanner,
                        onSwitchToLocalHome = viewModel::switchToLocalHomeTab,
                        onReloadRemoteTab = { activeRemoteTab?.let { remoteWebPool.reload(it.id) } },
                        onCloseRemoteTab = { activeRemoteTab?.let { viewModel.closeTab(it.id) } },
                        onToggleSplitPane = viewModel::toggleSplitPaneMode,
                        onBreadcrumbClick = { path ->
                            viewModel.saveScrollIndex(state.currentPath, listState.firstVisibleItemIndex)
                            viewModel.navigateTo(path)
                        },
                        onBreadcrumbLongClick = { showPathJumpDialog = true },
                        onToggleSearch = viewModel::setSearchActive,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onSelectSearchScope = viewModel::selectSearchScope,
                        onUpdateSearchFilter = viewModel::updateSearchFilter,
                        onToggleContentCaseSensitive = viewModel::toggleContentCaseSensitive,
                        onToggleContentRegex = viewModel::toggleContentRegex,
                        onToggleSearchIncludeRestricted = viewModel::toggleSearchIncludeRestricted,
                        onOpenSortSheet = { showSortSheet = true },
                        onToggleUsageChart = viewModel::toggleUsageChartMode,
                        onToggleTabStrip = {
                            viewModel.saveScrollIndex(state.currentPath, listState.firstVisibleItemIndex)
                            viewModel.toggleTabSwitcher()
                        },
                        onLongClickTabBadge = {
                            viewModel.saveScrollIndex(state.currentPath, listState.firstVisibleItemIndex)
                            viewModel.openNewTab()
                        },
                        onSwitchTab = { tabId ->
                            viewModel.saveScrollIndex(state.currentPath, listState.firstVisibleItemIndex)
                            viewModel.switchTab(tabId)
                        },
                        onCloseTab = viewModel::closeTab,
                        onAddTab = { viewModel.openNewTab() },
                        onCancelTransfer = viewModel::cancelActiveTransfer
                    )
                }
                },
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(bottom = if (state.isSelectionMode || state.clipboard != null) 88.dp else 16.dp)
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    val bottomSpace = when {
                        state.isSelectionMode -> 136
                        state.clipboard != null -> 96
                        else -> 88
                    }

                    val activeTag = state.activeTagView
                    if (state.isSearchActive && state.searchScopeMode == SearchScopeMode.CONTENT_GREP) {
                        ContentSearchResultsView(
                            state = state.contentSearchState,
                            searchRootPath = state.currentPath,
                            onOpenFile = viewModel::openTextPreview,
                            onLocateFolder = viewModel::locateNodeFolder
                        )
                    } else if (state.isSplitPaneMode) {
                        SplitPaneView(
                            topPath = state.currentPath,
                            topTitle = state.breadcrumbs.lastOrNull()?.label ?: "内部存储",
                            topCanGoUp = state.breadcrumbs.size > 1,
                            topItems = state.items,
                            topSelectedPaths = state.selectedPaths,
                            topLoading = state.isLoading,
                            bottomState = state.secondaryPane,
                            activePane = state.activeSplitPane,
                            tagsByPath = state.tagsByPath,
                            onActivatePane = viewModel::setActiveSplitPane,
                            onTopNavigateUp = { viewModel.navigateUp() },
                            onTopItemClick = { node -> viewModel.onFileClicked(node) },
                            onTopItemLongClick = { node -> viewModel.onItemLongClick(node) },
                            onTopClearSelection = viewModel::clearSelection,
                            onBottomNavigateUp = { viewModel.navigateSecondaryUp() },
                            onBottomItemClick = viewModel::onSecondaryItemClick,
                            onBottomItemLongClick = { node -> viewModel.toggleSecondarySelect(node.path) },
                            onBottomClearSelection = viewModel::clearSecondarySelection,
                            onCopyTopToBottom = { viewModel.transferAcrossSplitPanes(SplitPaneSide.TOP, TransferOpType.COPY) },
                            onMoveTopToBottom = { viewModel.transferAcrossSplitPanes(SplitPaneSide.TOP, TransferOpType.MOVE) },
                            onCopyBottomToTop = { viewModel.transferAcrossSplitPanes(SplitPaneSide.BOTTOM, TransferOpType.COPY) },
                            onMoveBottomToTop = { viewModel.transferAcrossSplitPanes(SplitPaneSide.BOTTOM, TransferOpType.MOVE) },
                            onSwapPanes = viewModel::swapSplitPanes,
                            onSyncBottomToTop = viewModel::syncSecondaryToPrimary,
                            onOpenFolderDiff = { viewModel.openFolderDiff(recursive = false) },
                            onCloseSplitMode = { viewModel.setSplitPaneMode(false) }
                        )
                    } else if (activeTag != null) {
                        TaggedFilesScreen(
                            activeTag = activeTag,
                            tagCounts = state.tagCounts,
                            files = state.taggedFiles,
                            tagsByPath = state.tagsByPath,
                            isLoading = state.isLoadingTaggedFiles,
                            onSelectTag = viewModel::openTagView,
                            onFileClick = { node ->
                                if (node.isDirectory) {
                                    viewModel.closeTagView()
                                    viewModel.navigateTo(node.path)
                                } else {
                                    viewModel.onFileClicked(node, contextList = state.taggedFiles)
                                }
                            },
                            onLocateFolder = viewModel::locateNodeFolder,
                            onRemoveTag = viewModel::removeTagFromNode,
                            onDeleteFile = { node -> deleteTargets = listOf(node) }
                        )
                    } else if (state.isVaultMode) {
                        VaultScreen(
                            state = state.vaultState,
                            onSetupVault = viewModel::setupVault,
                            onUnlockWithPin = viewModel::unlockVaultWithPin,
                            onUnlockWithBiometric = viewModel::unlockVaultWithBiometric,
                            onLockVault = viewModel::lockVault,
                            onToggleBiometric = viewModel::setVaultBiometricEnabled,
                            onChangePin = viewModel::changeVaultPin,
                            onOpenEntry = viewModel::openVaultEntry,
                            onRestoreEntries = viewModel::restoreVaultEntries,
                            onRequestDeleteEntries = { targets -> vaultDeleteTargets = targets }
                        )
                    } else if (state.isTrashMode) {
                        TrashScreen(
                            items = state.trashedItems,
                            isLoading = state.isLoadingTrash,
                            onRefresh = viewModel::loadTrashItems,
                            onRestoreItems = viewModel::restoreTrashItems,
                            onRequestPermanentDelete = { targets -> trashPermanentTargets = targets },
                            onRequestEmptyTrash = { showEmptyTrashConfirm = true }
                        )
                    } else if (state.isRecentsMode) {
                        RecentsFilesView(
                            files = state.recentFiles,
                            isLoading = state.isLoadingRecents,
                            onRefresh = viewModel::loadRecentFiles,
                            onFileClick = { node ->
                                viewModel.onFileClicked(node, contextList = state.recentFiles)
                            },
                            onLocateFolder = viewModel::locateNodeFolder,
                            onDeleteFile = { node -> deleteTargets = listOf(node) }
                        )
                    } else if (state.isUsageChartMode) {
                        Column(Modifier.fillMaxSize()) {
                            AnalyticsTabStrip(
                                selectedTab = state.analyticsSubTab,
                                onSelectTab = viewModel::selectAnalyticsSubTab
                            )
                            Box(Modifier.weight(1f).fillMaxSize()) {
                                when (state.analyticsSubTab) {
                                    AnalyticsSubTab.DONUT -> StorageDonutView(
                                        currentTitle = state.breadcrumbs.lastOrNull()?.label ?: "内部存储",
                                        canNavigateUp = state.breadcrumbs.size > 1,
                                        accessState = state.accessState,
                                        analysis = state.storageAnalysis,
                                        onSliceClick = viewModel::onUsageSliceClick,
                                        onItemClick = viewModel::onUsageItemClick,
                                        onItemLongClick = { node -> contextMenuNode = node },
                                        onNavigateUp = { viewModel.navigateUp() },
                                        onForceRefresh = { viewModel.analyzeCurrentDirectory(forceRefresh = true) },
                                        onCloseChartMode = { viewModel.setUsageChartMode(false) }
                                    )
                                    AnalyticsSubTab.LARGE_FILES -> LargeFilesView(
                                        files = state.largeFiles,
                                        isScanning = state.isScanningLargeFiles,
                                        onRescan = viewModel::scanLargeFiles,
                                        onFileClick = { node ->
                                            viewModel.onFileClicked(node, contextList = state.largeFiles)
                                        },
                                        onLocateFolder = viewModel::locateNodeFolder,
                                        onDeleteFile = { node -> deleteTargets = listOf(node) }
                                    )
                                    AnalyticsSubTab.DUPLICATES -> DuplicateFilesView(
                                        result = state.duplicateScanResult,
                                        isScanning = state.isScanningDuplicates,
                                        onRescan = viewModel::scanDuplicateFiles,
                                        onFileClick = { node ->
                                            val dupList = state.duplicateScanResult.groups.flatMap { it.files }
                                            viewModel.onFileClicked(node, contextList = dupList)
                                        },
                                        onLocateFolder = viewModel::locateNodeFolder,
                                        onDeleteNodes = { targets -> deleteTargets = targets }
                                    )
                                }
                            }
                        }
                    } else {
                        val stableOnItemClick = remember(viewModel, listState) {
                            { node: FileNode -> viewModel.onFileClicked(node, listState.firstVisibleItemIndex) }
                        }
                        val stableOnToggleSelect = remember(viewModel) {
                            { node: FileNode -> viewModel.toggleSelect(node.path) }
                        }
                        val stableOnItemLongClick = remember(viewModel) {
                            { node: FileNode -> viewModel.onItemLongClick(node) }
                        }
                        val stableOnMenuClick = remember {
                            { node: FileNode -> contextMenuNode = node }
                        }
                        val stableOnRefresh = remember(viewModel) {
                            { viewModel.refreshCurrentDirectory(forceReload = true) }
                        }

                        val stableOnLocateFolder = remember(viewModel) {
                            { node: FileNode -> viewModel.locateNodeFolder(node) }
                        }
                        val hasDeepSearchCriteria = state.isSearchActive &&
                            state.isDeepSearch &&
                            (state.searchQuery.isNotBlank() || state.searchFilter.isActive)

                        FileListContent(
                            currentPath = state.currentPath,
                            items = state.items,
                            selectedPaths = state.selectedPaths,
                            tagsByPath = state.tagsByPath,
                            viewDensity = state.viewDensity,
                            isLoading = state.isLoading,
                            isDeepSearch = state.isSearchActive && state.isDeepSearch,
                            showLocateFolderActions = hasDeepSearchCriteria,
                            highlightedPath = state.highlightedPath,
                            accessState = state.accessState,
                            shizukuStatus = state.shizukuStatus,
                            listState = listState,
                            gridState = gridState,
                            bottomPaddingDp = bottomSpace,
                            onRefresh = stableOnRefresh,
                            onItemClick = stableOnItemClick,
                            onItemLongClick = stableOnItemLongClick,
                            onIconClick = stableOnToggleSelect,
                            onItemMenuClick = stableOnMenuClick,
                            onLocateFolder = stableOnLocateFolder,
                            onRequestAllFilesPermission = onRequestAllFilesPermission,
                            onOpenAppSafPicker = { showAppSafPicker = true },
                            onRequestDirectSafGrant = { onLaunchSafTreePicker(state.currentPath) },
                            onRequestShizuku = viewModel::requestShizukuPermission
                        )
                    }

                    if (!state.isSplitPaneMode && activeRemoteTab == null) {
                        val selectedNodes = remember(state.selectedPaths, state.items) {
                            if (state.selectedPaths.isEmpty()) emptyList()
                            else state.items.filter { it.path in state.selectedPaths }
                        }
                        val canImageTools = selectedNodes.isNotEmpty() && selectedNodes.all { it.isImage }
                        val canTextDiff = selectedNodes.size == 2 && selectedNodes.all { it.isTextPreviewable }
                        SelectionActionDock(
                            selectedCount = state.selectedPaths.size,
                            canRenameSingle = state.selectedPaths.size == 1,
                            canImageTools = canImageTools,
                            canTextDiff = canTextDiff,
                            isRangePickMode = state.isRangePickMode,
                            onRangeSelect = viewModel::triggerRangeSelectButton,
                            onInvertSelection = viewModel::invertSelection,
                            onSelectAll = viewModel::selectAll,
                            onClearSelection = viewModel::clearSelection,
                            onCopy = viewModel::copySelected,
                            onCut = viewModel::cutSelected,
                            onCompressZip = { compressTargets = viewModel.getSelectedNodes() },
                            onEditTags = { tagTargets = viewModel.getSelectedNodes() },
                            onRename = { renameTarget = viewModel.getSelectedNodes().firstOrNull() },
                            onBatchRename = { batchRenameTargets = viewModel.getSelectedNodes() },
                            onCompressImages = { imageCompressTargets = viewModel.getSelectedNodes() },
                            onImagesToPdf = { pdfImageTargets = viewModel.getSelectedNodes() },
                            onCompareTextFiles = {
                                val pair = viewModel.getSelectedNodes()
                                if (pair.size == 2) {
                                    viewModel.clearSelection()
                                    viewModel.openTextDiff(pair[0], pair[1])
                                }
                            },
                            onDelete = { deleteTargets = viewModel.getSelectedNodes() },
                            onShare = viewModel::shareSelected,
                            onInspect = { viewModel.getSelectedNodes().firstOrNull()?.let(viewModel::openInspector) },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    ClipboardFloatingPill(
                        clipboard = state.clipboard,
                        visible = activeRemoteTab == null &&
                            !state.isSelectionMode &&
                            !state.isUsageChartMode &&
                            !state.isRecentsMode &&
                            !state.isTrashMode &&
                            !state.isVaultMode &&
                            !state.isSplitPaneMode &&
                            state.activeTagView == null &&
                            state.accessState == DirectoryAccessState.ACCESSIBLE,
                        onPaste = viewModel::pasteIntoCurrentDir,
                        onClear = viewModel::clearClipboard,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    CreateActionFab(
                        visible = activeRemoteTab == null &&
                            !state.isSelectionMode &&
                            !state.isUsageChartMode &&
                            !state.isRecentsMode &&
                            !state.isTrashMode &&
                            !state.isVaultMode &&
                            !state.isSplitPaneMode &&
                            state.activeTagView == null &&
                            !(state.isSearchActive && state.searchScopeMode == SearchScopeMode.CONTENT_GREP) &&
                            state.clipboard == null &&
                            state.accessState == DirectoryAccessState.ACCESSIBLE,
                        onClick = { showCreateMenu = true },
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )

                    // Always-mounted keep-alive WebView pool for scanned remote LAN tabs.
                    // Stays View.GONE when viewing local tabs, keeping live screen control & transfers alive!
                    if (remoteTabs.isNotEmpty()) {
                        RemoteWebTabHostLayer(
                            pool = remoteWebPool,
                            remoteTabs = remoteTabs,
                            activeRemoteTab = activeRemoteTab,
                            onRescanQr = viewModel::openQrScanner,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Minimal translucent floating pill in immersive fullscreen mode:
                    // guarantees 1-tap Exit Fullscreen, Tab Switching, and Jump to Home even at 100% fullscreen!
                    if (isImmersiveRemote) {
                        val fsTabId = activeRemoteTab.id
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 8.dp, end = 10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xD90F172A))
                                .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { remoteWebPool.exitFullscreen(fsTabId) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FullscreenExit,
                                    contentDescription = "退出全屏",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("退出全屏", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFF10B981).copy(alpha = 0.24f))
                                    .clickable { viewModel.toggleTabSwitcher() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "页签 ${state.tabs.size}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF34D399)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { viewModel.switchToLocalHomeTab() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = "切回主页",
                                    tint = Color(0xFF93C5FD),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

    val activeCustomFontName = remember(state.fontConfig.customFontPath, state.installedCustomFonts) {
        state.installedCustomFonts
            .firstOrNull { it.filePath == state.fontConfig.customFontPath }
            ?.displayName
    }

    Box(Modifier.fillMaxSize()) {
        if (adaptive.usePermanentSidebar) {
            Row(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = permanentSidebarExpanded && !isImmersiveRemote,
                    enter = fadeIn() + expandHorizontally(),
                    exit = fadeOut() + shrinkHorizontally()
                ) {
                    PermanentTabletSidebar(
                        currentPath = state.currentPath,
                        volumes = state.volumes,
                        builtInShortcuts = state.builtInShortcuts,
                        customFavorites = state.customFavorites,
                        shizukuStatus = state.shizukuStatus,
                        themeMode = state.themeMode,
                        themeStyle = state.themeStyle,
                        fontConfig = state.fontConfig,
                        customFontDisplayName = activeCustomFontName,
                        mediaOpenBehavior = state.mediaOpenBehavior,
                        isUsageChartMode = state.isUsageChartMode,
                        isRecentsMode = state.isRecentsMode,
                        isTrashMode = state.isTrashMode,
                        isVaultMode = state.isVaultMode,
                        vaultState = state.vaultState,
                        isSplitPaneMode = state.isSplitPaneMode,
                        activeTagView = state.activeTagView,
                        tagCounts = state.tagCounts,
                        trashSummary = state.trashSummary,
                        isLanServerRunning = state.lanServerState.isRunning,
                        currentRefreshRateHz = currentRefreshRateHz,
                        maxRefreshRateHz = maxRefreshRateHz,
                        onNavigate = onSidebarNavigate,
                        onOpenRecents = { viewModel.setRecentsMode(true) },
                        onOpenTrash = { viewModel.setTrashMode(true) },
                        onOpenVault = { viewModel.setVaultMode(true) },
                        onOpenLanTransfer = { viewModel.setLanTransferVisible(true) },
                        onOpenQrScanner = viewModel::openQrScanner,
                        onToggleSplitPane = viewModel::toggleSplitPaneMode,
                        onOpenTag = viewModel::openTagView,
                        onOpenStorageAnalyzer = viewModel::openUsageChartAt,
                        onRemoveCustomFavorite = { path -> viewModel.togglePinFavorite(path) },
                        onThemeModeSelected = viewModel::setThemeMode,
                        onThemeStyleSelected = viewModel::setThemeStyle,
                        onOpenFontStudio = viewModel::openFontStudio,
                        onMediaOpenBehaviorSelected = viewModel::setMediaOpenBehavior,
                        latestUpdateTag = state.appUpdateState.latestAvailableRelease?.tagName,
                        onOpenAppUpdates = viewModel::openAppUpdateOverlay,
                        onOpenChangelog = viewModel::openChangelogHistory
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    mainScaffold()
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                // Keep left-edge swipe disabled while controlling a remote screen so swipes don't open
                // the drawer accidentally, BUT re-enable once the drawer is open so tapping the right-side
                // dimmed scrim or swiping left always closes the drawer!
                gesturesEnabled = drawerState.isOpen ||
                    drawerState.targetValue == DrawerValue.Open || (
                    !state.showQrScannerOverlay &&
                        activeRemoteTab == null &&
                        !state.appUpdateState.isVisible &&
                        state.previewState is PreviewModalState.None &&
                        !state.isTabSwitcherVisible &&
                        state.zipBrowserState == null &&
                        !state.showLanTransferOverlay
                    ),
                drawerContent = {
                    SidebarDrawer(
                        currentPath = state.currentPath,
                        volumes = state.volumes,
                        builtInShortcuts = state.builtInShortcuts,
                        customFavorites = state.customFavorites,
                        shizukuStatus = state.shizukuStatus,
                        themeMode = state.themeMode,
                        themeStyle = state.themeStyle,
                        fontConfig = state.fontConfig,
                        customFontDisplayName = activeCustomFontName,
                        mediaOpenBehavior = state.mediaOpenBehavior,
                        isUsageChartMode = state.isUsageChartMode,
                        isRecentsMode = state.isRecentsMode,
                        isTrashMode = state.isTrashMode,
                        isVaultMode = state.isVaultMode,
                        vaultState = state.vaultState,
                        isSplitPaneMode = state.isSplitPaneMode,
                        activeTagView = state.activeTagView,
                        tagCounts = state.tagCounts,
                        trashSummary = state.trashSummary,
                        isLanServerRunning = state.lanServerState.isRunning,
                        currentRefreshRateHz = currentRefreshRateHz,
                        maxRefreshRateHz = maxRefreshRateHz,
                        onNavigate = onSidebarNavigate,
                        onOpenRecents = {
                            viewModel.setRecentsMode(true)
                            closeDrawerIfModal()
                        },
                        onOpenTrash = {
                            viewModel.setTrashMode(true)
                            closeDrawerIfModal()
                        },
                        onOpenVault = {
                            viewModel.setVaultMode(true)
                            closeDrawerIfModal()
                        },
                        onOpenLanTransfer = {
                            viewModel.setLanTransferVisible(true)
                            closeDrawerIfModal()
                        },
                        onOpenQrScanner = {
                            viewModel.openQrScanner()
                            closeDrawerIfModal()
                        },
                        onToggleSplitPane = {
                            viewModel.toggleSplitPaneMode()
                            closeDrawerIfModal()
                        },
                        onOpenTag = { tag ->
                            viewModel.openTagView(tag)
                            closeDrawerIfModal()
                        },
                        onOpenStorageAnalyzer = { rootPath ->
                            viewModel.openUsageChartAt(rootPath)
                            closeDrawerIfModal()
                        },
                        onRemoveCustomFavorite = { path -> viewModel.togglePinFavorite(path) },
                        onThemeModeSelected = viewModel::setThemeMode,
                        onThemeStyleSelected = viewModel::setThemeStyle,
                        onOpenFontStudio = {
                            viewModel.openFontStudio()
                            closeDrawerIfModal()
                        },
                        onMediaOpenBehaviorSelected = viewModel::setMediaOpenBehavior,
                        latestUpdateTag = state.appUpdateState.latestAvailableRelease?.tagName,
                        onOpenAppUpdates = {
                            viewModel.openAppUpdateOverlay()
                            closeDrawerIfModal()
                        },
                        onOpenChangelog = {
                            viewModel.openChangelogHistory()
                            closeDrawerIfModal()
                        }
                    )
                }
            ) {
                mainScaffold()
            }
        }

            // LAN Web Transfer (Android <-> Mac / Windows) Control Panel
            val primaryRootPath = state.volumes.firstOrNull { it.isPrimary }?.rootPath ?: "/storage/emulated/0"
            LanTransferOverlay(
                visible = state.showLanTransferOverlay,
                serverState = state.lanServerState,
                screenMirrorStats = state.screenMirrorStats,
                remoteControlEnabled = state.remoteControlEnabled,
                remoteControlBackend = state.remoteControlBackend,
                shizukuStatus = state.shizukuStatus,
                currentFolderPath = state.currentPath,
                currentFolderLabel = state.breadcrumbs.lastOrNull()?.label ?: "当前目录",
                primaryRootPath = primaryRootPath,
                canShareCurrentFolder = !state.isCurrentPathRestricted &&
                    state.accessState == DirectoryAccessState.ACCESSIBLE,
                onClose = { viewModel.setLanTransferVisible(false) },
                onStartServer = viewModel::startLanTransfer,
                onStopServer = viewModel::stopLanTransfer,
                onRefreshIp = viewModel::refreshLanAddresses,
                onSwitchScope = viewModel::switchLanScope,
                onTogglePin = viewModel::setLanPinEnabled,
                onRegeneratePin = viewModel::regenerateLanPin,
                onRegenerateQr = viewModel::regenerateLanQrToken,
                onToggleReadOnly = viewModel::setLanReadOnly,
                onToggleWebDav = viewModel::setLanWebDavEnabled,
                onSelectIdleTimeout = viewModel::setLanIdleTimeoutMinutes,
                onKickClient = viewModel::kickLanClient,
                onSendClipboard = viewModel::setLanClipboard,
                onRequestStartScreenMirror = onLaunchScreenCapture,
                onStopScreenMirror = viewModel::stopScreenMirror,
                onUpdateScreenMirrorConfig = viewModel::updateScreenMirrorConfig,
                onToggleRemoteControl = viewModel::setLanRemoteControlEnabled,
                onOpenAccessibilitySettings = viewModel::openRemoteAccessibilitySettings,
                onOpenAppDetailsSettings = viewModel::openAppDetailsSettings,
                onRequestShizuku = viewModel::requestShizukuPermission,
                onOpenQrScanner = viewModel::openQrScanner,
                onCopiedToast = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
            )

            // Browser-style Visual Multi-Page Tab Switcher Overlay
            TabSwitcherOverlay(
                visible = state.isTabSwitcherVisible,
                tabs = state.tabs,
                activeTabId = state.activeTabId,
                volumes = state.volumes,
                quickShortcuts = state.builtInShortcuts + state.customFavorites,
                maxTabs = FileBrowserViewModel.MAX_BROWSER_TABS,
                onSwitchTab = { tabId ->
                    viewModel.saveScrollIndex(state.currentPath, listState.firstVisibleItemIndex)
                    viewModel.switchTab(tabId)
                },
                onCloseTab = viewModel::closeTab,
                onCloseOtherTabs = viewModel::closeOtherTabs,
                onDuplicateTab = viewModel::duplicateTab,
                onOpenNewTabAt = { targetPath ->
                    viewModel.saveScrollIndex(state.currentPath, listState.firstVisibleItemIndex)
                    viewModel.openNewTab(targetPath)
                },
                onOpenQrScanner = viewModel::openQrScanner,
                onDismiss = { viewModel.setTabSwitcherVisible(false) }
            )

            // Built-in Camera2 QR Code Scanner for Android-to-Android LAN pairing
            QrScannerOverlay(
                visible = state.showQrScannerOverlay,
                onTargetScanned = viewModel::openRemoteLanTab,
                onDismiss = viewModel::closeQrScanner
            )

            // Dual-Pane Folder Diff & Incremental Sync Overlay
            FolderDiffOverlay(
                state = state.folderDiffState,
                topLabel = state.breadcrumbs.lastOrNull()?.label ?: "上栏",
                bottomLabel = state.secondaryPane.breadcrumbs.lastOrNull()?.label ?: "下栏",
                onClose = viewModel::closeFolderDiff,
                onToggleRecursive = viewModel::toggleFolderDiffRecursive,
                onRefresh = viewModel::refreshFolderDiff,
                onOpenTextDiff = viewModel::openTextDiff,
                onSync = viewModel::executeFolderSync
            )

            // Line-Level Text Diff Overlay (above FolderDiff so clicking "对比" opens smoothly on top)
            TextDiffOverlay(
                state = state.textDiffState,
                onClose = viewModel::closeTextDiff
            )

            // Zero-residue ZIP Archive Browser overlay (under QuickLook so in-ZIP images/text/PDF preview on top)
            ZipBrowserOverlay(
                state = state.zipBrowserState,
                onClose = viewModel::closeZipBrowser,
                onNavigateSubPath = viewModel::navigateZipSubPath,
                onEntryClick = viewModel::onZipEntryClick,
                onToggleSelectEntry = viewModel::toggleZipEntrySelection,
                onExtractAll = { viewModel.extractActiveZip(onlySelected = false) },
                onExtractSelected = { viewModel.extractActiveZip(onlySelected = true) }
            )

            // Full-screen Quick Look preview overlay (Swipeable Image Gallery, Native PDF, Editable Text/Code)
            QuickLookOverlay(
                state = state.previewState,
                onClose = viewModel::closePreview,
                onOpenExternally = viewModel::openExternally,
                onShareNode = viewModel::shareNode,
                onInspectExif = viewModel::openPhotoExif,
                onEnsureImageLoaded = viewModel::ensureImageLoaded,
                onLoadMoreText = viewModel::loadMoreTextPreview,
                onSaveText = viewModel::saveTextFile
            )

            // In-App GitHub Release Update Manager Overlay (Release APKs only)
            if (state.appUpdateState.isVisible) {
                AppUpdateOverlay(
                    state = state.appUpdateState,
                    onRefresh = { viewModel.checkAppUpdates(silent = false) },
                    onToggleAutoCheck = viewModel::setAutoCheckUpdates,
                    onSelectRelease = viewModel::toggleSelectUpdateRelease,
                    onDownloadRelease = viewModel::downloadReleaseUpdate,
                    onCancelDownload = viewModel::cancelUpdateDownload,
                    onInstallReadyApk = viewModel::installReadyUpdateApk,
                    onSaveReadyApkToDownloads = viewModel::saveReadyUpdateApkToDownloads,
                    onOpenInstallPermissionSettings = viewModel::openInstallPermissionSettings,
                    onOpenInBrowser = viewModel::openExternalUrl,
                    onDismiss = viewModel::closeAppUpdateOverlay
                )
            }
    }

    if (showSortSheet) {
        SortAndViewBottomSheet(
            sortConfig = state.sortConfig,
            viewDensity = state.viewDensity,
            onUpdateSort = viewModel::updateSortConfig,
            onSelectDensity = viewModel::setViewDensity,
            onDismiss = { showSortSheet = false }
        )
    }

    if (showCreateMenu) {
        CreateNewMenuSheet(
            onNewFolder = { showNewFolderDialog = true },
            onNewFile = { showNewFileDialog = true },
            onDismiss = { showCreateMenu = false }
        )
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = "新建文件夹",
            initialValue = "",
            placeholder = "输入文件夹名称",
            confirmLabel = "创建",
            onConfirm = viewModel::createNewFolder,
            onDismiss = { showNewFolderDialog = false }
        )
    }

    if (showNewFileDialog) {
        TextInputDialog(
            title = "新建空白文件",
            initialValue = "",
            placeholder = "例如 notes.txt",
            confirmLabel = "创建",
            onConfirm = viewModel::createNewFile,
            onDismiss = { showNewFileDialog = false }
        )
    }

    if (showPathJumpDialog) {
        PathJumpDialog(
            currentPath = state.currentPath,
            onJump = { path -> viewModel.navigateTo(path) },
            onCopiedToast = { scope.launch { snackbarHostState.showSnackbar("已复制路径") } },
            onDismiss = { showPathJumpDialog = false }
        )
    }

    if (showAppSafPicker) {
        AppSafPickerSheet(
            currentPath = state.currentPath,
            apps = state.installedAppsForSaf,
            isLoading = state.isLoadingInstalledApps,
            onLoadApps = viewModel::loadInstalledAppsForSaf,
            onPickAppPath = { appDirPath -> onLaunchSafTreePicker(appDirPath) },
            onDismiss = { showAppSafPicker = false }
        )
    }

    contextMenuNode?.let { node ->
        val showLocate = state.isSearchActive ||
            com.folio.files.engine.PathRouter.normalize(node.parentPath) !=
            com.folio.files.engine.PathRouter.normalize(state.currentPath)
        ItemContextMenuSheet(
            node = node,
            isPinned = viewModel.isPinnedFavorite(node.path),
            showLocateFolder = showLocate,
            onLocateFolder = { viewModel.locateNodeFolder(node) },
            onOpenInNewTab = { viewModel.openNewTab(node.path) },
            onOpenInBottomSplit = { viewModel.openInBottomSplit(node.path) },
            onOpenExternally = { viewModel.openExternally(node) },
            onBrowseZip = { viewModel.openZipBrowser(node) },
            onExtractZip = { viewModel.extractZipNodeDirect(node) },
            onCompressZip = { compressTargets = listOf(node) },
            onInspectExif = { viewModel.openPhotoExif(node) },
            onCompressImage = { imageCompressTargets = listOf(node) },
            onImageToPdf = { pdfImageTargets = listOf(node) },
            onTrimVideo = { videoTrimTarget = node },
            onExtractVideoAudio = { viewModel.extractAudioFromVideoNode(node) },
            onApplyFontFile = { viewModel.applyFontFileNode(node) },
            onMoveToVault = { viewModel.moveNodesToVault(listOf(node)) },
            onEditTags = { tagTargets = listOf(node) },
            onCopy = {
                viewModel.clearSelection()
                viewModel.toggleSelect(node.path)
                viewModel.copySelected()
            },
            onCut = {
                viewModel.clearSelection()
                viewModel.toggleSelect(node.path)
                viewModel.cutSelected()
            },
            onRename = { renameTarget = node },
            onShare = {
                viewModel.clearSelection()
                viewModel.toggleSelect(node.path)
                viewModel.shareSelected()
            },
            onTogglePin = { viewModel.togglePinFavorite(node.path, node.appLabel ?: node.name) },
            onInspect = { viewModel.openInspector(node) },
            onDelete = { deleteTargets = listOf(node) },
            onDismiss = { contextMenuNode = null }
        )
    }

    renameTarget?.let { node ->
        TextInputDialog(
            title = "重命名",
            initialValue = node.name,
            placeholder = "输入新名称",
            confirmLabel = "重命名",
            selectStemBeforeExtension = !node.isDirectory,
            onConfirm = { newName -> viewModel.renameNode(node, newName) },
            onDismiss = { renameTarget = null }
        )
    }

    batchRenameTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            BatchRenameSheet(
                targets = targets,
                existingSiblingNames = viewModel.getExistingSiblingNames(),
                onConfirm = viewModel::executeBatchRename,
                onDismiss = { batchRenameTargets = null }
            )
        }
    }

    tagTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            TagPickerBottomSheet(
                targets = targets,
                tagsByPath = state.tagsByPath,
                onToggleTag = { color -> viewModel.toggleTagForNodes(targets, color) },
                onClearAllTags = { viewModel.clearTagsForNodes(targets) },
                onDismiss = { tagTargets = null }
            )
        }
    }

    compressTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            val defaultZipName = if (targets.size == 1) {
                val stem = if (targets.first().isDirectory) {
                    targets.first().name
                } else {
                    targets.first().name.substringBeforeLast('.').ifBlank { targets.first().name }
                }
                "$stem.zip"
            } else {
                "Folio_打包_${targets.size}项.zip"
            }
            CompressZipOptionsDialog(
                defaultArchiveName = defaultZipName,
                itemCount = targets.size,
                onConfirm = { archiveName, pwd, encMode ->
                    viewModel.compressNodesToZip(targets, archiveName, password = pwd, encryptionMode = encMode)
                },
                onDismiss = { compressTargets = null }
            )
        }
    }

    state.pendingArchivePasswordPrompt?.let { prompt ->
        ArchivePasswordDialog(
            archiveName = prompt.archiveName,
            errorMessage = prompt.error,
            onConfirm = viewModel::submitArchivePassword,
            onDismiss = viewModel::dismissArchivePasswordPrompt
        )
    }

    imageCompressTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            ImageCompressSheet(
                targets = targets,
                onConfirm = { format, quality, maxEdge ->
                    viewModel.compressImages(targets, format, quality, maxEdge)
                },
                onDismiss = { imageCompressTargets = null }
            )
        }
    }

    pdfImageTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            ImagesToPdfSheet(
                targets = targets,
                onConfirm = { ordered, fileName, fitMode ->
                    viewModel.buildPdfFromImages(ordered, fileName, fitMode)
                },
                onDismiss = { pdfImageTargets = null }
            )
        }
    }

    videoTrimTarget?.let { node ->
        VideoTrimSheet(
            node = node,
            onConfirmTrim = { startMs, endMs, outName ->
                viewModel.trimVideoNode(node, startMs, endMs, outName)
            },
            onDismiss = { videoTrimTarget = null }
        )
    }

    deleteTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            val canTrash = viewModel.canMoveAllToTrash(targets)
            DeleteConfirmDialog(
                count = targets.size,
                firstName = targets.first().name,
                canMoveToTrash = canTrash,
                onMoveToTrash = if (canTrash) {
                    { viewModel.moveNodesToTrash(targets) }
                } else null,
                onConfirmPermanent = { viewModel.deleteNodes(targets) },
                onDismiss = { deleteTargets = null }
            )
        }
    }

    trashPermanentTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            DeleteConfirmDialog(
                count = targets.size,
                firstName = targets.first().originalName,
                canMoveToTrash = false,
                onConfirmPermanent = { viewModel.permanentlyDeleteTrashItems(targets) },
                onDismiss = { trashPermanentTargets = null }
            )
        }
    }

    if (showEmptyTrashConfirm && state.trashedItems.isNotEmpty()) {
        DeleteConfirmDialog(
            count = state.trashedItems.size,
            firstName = state.trashedItems.first().originalName,
            canMoveToTrash = false,
            titleOverride = "清空本地回收站",
            onConfirmPermanent = { viewModel.emptyTrash() },
            onDismiss = { showEmptyTrashConfirm = false }
        )
    }

    vaultDeleteTargets?.let { targets ->
        if (targets.isNotEmpty()) {
            DeleteConfirmDialog(
                count = targets.size,
                firstName = targets.first().originalName,
                canMoveToTrash = false,
                titleOverride = "彻底销毁保险箱加密文件",
                onConfirmPermanent = { viewModel.permanentlyDeleteVaultEntries(targets) },
                onDismiss = { vaultDeleteTargets = null }
            )
        }
    }

    state.photoExifState?.let { exifState ->
        PhotoExifBottomSheet(
            state = exifState,
            onExportCleanCopy = viewModel::exportCleanPhotoCopy,
            onStripInPlace = viewModel::stripPhotoExifInPlace,
            onShareCleanCopy = viewModel::shareCleanPhotoCopy,
            onCopiedToast = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
            onDismiss = viewModel::closePhotoExif
        )
    }

    state.pendingMediaChoiceNode?.let { mediaNode ->
        MediaOpenChoiceDialog(
            node = mediaNode,
            onPlayBuiltIn = { remember -> viewModel.chooseBuiltInMediaPlayer(mediaNode, remember) },
            onOpenWithOtherApp = { remember -> viewModel.chooseExternalMediaPlayer(mediaNode, remember) },
            onDismiss = viewModel::dismissMediaOpenChoice
        )
    }

    state.changelogDialogNotes?.let { notes ->
        if (notes.isNotEmpty()) {
            ChangelogDialog(
                highlightedNotes = notes,
                showFullHistoryInitially = state.changelogShowFullHistory,
                onDismiss = viewModel::dismissChangelogDialog
            )
        }
    }

    if (state.showFontStudioSheet) {
        FontStudioBottomSheet(
            fontConfig = state.fontConfig,
            installedCustomFonts = state.installedCustomFonts,
            onSelectPreset = viewModel::setFontPreset,
            onSelectCustomFont = viewModel::selectCustomFont,
            onDeleteCustomFont = viewModel::deleteCustomFont,
            onSelectFontScale = viewModel::setFontScale,
            onImportFontFile = onLaunchFontFilePicker,
            onDismiss = viewModel::closeFontStudio
        )
    }

    state.inspectorState?.let { inspector ->
        FileInspectorSheet(
            state = inspector,
            onComputeChecksums = viewModel::computeInspectorChecksums,
            onCopiedToast = { scope.launch { snackbarHostState.showSnackbar("已复制到剪贴板") } },
            onDismiss = viewModel::closeInspector
        )
    }
}
