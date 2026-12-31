package com.folio.files.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.folio.files.BuildConfig
import com.folio.files.FolioApplication
import com.folio.files.data.AppFontConfig
import com.folio.files.data.AppFontPreset
import com.folio.files.data.AppFontScale
import com.folio.files.data.AppThemeMode
import com.folio.files.data.AppThemeStyle
import com.folio.files.data.CustomFontItem
import com.folio.files.data.CustomFontManager
import com.folio.files.data.FinderTagColor
import com.folio.files.data.FolioChangelog
import com.folio.files.data.FolioReleaseNote
import com.folio.files.data.MediaOpenBehavior
import com.folio.files.engine.ArchivePasswordRequiredException
import com.folio.files.engine.BatchRenamePlanItem
import com.folio.files.engine.BatchRenamer
import com.folio.files.engine.ChecksumResult
import com.folio.files.engine.ContentSearchEngine
import com.folio.files.engine.ContentSearchState
import com.folio.files.engine.DiffSyncEngine
import com.folio.files.engine.DuplicateScanResult
import com.folio.files.engine.FastFileSearchEngine
import com.folio.files.engine.FolderDiffStatus
import com.folio.files.engine.ImageOutputFormat
import com.folio.files.engine.MediaToolkitEngine
import com.folio.files.engine.NaturalSortComparator
import com.folio.files.engine.PathRouter
import com.folio.files.engine.PdfPageFitMode
import com.folio.files.engine.StorageInsightsEngine
import com.folio.files.engine.TrashManager
import com.folio.files.engine.TrashSummary
import com.folio.files.engine.TrashedItem
import com.folio.files.engine.UniversalArchiveEngine
import com.folio.files.engine.ZipArchiveEngine
import com.folio.files.engine.ZipEncryptionMode
import com.folio.files.engine.ZipVirtualItem
import com.folio.files.lan.LanServerState
import com.folio.files.lan.ParsedLanTarget
import com.folio.files.lan.RemoteControlBackend
import com.folio.files.lan.ScreenMirrorStats
import com.folio.files.model.BreadcrumbSegment
import com.folio.files.model.BrowserTab
import com.folio.files.model.ClipboardOperation
import com.folio.files.model.ClipboardState
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.DonutSlice
import com.folio.files.model.FavoriteItem
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.model.FileSearchFilter
import com.folio.files.model.InstalledAppEntry
import com.folio.files.model.SearchScopeMode
import com.folio.files.model.ShizukuStatus
import com.folio.files.model.SortConfig
import com.folio.files.model.StorageAnalysisState
import com.folio.files.model.StorageBackend
import com.folio.files.model.StorageUsageItem
import com.folio.files.model.StorageVolumeInfo
import com.folio.files.model.TabPreviewRow
import com.folio.files.model.TransferOpType
import com.folio.files.model.TransferTask
import com.folio.files.model.ViewDensity
import com.folio.files.ui.components.AnalyticsSubTab
import com.folio.files.ui.components.AppUpdateUiState
import com.folio.files.ui.components.FolderDiffUiState
import com.folio.files.ui.components.FolderSyncDirection
import com.folio.files.ui.components.PhotoExifSheetState
import com.folio.files.ui.components.SecondaryPaneState
import com.folio.files.ui.components.SplitPaneSide
import com.folio.files.ui.components.TextDiffUiState
import com.folio.files.ui.components.ZipBrowserUiState
import com.folio.files.update.ApkInstallerHelper
import com.folio.files.update.GitHubReleaseItem
import com.folio.files.update.GitHubUpdateEngine
import com.folio.files.update.VersionRelation
import java.util.concurrent.atomic.AtomicBoolean
import com.folio.files.util.ExternalFileOpener
import com.folio.files.util.FileFormatters
import com.folio.files.util.PhotoExifHelper
import com.folio.files.util.RangeSelectionHelper
import com.folio.files.vault.VaultEntry
import com.folio.files.vault.VaultUiState
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Immutable
sealed interface PreviewModalState {
    data object None : PreviewModalState
    data class ImageGallery(
        val nodes: List<FileNode>,
        val initialIndex: Int,
        val resolvedFiles: Map<String, File> = emptyMap(),
        val loadingPaths: Set<String> = emptySet(),
        val errors: Map<String, String> = emptyMap()
    ) : PreviewModalState
    data class InMemoryImage(
        val title: String,
        val bytes: ByteArray,
        val sizeBytes: Long,
        val sourceLabel: String = "压缩包内存预览"
    ) : PreviewModalState
    data class Pdf(
        val node: FileNode?,
        val title: String,
        val sizeBytes: Long,
        val resolvedFile: File?,
        val isLoading: Boolean,
        val isEphemeralTemp: Boolean = false,
        val error: String? = null
    ) : PreviewModalState
    data class Media(
        val node: FileNode?,
        val title: String,
        val isVideo: Boolean,
        val sizeBytes: Long,
        val resolvedFile: File? = null,
        val externalUri: Uri? = null,
        val isLoading: Boolean = false,
        val isEphemeralTemp: Boolean = false,
        val error: String? = null
    ) : PreviewModalState
    data class Text(
        val node: FileNode?,
        val title: String,
        val content: String,
        val loadedBytes: Long,
        val totalBytes: Long,
        val hasMore: Boolean,
        val isLoading: Boolean,
        val isEditable: Boolean = false,
        val isSaving: Boolean = false,
        val error: String? = null
    ) : PreviewModalState
}

@Immutable
data class InspectorState(
    val node: FileNode,
    val calculatedSize: Long? = null,
    val isCalculatingSize: Boolean = false,
    val checksums: ChecksumResult? = null,
    val isCalculatingChecksums: Boolean = false
)

@Immutable
data class ArchivePasswordPromptState(
    val archiveName: String,
    val error: String? = null
)

@Immutable
data class FileBrowserUiState(
    val hasAllFilesPermission: Boolean = false,
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val builtInShortcuts: List<FavoriteItem> = emptyList(),
    val customFavorites: List<FavoriteItem> = emptyList(),
    val tabs: List<BrowserTab> = emptyList(),
    val activeTabId: String = "",
    val isTabSwitcherVisible: Boolean = false,
    val currentPath: String = PathRouter.DEFAULT_PRIMARY_ROOT,
    val breadcrumbs: List<BreadcrumbSegment> = emptyList(),
    val items: List<FileNode> = emptyList(),
    val totalItemCount: Int = 0,
    val isLoading: Boolean = false,
    val accessState: DirectoryAccessState = DirectoryAccessState.ACCESSIBLE,
    val activeBackend: StorageBackend = StorageBackend.LOCAL_POSIX,
    val statusNotice: String? = null,
    val sortConfig: SortConfig = SortConfig(),
    val viewDensity: ViewDensity = ViewDensity.COMFORTABLE,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val themeStyle: AppThemeStyle = AppThemeStyle.DEFAULT,
    val fontConfig: AppFontConfig = AppFontConfig(),
    val installedCustomFonts: List<CustomFontItem> = emptyList(),
    val showFontStudioSheet: Boolean = false,
    val selectedPaths: Set<String> = emptySet(),
    val selectionAnchorPath: String? = null,
    val isRangePickMode: Boolean = false,
    val clipboard: ClipboardState? = null,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val searchScopeMode: SearchScopeMode = SearchScopeMode.CURRENT_DIR,
    val searchFilter: FileSearchFilter = FileSearchFilter(),
    val contentSearchState: ContentSearchState = ContentSearchState(),
    val isDeepSearch: Boolean = false,
    val isSearchingDeep: Boolean = false,
    val searchIncludeRestricted: Boolean = false,
    val canIncludeRestrictedInSearch: Boolean = false,
    val searchElapsedMs: Long = 0L,
    val searchScannedDirs: Int = 0,
    val searchResultTruncated: Boolean = false,
    val highlightedPath: String? = null,
    val pendingScrollToPath: String? = null,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_INSTALLED,
    val transferTask: TransferTask? = null,
    val inspectorState: InspectorState? = null,
    val previewState: PreviewModalState = PreviewModalState.None,
    val installedAppsForSaf: List<InstalledAppEntry> = emptyList(),
    val isLoadingInstalledApps: Boolean = false,
    val isUsageChartMode: Boolean = false,
    val analyticsSubTab: AnalyticsSubTab = AnalyticsSubTab.DONUT,
    val storageAnalysis: StorageAnalysisState = StorageAnalysisState(),
    val isRecentsMode: Boolean = false,
    val recentFiles: List<FileNode> = emptyList(),
    val isLoadingRecents: Boolean = false,
    val largeFiles: List<FileNode> = emptyList(),
    val isScanningLargeFiles: Boolean = false,
    val duplicateScanResult: DuplicateScanResult = DuplicateScanResult(),
    val isScanningDuplicates: Boolean = false,
    val zipBrowserState: ZipBrowserUiState? = null,
    val isTrashMode: Boolean = false,
    val trashedItems: List<TrashedItem> = emptyList(),
    val trashSummary: TrashSummary = TrashSummary(),
    val isLoadingTrash: Boolean = false,
    val showLanTransferOverlay: Boolean = false,
    val showQrScannerOverlay: Boolean = false,
    val isRemoteFullscreen: Boolean = false,
    val lanServerState: LanServerState = LanServerState(),
    val screenMirrorStats: ScreenMirrorStats = ScreenMirrorStats(),
    val remoteControlEnabled: Boolean = true,
    val remoteControlBackend: RemoteControlBackend = RemoteControlBackend.NONE,
    val pendingArchivePasswordPrompt: ArchivePasswordPromptState? = null,
    val folderDiffState: FolderDiffUiState? = null,
    val textDiffState: TextDiffUiState? = null,
    val tagsByPath: Map<String, Set<FinderTagColor>> = emptyMap(),
    val tagCounts: Map<FinderTagColor, Int> = emptyMap(),
    val activeTagView: FinderTagColor? = null,
    val taggedFiles: List<FileNode> = emptyList(),
    val isLoadingTaggedFiles: Boolean = false,
    val isSplitPaneMode: Boolean = false,
    val activeSplitPane: SplitPaneSide = SplitPaneSide.TOP,
    val secondaryPane: SecondaryPaneState = SecondaryPaneState(),
    val isVaultMode: Boolean = false,
    val vaultState: VaultUiState = VaultUiState(),
    val photoExifState: PhotoExifSheetState? = null,
    val mediaOpenBehavior: MediaOpenBehavior = MediaOpenBehavior.ASK,
    val pendingMediaChoiceNode: FileNode? = null,
    val changelogDialogNotes: List<FolioReleaseNote>? = null,
    val changelogShowFullHistory: Boolean = false,
    val appUpdateState: AppUpdateUiState = AppUpdateUiState()
) {
    val isSelectionMode: Boolean get() = selectedPaths.isNotEmpty()
    val activeTab: BrowserTab? get() = tabs.firstOrNull { it.id == activeTabId }
    val isCurrentPathRestricted: Boolean
        get() = PathRouter.isRestrictedAndroidPath(currentPath, volumes.map { it.rootPath })
}

class FileBrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FolioApplication
    private val prefs = app.preferences
    private val storageRepo = app.storageRepository
    private val engine = app.fileEngine
    private val storageAnalyzer = app.storageAnalyzer
    private val shizukuController = app.shizukuController
    private val transferManager = app.transferManager
    private val lanController = app.lanTransferController
    private val tagsStore = app.tagsStore
    private val vaultManager = app.vaultManager

    private var pendingVaultImportNodes: List<FileNode> = emptyList()

    private sealed interface PendingPasswordAction {
        data class Browse(val node: FileNode) : PendingPasswordAction
        data class OpenEntry(val item: ZipVirtualItem) : PendingPasswordAction
        data class ExtractActive(val onlySelected: Boolean) : PendingPasswordAction
        data class ExtractDirect(val node: FileNode) : PendingPasswordAction
    }
    private var pendingPasswordAction: PendingPasswordAction? = null

    private val _uiState = MutableStateFlow(FileBrowserUiState())
    val uiState: StateFlow<FileBrowserUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var rawCurrentItems: List<FileNode> = emptyList()
    private var loadJob: Job? = null
    private var secondaryLoadJob: Job? = null
    private var deepSearchJob: Job? = null
    private var contentSearchJob: Job? = null
    private var highlightClearJob: Job? = null
    private var inspectorJob: Job? = null
    private var analysisJob: Job? = null
    private var insightsJob: Job? = null
    private var zipJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private val updateDownloadCancelled = AtomicBoolean(false)

    private val zipEphemeralDir: File
        get() = File(app.cacheDir, "zip_ephemeral")

    init {
        val sortCfg = prefs.loadSortConfig()
        val density = prefs.loadViewDensity()
        val theme = prefs.loadThemeMode()
        val themeStyle = prefs.loadThemeStyle()
        val fontConfig = prefs.loadFontConfig()
        val customFavs = prefs.loadCustomFavorites()
        val mediaBehavior = prefs.loadMediaOpenBehavior()
        val autoCheckUpdates = prefs.loadAutoCheckUpdates()
        val unseenChangelog = FolioChangelog.notesToShowOnLaunch(
            lastSeenVersionCode = prefs.loadLastSeenVersionCode(),
            currentVersionCode = BuildConfig.VERSION_CODE
        ).takeIf { it.isNotEmpty() }
        // Zero main-thread StorageManager IPC or StatFs syscalls during cold start
        val initialVolumes = storageRepo.getCachedOrDefaultVolumes()
        val primaryRoot = initialVolumes.first().rootPath
        val initialTab = BrowserTab(
            id = UUID.randomUUID().toString(),
            currentPath = primaryRoot,
            title = PathRouter.displayNameOf(primaryRoot, initialVolumes)
        )

        _uiState.value = FileBrowserUiState(
            hasAllFilesPermission = checkAllFilesPermission(),
            volumes = initialVolumes,
            builtInShortcuts = storageRepo.getCachedShortcuts(),
            customFavorites = customFavs,
            tabs = listOf(initialTab),
            activeTabId = initialTab.id,
            currentPath = primaryRoot,
            breadcrumbs = PathRouter.buildBreadcrumbs(primaryRoot, initialVolumes),
            sortConfig = sortCfg,
            viewDensity = density,
            themeMode = theme,
            themeStyle = themeStyle,
            fontConfig = fontConfig,
            mediaOpenBehavior = mediaBehavior,
            changelogDialogNotes = unseenChangelog,
            changelogShowFullHistory = false,
            appUpdateState = AppUpdateUiState(autoCheckEnabled = autoCheckUpdates),
            shizukuStatus = shizukuController.status.value
        )

        viewModelScope.launch {
            shizukuController.status.collect { status ->
                val prev = _uiState.value.shizukuStatus
                _uiState.update {
                    it.copy(
                        shizukuStatus = status,
                        remoteControlBackend = lanController.getRemoteControlBackend()
                    )
                }
                if (status == ShizukuStatus.READY && prev != ShizukuStatus.READY) {
                    engine.invalidateCache()
                    storageAnalyzer.invalidate()
                    val curState = _uiState.value
                    val isAndroidDir = PathRouter.isAndroidRoot(
                        curState.currentPath,
                        curState.volumes.map { it.rootPath }
                    )
                    if (curState.isCurrentPathRestricted || isAndroidDir) {
                        refreshCurrentDirectory(forceReload = true)
                    } else if (curState.isUsageChartMode) {
                        analyzeCurrentDirectory(forceRefresh = false)
                    }
                }
            }
        }

        viewModelScope.launch {
            transferManager.activeTask.collect { task ->
                _uiState.update { it.copy(transferTask = task) }
            }
        }

        viewModelScope.launch {
            lanController.state.collect { lanState ->
                _uiState.update { it.copy(lanServerState = lanState) }
            }
        }

        viewModelScope.launch {
            lanController.screenMirrorStats.collect { smStats ->
                _uiState.update { it.copy(screenMirrorStats = smStats) }
            }
        }

        viewModelScope.launch {
            lanController.remoteControlEnabled.collect { rcEnabled ->
                _uiState.update {
                    it.copy(
                        remoteControlEnabled = rcEnabled,
                        remoteControlBackend = lanController.getRemoteControlBackend()
                    )
                }
            }
        }

        viewModelScope.launch {
            tagsStore.tagsByPath.collect { map ->
                val counts = tagsStore.countByColor()
                _uiState.update { it.copy(tagsByPath = map, tagCounts = counts) }
                _uiState.value.activeTagView?.let { activeTag ->
                    loadTaggedFiles(activeTag)
                }
            }
        }

        viewModelScope.launch {
            vaultManager.state.collect { vState ->
                _uiState.update { it.copy(vaultState = vState) }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val fonts = CustomFontManager.listInstalledFonts(app)
            val currentCfg = _uiState.value.fontConfig
            val sanitizedCfg = if (
                currentCfg.preset == AppFontPreset.CUSTOM &&
                fonts.none { it.filePath == currentCfg.customFontPath }
            ) {
                val fallback = currentCfg.copy(preset = AppFontPreset.SYSTEM, customFontPath = null)
                prefs.saveFontConfig(fallback)
                fallback
            } else {
                // Pre-warm Typeface cache off the main thread for instant first paint
                if (currentCfg.preset == AppFontPreset.CUSTOM) {
                    CustomFontManager.loadFontFamily(currentCfg.customFontPath)
                }
                currentCfg
            }
            _uiState.update { it.copy(installedCustomFonts = fonts, fontConfig = sanitizedCfg) }
        }

        viewModelScope.launch {
            lanController.changedDirs.collect { changedDir ->
                engine.invalidateCache(changedDir)
                storageAnalyzer.invalidate(changedDir)
                val cur = _uiState.value
                if (PathRouter.normalize(cur.currentPath) == PathRouter.normalize(changedDir)) {
                    refreshCurrentDirectory(forceReload = true)
                }
                refreshTrashSummary()
            }
        }

        // Load real StorageVolumes & shortcuts off main thread without blocking first frame
        viewModelScope.launch {
            val (vols, shortcuts) = storageRepo.refreshVolumesAndShortcuts()
            _uiState.update { cur ->
                cur.copy(
                    volumes = vols,
                    builtInShortcuts = shortcuts,
                    breadcrumbs = PathRouter.buildBreadcrumbs(cur.currentPath, vols)
                )
            }
            if (_uiState.value.isUsageChartMode) {
                analyzeCurrentDirectory(forceRefresh = false)
            }
        }

        // Defer PackageManager scan until after initial directory frame has rendered
        viewModelScope.launch {
            cleanupZipEphemeralCache()
            withContext(Dispatchers.IO) { ApkInstallerHelper.pruneOldCachedApks(app) }
            delay(450L)
            refreshTrashSummary()
            delay(200L)
            storageRepo.warmUpAppLabels()
            if (autoCheckUpdates) {
                delay(1800L)
                checkAppUpdates(silent = true)
            }
        }

        refreshCurrentDirectory(forceReload = true)
    }

    fun onResumeRefresh() {
        val granted = checkAllFilesPermission()
        val prevGranted = _uiState.value.hasAllFilesPermission
        if (granted != prevGranted) {
            _uiState.update { it.copy(hasAllFilesPermission = granted) }
        }
        shizukuController.refreshStateAndBind()
        _uiState.update { it.copy(remoteControlBackend = lanController.getRemoteControlBackend()) }

        // If user just returned from Android "Install unknown apps" permission screen, auto-continue install!
        val upd = _uiState.value.appUpdateState
        if (upd.needsInstallPermission && upd.readyApkFile?.exists() == true &&
            ApkInstallerHelper.canRequestPackageInstalls(app)
        ) {
            _uiState.update { it.copy(appUpdateState = it.appUpdateState.copy(needsInstallPermission = false)) }
            installReadyUpdateApk()
        }
        viewModelScope.launch {
            val (volumes, shortcuts) = storageRepo.refreshVolumesAndShortcuts()
            _uiState.update {
                it.copy(
                    hasAllFilesPermission = granted,
                    volumes = volumes,
                    builtInShortcuts = shortcuts,
                    breadcrumbs = PathRouter.buildBreadcrumbs(it.currentPath, volumes)
                )
            }
            if (granted && (!prevGranted || _uiState.value.accessState == DirectoryAccessState.NEEDS_STORAGE_PERMISSION)) {
                refreshCurrentDirectory(forceReload = true)
            }
        }
    }

    fun checkAllFilesPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val read = ContextCompat.checkSelfPermission(app, android.Manifest.permission.READ_EXTERNAL_STORAGE)
            val write = ContextCompat.checkSelfPermission(app, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            read == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                write == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    fun navigateTo(
        rawPath: String,
        recordHistory: Boolean = true,
        preserveLocate: Boolean = false
    ) {
        val state = _uiState.value
        val volumes = state.volumes.ifEmpty { storageRepo.getStorageVolumes() }
        val allowedRoots = volumes.map { it.rootPath }
        val target = PathRouter.normalize(rawPath)
        if (!PathRouter.isWithinAllowedScope(target, allowedRoots)) {
            emitToast("已限制在存储目录与 Android/data 范围内")
            return
        }

        val activeTab = state.activeTab ?: return
        // Never overwrite an open remote LAN tab when navigating to a local folder from the sidebar!
        val targetLocalTab = if (activeTab.isRemoteWebTab) {
            state.tabs.firstOrNull { !it.isRemoteWebTab } ?: BrowserTab(
                id = UUID.randomUUID().toString(),
                currentPath = target,
                title = PathRouter.displayNameOf(target, volumes)
            )
        } else {
            activeTab
        }
        val newBackStack = if (recordHistory && !activeTab.isRemoteWebTab && targetLocalTab.currentPath != target) {
            (targetLocalTab.backStack + targetLocalTab.currentPath).takeLast(30)
        } else {
            targetLocalTab.backStack
        }
        val updatedTab = targetLocalTab.copy(
            currentPath = target,
            title = PathRouter.displayNameOf(target, volumes),
            backStack = newBackStack
        )
        val hasTargetTab = state.tabs.any { it.id == updatedTab.id }
        val updatedTabs = if (hasTargetTab) {
            state.tabs.map { if (it.id == updatedTab.id) updatedTab else it }
        } else {
            listOf(updatedTab) + state.tabs
        }

        if (!preserveLocate) {
            highlightClearJob?.cancel()
        }
        _uiState.update {
            it.copy(
                tabs = updatedTabs,
                activeTabId = updatedTab.id,
                currentPath = target,
                breadcrumbs = PathRouter.buildBreadcrumbs(target, volumes),
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isRecentsMode = false,
                isTrashMode = false,
                isVaultMode = false,
                isSplitPaneMode = false,
                activeTagView = null,
                isSearchActive = false,
                searchQuery = "",
                searchScopeMode = SearchScopeMode.CURRENT_DIR,
                searchFilter = FileSearchFilter(),
                isDeepSearch = false,
                isSearchingDeep = false,
                searchIncludeRestricted = false,
                searchElapsedMs = 0L,
                searchScannedDirs = 0,
                searchResultTruncated = false,
                highlightedPath = if (preserveLocate) it.highlightedPath else null,
                pendingScrollToPath = if (preserveLocate) it.pendingScrollToPath else null,
                statusNotice = null
            )
        }
        deepSearchJob?.cancel()
        contentSearchJob?.cancel()
        refreshCurrentDirectory(forceReload = false)
    }

    fun navigateUp(): Boolean {
        val state = _uiState.value
        val parent = PathRouter.parentOf(state.currentPath, state.volumes.map { it.rootPath })
        return if (parent != null) {
            navigateTo(parent, recordHistory = true)
            true
        } else {
            false
        }
    }

    /**
     * Handles hardware/gesture back press cleanly in desktop-like precedence:
     * Preview -> Inspector -> Selection -> Search -> History Back -> Up -> Allow exit.
     */
    fun handleBackPress(): Boolean {
        val state = _uiState.value
        if (state.showQrScannerOverlay) {
            closeQrScanner()
            return true
        }
        if (state.appUpdateState.isVisible) {
            closeAppUpdateOverlay()
            return true
        }
        if (state.previewState !is PreviewModalState.None) {
            closePreview()
            return true
        }
        if (state.isTabSwitcherVisible) {
            setTabSwitcherVisible(false)
            return true
        }
        if (state.textDiffState != null) {
            closeTextDiff()
            return true
        }
        if (state.folderDiffState != null) {
            closeFolderDiff()
            return true
        }
        if (state.showLanTransferOverlay) {
            setLanTransferVisible(false)
            return true
        }
        val zipState = state.zipBrowserState
        if (zipState != null) {
            if (zipState.currentSubPath.isNotEmpty()) {
                val parentSub = zipState.currentSubPath.substringBeforeLast('/', "")
                navigateZipSubPath(parentSub)
            } else {
                closeZipBrowser()
            }
            return true
        }
        if (state.inspectorState != null) {
            closeInspector()
            return true
        }
        if (state.isSelectionMode) {
            clearSelection()
            return true
        }
        if (state.isSearchActive) {
            setSearchActive(false)
            return true
        }
        if (state.activeTagView != null) {
            closeTagView()
            return true
        }
        if (state.isSplitPaneMode) {
            if (state.activeSplitPane == SplitPaneSide.BOTTOM && state.secondaryPane.selectedPaths.isNotEmpty()) {
                clearSecondarySelection()
                return true
            }
            if (state.activeSplitPane == SplitPaneSide.BOTTOM && navigateSecondaryUp()) {
                return true
            }
            setSplitPaneMode(false)
            return true
        }
        if (state.isTrashMode) {
            setTrashMode(false)
            return true
        }
        if (state.isVaultMode) {
            setVaultMode(false)
            return true
        }
        if (state.isRecentsMode) {
            setRecentsMode(false)
            return true
        }
        if (state.isUsageChartMode && state.analyticsSubTab != AnalyticsSubTab.DONUT) {
            selectAnalyticsSubTab(AnalyticsSubTab.DONUT)
            return true
        }
        val activeTab = state.activeTab
        if (activeTab != null && activeTab.backStack.isNotEmpty()) {
            val prevPath = activeTab.backStack.last()
            val trimmedStack = activeTab.backStack.dropLast(1)
            val volumes = state.volumes
            val updatedTab = activeTab.copy(
                currentPath = prevPath,
                title = PathRouter.displayNameOf(prevPath, volumes),
                backStack = trimmedStack
            )
            _uiState.update {
                it.copy(
                    tabs = it.tabs.map { t -> if (t.id == updatedTab.id) updatedTab else t },
                    currentPath = prevPath,
                    breadcrumbs = PathRouter.buildBreadcrumbs(prevPath, volumes),
                    selectedPaths = emptySet()
                )
            }
            refreshCurrentDirectory(forceReload = false)
            return true
        }
        if (navigateUp()) {
            return true
        }
        if (state.isUsageChartMode) {
            setUsageChartMode(false)
            return true
        }
        return false
    }

    fun saveScrollIndex(path: String, firstVisibleItemIndex: Int) {
        val activeId = _uiState.value.activeTabId
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map { tab ->
                    if (tab.id == activeId) {
                        tab.copy(scrollIndexByPath = tab.scrollIndexByPath + (path to firstVisibleItemIndex))
                    } else {
                        tab
                    }
                }
            )
        }
    }

    fun openQrScanner() {
        _uiState.update {
            it.copy(
                showQrScannerOverlay = true,
                isTabSwitcherVisible = false
            )
        }
    }

    fun closeQrScanner() {
        _uiState.update { it.copy(showQrScannerOverlay = false) }
    }

    /**
     * Opens a scanned/entered remote Android or PC LAN console in a dedicated keep-alive BrowserTab,
     * keeping all local Home tabs untouched and switchable at any time (even during live screen control!).
     */
    fun openRemoteLanTab(target: ParsedLanTarget) {
        val state = _uiState.value
        if (state.tabs.size >= MAX_BROWSER_TABS) {
            _uiState.update { it.copy(showQrScannerOverlay = false) }
            emitToast("最多同时打开 $MAX_BROWSER_TABS 个页面，请先关闭其他页面")
            return
        }
        val primaryRoot = state.volumes.firstOrNull { it.isPrimary }?.rootPath ?: PathRouter.DEFAULT_PRIMARY_ROOT
        val newTab = BrowserTab(
            id = UUID.randomUUID().toString(),
            currentPath = primaryRoot,
            title = target.title,
            remoteUrl = target.url,
            remoteHostLabel = target.hostPort,
            isRemoteScreenActive = false
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + newTab,
                activeTabId = newTab.id,
                showQrScannerOverlay = false,
                showLanTransferOverlay = false,
                isTabSwitcherVisible = false,
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isSearchActive = false,
                searchQuery = "",
                isDeepSearch = false,
                isUsageChartMode = false,
                isRecentsMode = false,
                isTrashMode = false,
                isVaultMode = false,
                isSplitPaneMode = false,
                activeTagView = null
            )
        }
        emitToast("已在新标签页连接 ${target.hostPort}")
    }

    fun switchToLocalHomeTab() {
        val state = _uiState.value
        val localTab = state.tabs.firstOrNull { !it.isRemoteWebTab }
        if (localTab != null) {
            switchTab(localTab.id)
        } else {
            val primaryRoot = state.volumes.firstOrNull { it.isPrimary }?.rootPath ?: PathRouter.DEFAULT_PRIMARY_ROOT
            openNewTab(primaryRoot)
        }
    }

    fun setRemoteTabScreenActive(tabId: String, active: Boolean) {
        _uiState.update { cur ->
            cur.copy(
                tabs = cur.tabs.map { t ->
                    if (t.id == tabId && t.isRemoteScreenActive != active) {
                        t.copy(isRemoteScreenActive = active)
                    } else t
                },
                isRemoteFullscreen = if (!active && cur.activeTabId == tabId) false else cur.isRemoteFullscreen
            )
        }
    }

    fun setRemoteFullscreen(tabId: String, fullscreen: Boolean) {
        _uiState.update { cur ->
            if (!fullscreen) {
                cur.copy(isRemoteFullscreen = false)
            } else if (cur.activeTabId == tabId) {
                cur.copy(isRemoteFullscreen = true)
            } else {
                cur
            }
        }
    }

    fun onRemoteDownloadSaved(destDirPath: String, message: String) {
        engine.invalidateCache(destDirPath)
        val cur = _uiState.value
        if (PathRouter.normalize(cur.currentPath) == PathRouter.normalize(destDirPath) && cur.activeTab?.isRemoteWebTab != true) {
            refreshCurrentDirectory(forceReload = true)
        }
        emitToast(message)
    }

    fun setTabSwitcherVisible(visible: Boolean) {
        _uiState.update { it.copy(isTabSwitcherVisible = visible) }
    }

    fun toggleTabSwitcher() {
        _uiState.update { it.copy(isTabSwitcherVisible = !it.isTabSwitcherVisible) }
    }

    fun openNewTab(initialPath: String? = null) {
        val state = _uiState.value
        if (state.tabs.size >= MAX_BROWSER_TABS) {
            emitToast("最多同时打开 $MAX_BROWSER_TABS 个页面")
            return
        }
        val path = PathRouter.normalize(initialPath ?: state.currentPath)
        val cachedItems = engine.getCachedListing(path, state.sortConfig.showHidden)?.items.orEmpty()
        val newTab = BrowserTab(
            id = UUID.randomUUID().toString(),
            currentPath = path,
            title = PathRouter.displayNameOf(path, state.volumes),
            itemCount = cachedItems.size,
            previewRows = buildTabPreviewRows(cachedItems)
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + newTab,
                activeTabId = newTab.id,
                isTabSwitcherVisible = false,
                currentPath = path,
                breadcrumbs = PathRouter.buildBreadcrumbs(path, it.volumes),
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isSearchActive = false,
                searchQuery = "",
                isDeepSearch = false,
                isUsageChartMode = false,
                isRecentsMode = false,
                isTrashMode = false,
                isVaultMode = false,
                isSplitPaneMode = false,
                activeTagView = null
            )
        }
        refreshCurrentDirectory(forceReload = false)
    }

    fun duplicateTab(tabId: String) {
        val state = _uiState.value
        if (state.tabs.size >= MAX_BROWSER_TABS) {
            emitToast("最多同时打开 $MAX_BROWSER_TABS 个页面")
            return
        }
        val source = state.tabs.firstOrNull { it.id == tabId } ?: state.activeTab ?: return
        val copyTab = source.copy(
            id = UUID.randomUUID().toString(),
            isRemoteScreenActive = false,
            lastVisitedMs = System.currentTimeMillis()
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + copyTab,
                activeTabId = copyTab.id,
                isTabSwitcherVisible = false,
                currentPath = copyTab.currentPath,
                breadcrumbs = PathRouter.buildBreadcrumbs(copyTab.currentPath, it.volumes),
                selectedPaths = emptySet(),
                isSearchActive = false,
                searchQuery = "",
                isDeepSearch = false,
                isUsageChartMode = false,
                isRecentsMode = false,
                isTrashMode = false,
                isVaultMode = false,
                isSplitPaneMode = false,
                activeTagView = null
            )
        }
        if (!copyTab.isRemoteWebTab) {
            refreshCurrentDirectory(forceReload = false)
        }
        emitToast("已在新页面打开「${copyTab.title}」")
    }

    fun switchTab(tabId: String) {
        val state = _uiState.value
        val targetTab = state.tabs.firstOrNull { it.id == tabId } ?: return
        val now = System.currentTimeMillis()
        val sameTab = tabId == state.activeTabId
        _uiState.update {
            it.copy(
                tabs = it.tabs.map { t -> if (t.id == tabId) t.copy(lastVisitedMs = now) else t },
                activeTabId = targetTab.id,
                isTabSwitcherVisible = false,
                isRemoteFullscreen = false,
                currentPath = if (targetTab.isRemoteWebTab) it.currentPath else targetTab.currentPath,
                breadcrumbs = if (targetTab.isRemoteWebTab) it.breadcrumbs else PathRouter.buildBreadcrumbs(targetTab.currentPath, it.volumes),
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isSearchActive = false,
                searchQuery = "",
                isDeepSearch = false,
                isUsageChartMode = false,
                isRecentsMode = false,
                isTrashMode = false,
                isVaultMode = false,
                isSplitPaneMode = false,
                activeTagView = null
            )
        }
        if (!targetTab.isRemoteWebTab &&
            (!sameTab || state.isUsageChartMode || state.isRecentsMode || state.isTrashMode || state.isVaultMode || state.activeTagView != null)
        ) {
            refreshCurrentDirectory(forceReload = false)
        }
    }

    fun closeTab(tabId: String) {
        val state = _uiState.value
        if (state.tabs.size <= 1) return
        val idx = state.tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val remaining = state.tabs.filterNot { it.id == tabId }
        val wasActive = tabId == state.activeTabId
        val nextActive = if (wasActive) {
            remaining[minOf(idx, remaining.lastIndex)]
        } else {
            remaining.firstOrNull { it.id == state.activeTabId } ?: remaining.first()
        }
        _uiState.update {
            it.copy(
                tabs = remaining,
                activeTabId = nextActive.id,
                isRemoteFullscreen = if (wasActive) false else it.isRemoteFullscreen,
                currentPath = if (nextActive.isRemoteWebTab) it.currentPath else nextActive.currentPath,
                breadcrumbs = if (nextActive.isRemoteWebTab) it.breadcrumbs else PathRouter.buildBreadcrumbs(nextActive.currentPath, it.volumes),
                selectedPaths = emptySet()
            )
        }
        if (wasActive && !nextActive.isRemoteWebTab) {
            refreshCurrentDirectory(forceReload = false)
        }
    }

    fun closeOtherTabs(keepTabId: String) {
        val state = _uiState.value
        if (state.tabs.size <= 1) return
        val keep = state.tabs.firstOrNull { it.id == keepTabId } ?: state.activeTab ?: return
        val closedCount = state.tabs.size - 1
        _uiState.update {
            it.copy(
                tabs = listOf(keep),
                activeTabId = keep.id,
                currentPath = keep.currentPath,
                breadcrumbs = PathRouter.buildBreadcrumbs(keep.currentPath, it.volumes),
                selectedPaths = emptySet()
            )
        }
        emitToast("已关闭其余 $closedCount 个页面")
    }

    private fun buildTabPreviewRows(nodes: List<FileNode>): List<TabPreviewRow> {
        if (nodes.isEmpty()) return emptyList()
        return nodes.take(6).map { n ->
            TabPreviewRow(
                name = n.appLabel ?: n.name,
                isDirectory = n.isDirectory,
                extension = n.extension,
                meta = n.displayMeta
            )
        }
    }

    private fun updateActiveTabPreview(
        tabs: List<BrowserTab>,
        activeTabId: String,
        path: String,
        sortedItems: List<FileNode>
    ): List<BrowserTab> {
        val normPath = PathRouter.normalize(path)
        val preview = buildTabPreviewRows(sortedItems)
        return tabs.map { tab ->
            if (tab.id == activeTabId && PathRouter.normalize(tab.currentPath) == normPath) {
                tab.copy(itemCount = sortedItems.size, previewRows = preview)
            } else {
                tab
            }
        }
    }

    companion object {
        const val MAX_BROWSER_TABS = 12
    }

    fun refreshCurrentDirectory(forceReload: Boolean = true) {
        loadJob?.cancel()
        val state = _uiState.value
        val targetPath = state.currentPath
        val sortCfg = state.sortConfig

        if (!state.hasAllFilesPermission && !state.isCurrentPathRestricted) {
            rawCurrentItems = emptyList()
            _uiState.update {
                it.copy(
                    items = emptyList(),
                    totalItemCount = 0,
                    isLoading = false,
                    accessState = DirectoryAccessState.NEEDS_STORAGE_PERMISSION,
                    statusNotice = null
                )
            }
            return
        }

        if (forceReload) {
            engine.invalidateCache(targetPath)
            storageAnalyzer.invalidate(targetPath)
        } else {
            // 0ms instant render from pre-sorted LRU snapshot with ZERO main-thread sorting
            val preSorted = engine.getCachedSortedItems(targetPath, sortCfg)
            if (preSorted != null) {
                val (cachedListing, cachedSorted) = preSorted
                rawCurrentItems = cachedListing.items
                _uiState.update {
                    it.copy(
                        tabs = updateActiveTabPreview(it.tabs, it.activeTabId, targetPath, cachedSorted),
                        items = applyLocalFilter(cachedSorted, it.searchQuery, it.isSearchActive && !it.isDeepSearch),
                        totalItemCount = cachedSorted.size,
                        accessState = cachedListing.accessState,
                        activeBackend = cachedListing.backend,
                        statusNotice = cachedListing.message,
                        isLoading = false
                    )
                }
            }
        }

        loadJob = viewModelScope.launch {
            val hadPreSorted = !forceReload && engine.getCachedSortedItems(targetPath, sortCfg) != null
            if (!forceReload && hadPreSorted && engine.isCacheStillFresh(targetPath, sortCfg.showHidden)) {
                // Single stat() confirmed directory mtime is unchanged -> skip redundant disk re-scan!
                if (_uiState.value.isUsageChartMode) {
                    analyzeCurrentDirectory(forceRefresh = false)
                }
                return@launch
            }

            if (!hadPreSorted) {
                // If listing is cached under a different sort order, sort off main thread first
                val rawCached = if (!forceReload) engine.getCachedListing(targetPath, sortCfg.showHidden) else null
                if (rawCached != null) {
                    val sorted = withContext(Dispatchers.Default) {
                        preformatDisplayMeta(NaturalSortComparator.sortNodes(rawCached.items, sortCfg))
                    }
                    engine.cacheSortedOrder(targetPath, sortCfg, sorted)
                    rawCurrentItems = rawCached.items
                    _uiState.update { cur ->
                        cur.copy(
                            tabs = updateActiveTabPreview(cur.tabs, cur.activeTabId, targetPath, sorted),
                            items = applyLocalFilter(sorted, cur.searchQuery, cur.isSearchActive && !cur.isDeepSearch),
                            totalItemCount = sorted.size,
                            accessState = rawCached.accessState,
                            activeBackend = rawCached.backend,
                            statusNotice = rawCached.message,
                            isLoading = false
                        )
                    }
                    if (engine.isCacheStillFresh(targetPath, sortCfg.showHidden)) {
                        if (_uiState.value.isUsageChartMode) {
                            analyzeCurrentDirectory(forceRefresh = false)
                        }
                        return@launch
                    }
                } else {
                    _uiState.update { it.copy(isLoading = true) }
                }
            }

            val listing = engine.listDirectory(targetPath, sortCfg.showHidden)
            val currentSort = _uiState.value.sortConfig
            val sorted = withContext(Dispatchers.Default) {
                preformatDisplayMeta(NaturalSortComparator.sortNodes(listing.items, currentSort))
            }
            engine.cacheSortedOrder(targetPath, currentSort, sorted)
            rawCurrentItems = listing.items
            _uiState.update { cur ->
                val displayItems = if (cur.isSearchActive && !cur.isDeepSearch) {
                    applyLocalFilter(sorted, cur.searchQuery, true)
                } else {
                    sorted
                }
                cur.copy(
                    tabs = updateActiveTabPreview(cur.tabs, cur.activeTabId, targetPath, sorted),
                    items = displayItems,
                    totalItemCount = sorted.size,
                    isLoading = false,
                    accessState = listing.accessState,
                    activeBackend = listing.backend,
                    statusNotice = listing.message
                )
            }
            if (_uiState.value.isUsageChartMode) {
                analyzeCurrentDirectory(forceRefresh = forceReload)
            }
        }
    }

    fun setUsageChartMode(enabled: Boolean) {
        if (_uiState.value.isUsageChartMode == enabled) return
        _uiState.update {
            it.copy(
                isUsageChartMode = enabled,
                isRecentsMode = if (enabled) false else it.isRecentsMode,
                isTrashMode = if (enabled) false else it.isTrashMode,
                isVaultMode = if (enabled) false else it.isVaultMode,
                isSplitPaneMode = if (enabled) false else it.isSplitPaneMode,
                activeTagView = if (enabled) null else it.activeTagView,
                analyticsSubTab = if (enabled) it.analyticsSubTab else AnalyticsSubTab.DONUT,
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isSearchActive = if (enabled) false else it.isSearchActive
            )
        }
        if (enabled) {
            when (_uiState.value.analyticsSubTab) {
                AnalyticsSubTab.DONUT -> analyzeCurrentDirectory(forceRefresh = false)
                AnalyticsSubTab.LARGE_FILES -> scanLargeFiles()
                AnalyticsSubTab.DUPLICATES -> scanDuplicateFiles()
            }
        } else {
            analysisJob?.cancel()
            insightsJob?.cancel()
        }
    }

    fun toggleUsageChartMode() {
        setUsageChartMode(!_uiState.value.isUsageChartMode)
    }

    fun openUsageChartAt(path: String, tab: AnalyticsSubTab = AnalyticsSubTab.DONUT) {
        _uiState.update {
            it.copy(
                isUsageChartMode = true,
                isRecentsMode = false,
                isTrashMode = false,
                isVaultMode = false,
                isSplitPaneMode = false,
                activeTagView = null,
                analyticsSubTab = tab,
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isSearchActive = false
            )
        }
        if (tab != AnalyticsSubTab.DONUT) {
            selectAnalyticsSubTab(tab)
        } else if (PathRouter.normalize(path) == _uiState.value.currentPath) {
            analyzeCurrentDirectory(forceRefresh = false)
        } else {
            navigateTo(path, recordHistory = true)
        }
    }

    fun selectAnalyticsSubTab(tab: AnalyticsSubTab) {
        _uiState.update { it.copy(analyticsSubTab = tab) }
        when (tab) {
            AnalyticsSubTab.DONUT -> analyzeCurrentDirectory(forceRefresh = false)
            AnalyticsSubTab.LARGE_FILES -> {
                if (_uiState.value.largeFiles.isEmpty() && !_uiState.value.isScanningLargeFiles) {
                    scanLargeFiles()
                }
            }
            AnalyticsSubTab.DUPLICATES -> {
                if (_uiState.value.duplicateScanResult.scannedFiles == 0 && !_uiState.value.isScanningDuplicates) {
                    scanDuplicateFiles()
                }
            }
        }
    }

    fun scanLargeFiles() {
        insightsJob?.cancel()
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        _uiState.update { it.copy(isScanningLargeFiles = true) }
        insightsJob = viewModelScope.launch {
            val top = StorageInsightsEngine.findLargestFiles(roots, topN = 50)
            _uiState.update { it.copy(largeFiles = top, isScanningLargeFiles = false) }
        }
    }

    fun scanDuplicateFiles() {
        insightsJob?.cancel()
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        _uiState.update { it.copy(isScanningDuplicates = true) }
        insightsJob = viewModelScope.launch {
            val res = StorageInsightsEngine.findDuplicateFiles(roots)
            _uiState.update { it.copy(duplicateScanResult = res, isScanningDuplicates = false) }
        }
    }

    fun setRecentsMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                isRecentsMode = enabled,
                isUsageChartMode = if (enabled) false else it.isUsageChartMode,
                isTrashMode = if (enabled) false else it.isTrashMode,
                isVaultMode = if (enabled) false else it.isVaultMode,
                isSplitPaneMode = if (enabled) false else it.isSplitPaneMode,
                activeTagView = if (enabled) null else it.activeTagView,
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isSearchActive = false
            )
        }
        if (enabled) {
            loadRecentFiles()
        }
    }

    // --- Local Recycle Bin (Trash) ---

    fun setTrashMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                isTrashMode = enabled,
                isRecentsMode = if (enabled) false else it.isRecentsMode,
                isUsageChartMode = if (enabled) false else it.isUsageChartMode,
                isVaultMode = if (enabled) false else it.isVaultMode,
                isSplitPaneMode = if (enabled) false else it.isSplitPaneMode,
                activeTagView = if (enabled) null else it.activeTagView,
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                isSearchActive = false
            )
        }
        if (enabled) {
            loadTrashItems()
        }
    }

    fun loadTrashItems() {
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        _uiState.update { it.copy(isLoadingTrash = true) }
        viewModelScope.launch {
            val items = TrashManager.listTrashedItems(roots)
            val totalBytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            _uiState.update {
                it.copy(
                    trashedItems = items,
                    trashSummary = TrashSummary(items.size, totalBytes),
                    isLoadingTrash = false
                )
            }
        }
    }

    fun refreshTrashSummary() {
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        viewModelScope.launch {
            val summary = TrashManager.getTrashSummary(roots)
            _uiState.update { it.copy(trashSummary = summary) }
        }
    }

    fun canMoveAllToTrash(nodes: List<FileNode>): Boolean {
        if (nodes.isEmpty()) return false
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        return nodes.all { TrashManager.canMoveToTrash(it, roots) }
    }

    fun moveNodesToTrash(nodes: List<FileNode>) {
        if (nodes.isEmpty()) return
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        clearSelection()
        viewModelScope.launch {
            val res = TrashManager.moveToTrash(nodes, roots)
            val msg = if (res.failedCount == 0) {
                "已将 ${res.trashedCount} 项移入回收站（可随时恢复）"
            } else {
                "移入回收站：${res.trashedCount} 成功，${res.failedCount} 失败${res.errorMessage?.let { " ($it)" }.orEmpty()}"
            }
            emitToast(msg)
            nodes.forEach {
                engine.invalidateCache(it.parentPath)
                storageAnalyzer.invalidate(it.parentPath)
            }
            refreshCurrentDirectory(forceReload = true)
            refreshTrashSummary()
            val cur = _uiState.value
            if (cur.isRecentsMode) loadRecentFiles()
            if (cur.isUsageChartMode) {
                when (cur.analyticsSubTab) {
                    AnalyticsSubTab.LARGE_FILES -> scanLargeFiles()
                    AnalyticsSubTab.DUPLICATES -> scanDuplicateFiles()
                    AnalyticsSubTab.DONUT -> Unit
                }
            }
        }
    }

    fun restoreTrashItems(items: List<TrashedItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val res = TrashManager.restoreItems(items)
            val msg = if (res.failedCount == 0) {
                "已恢复 ${res.restoredCount} 项到原目录"
            } else {
                "恢复完成：${res.restoredCount} 成功，${res.failedCount} 失败${res.errorMessage?.let { " ($it)" }.orEmpty()}"
            }
            emitToast(msg)
            items.map { it.originalParentPath }.distinct().forEach { p ->
                engine.invalidateCache(p)
                storageAnalyzer.invalidate(p)
            }
            loadTrashItems()
            refreshCurrentDirectory(forceReload = true)
        }
    }

    fun permanentlyDeleteTrashItems(items: List<TrashedItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val count = TrashManager.permanentlyDelete(items)
            emitToast("已彻底永久删除 $count 项")
            loadTrashItems()
        }
    }

    fun emptyTrash() {
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        viewModelScope.launch {
            val count = TrashManager.emptyTrash(roots)
            emitToast("已清空回收站（释放 $count 项）")
            loadTrashItems()
        }
    }

    // --- Zero-Client LAN Web Transfer (Android <-> Mac / Windows) ---

    fun setLanTransferVisible(visible: Boolean) {
        if (visible && _uiState.value.lanServerState.isRunning) {
            lanController.refreshAddresses()
        }
        _uiState.update {
            it.copy(
                showLanTransferOverlay = visible,
                remoteControlBackend = lanController.getRemoteControlBackend()
            )
        }
    }

    fun startLanTransfer(shareWholeStorage: Boolean) {
        val st = _uiState.value
        val primaryRoot = st.volumes.firstOrNull { it.isPrimary }?.rootPath ?: storageRepo.getPrimaryRootPath()
        val canShareCurrent = !st.isCurrentPathRestricted && File(st.currentPath).isDirectory
        val targetPath = if (shareWholeStorage || !canShareCurrent) primaryRoot else st.currentPath
        val targetLabel = if (targetPath == primaryRoot) "内部存储" else PathRouter.displayNameOf(targetPath, st.volumes)
        val res = lanController.startServer(targetPath, targetLabel)
        if (res.isFailure) {
            emitToast("启动局域网快传失败：${res.exceptionOrNull()?.message}")
        }
    }

    fun stopLanTransfer() {
        lanController.stopServer()
        emitToast("已停止局域网快传服务")
    }

    fun refreshLanAddresses() {
        lanController.refreshAddresses()
    }

    fun switchLanScope(shareWholeStorage: Boolean) {
        val st = _uiState.value
        val primaryRoot = st.volumes.firstOrNull { it.isPrimary }?.rootPath ?: storageRepo.getPrimaryRootPath()
        val canShareCurrent = !st.isCurrentPathRestricted && File(st.currentPath).isDirectory
        val targetPath = if (shareWholeStorage || !canShareCurrent) primaryRoot else st.currentPath
        val targetLabel = if (targetPath == primaryRoot) "内部存储" else PathRouter.displayNameOf(targetPath, st.volumes)
        lanController.switchSharedRoot(targetPath, targetLabel)
        emitToast("已切换共享范围：$targetLabel")
    }

    fun setLanPinEnabled(enabled: Boolean) {
        lanController.setPinEnabled(enabled)
    }

    fun regenerateLanPin() {
        val newPin = lanController.regeneratePin()
        emitToast("已更新 PIN 码：$newPin（已断开旧会话）")
    }

    fun regenerateLanQrToken() {
        lanController.regenerateQrToken()
        emitToast("已刷新一次性免密登录二维码")
    }

    fun setLanWebDavEnabled(enabled: Boolean) {
        lanController.setWebDavEnabled(enabled)
        emitToast(if (enabled) "已开启 WebDAV 磁盘挂载服务" else "已关闭 WebDAV 挂载服务")
    }

    fun setLanIdleTimeoutMinutes(minutes: Int) {
        lanController.setIdleTimeoutMinutes(minutes)
        val desc = if (minutes <= 0) "已关闭无操作自动停服" else "已设为无传输 $minutes 分钟后自动停服"
        emitToast(desc)
    }

    fun kickLanClient(clientId: String) {
        if (lanController.kickClient(clientId)) {
            emitToast("已断开该设备连接")
        }
    }

    fun setLanReadOnly(readOnly: Boolean) {
        lanController.setReadOnly(readOnly)
    }

    fun setLanClipboard(text: String) {
        lanController.setClipboardText(text)
    }

    // --- LAN Live HD Screen Mirroring ---

    fun startScreenMirror(resultCode: Int, data: Intent) {
        lanController.startScreenMirror(resultCode, data)
        emitToast("已开启实时屏幕共享，电脑浏览器点「实时屏幕」即可查看")
    }

    fun stopScreenMirror() {
        lanController.stopScreenMirror()
        emitToast("已停止实时屏幕共享")
    }

    fun updateScreenMirrorConfig(
        resolutionId: String? = null,
        fps: Int? = null,
        quality: Int? = null,
        bitrateMbps: Int? = null,
        codecId: String? = null
    ) {
        lanController.updateScreenMirrorConfig(resolutionId, fps, quality, bitrateMbps, codecId)
    }

    fun setLanRemoteControlEnabled(enabled: Boolean) {
        lanController.setRemoteControlEnabled(enabled)
        emitToast(if (enabled) "已允许电脑端远程操控手机" else "已禁止电脑端操控（仅观看画面）")
    }

    fun openRemoteAccessibilitySettings() {
        if (!lanController.openRemoteAccessibilitySettings()) {
            emitToast("无法打开系统无障碍设置，请手动前往设置 → 无障碍开启「Folio 局域网远程操控」")
        }
    }

    fun openAppDetailsSettings() {
        if (!lanController.openAppDetailsSettings()) {
            emitToast("无法打开应用信息页，请手动前往系统设置 → 应用管理 → Folio")
        }
    }

    // --- Dual-Pane Folder Diff & Incremental Sync + Line-Level Text Diff ---

    fun openFolderDiff(recursive: Boolean = false) {
        val st = _uiState.value
        val topPath = st.currentPath
        val bottomPath = st.secondaryPane.currentPath
        if (PathRouter.normalize(topPath) == PathRouter.normalize(bottomPath)) {
            emitToast("上下两栏当前是同一个目录，请先切换到不同目录再对比")
            return
        }
        _uiState.update {
            it.copy(
                folderDiffState = FolderDiffUiState(
                    isLoading = true,
                    recursive = recursive
                )
            )
        }
        viewModelScope.launch {
            val res = runCatching {
                DiffSyncEngine.compareDirectories(
                    engine = engine,
                    topRootPath = topPath,
                    bottomRootPath = bottomPath,
                    recursive = recursive,
                    showHidden = _uiState.value.sortConfig.showHidden
                )
            }
            res.fold(
                onSuccess = { diff ->
                    _uiState.update {
                        it.copy(
                            folderDiffState = FolderDiffUiState(
                                isLoading = false,
                                recursive = recursive,
                                result = diff
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            folderDiffState = FolderDiffUiState(
                                isLoading = false,
                                recursive = recursive,
                                error = "比对失败：${err.message}"
                            )
                        )
                    }
                }
            )
        }
    }

    fun toggleFolderDiffRecursive() {
        val cur = _uiState.value.folderDiffState ?: return
        openFolderDiff(recursive = !cur.recursive)
    }

    fun refreshFolderDiff() {
        val cur = _uiState.value.folderDiffState ?: return
        openFolderDiff(recursive = cur.recursive)
    }

    fun closeFolderDiff() {
        _uiState.update { it.copy(folderDiffState = null) }
    }

    fun executeFolderSync(direction: FolderSyncDirection) {
        val diffState = _uiState.value.folderDiffState ?: return
        val diff = diffState.result ?: return
        if (diffState.isSyncing) return

        val copyTasks = ArrayList<Pair<FileNode, String>>() // (sourceNode, destDirPath)
        for (entry in diff.entries) {
            if (entry.isDirectory) continue
            val relParent = entry.relativePath.substringBeforeLast('/', "")
            val destTopDir = if (relParent.isEmpty()) diff.topRootPath else PathRouter.resolveChild(diff.topRootPath, relParent)
            val destBotDir = if (relParent.isEmpty()) diff.bottomRootPath else PathRouter.resolveChild(diff.bottomRootPath, relParent)

            when (direction) {
                FolderSyncDirection.TOP_TO_BOTTOM -> {
                    if ((entry.status == FolderDiffStatus.ONLY_TOP || entry.status == FolderDiffStatus.TOP_NEWER) && entry.topNode != null) {
                        copyTasks.add(entry.topNode to destBotDir)
                    }
                }
                FolderSyncDirection.BOTTOM_TO_TOP -> {
                    if ((entry.status == FolderDiffStatus.ONLY_BOTTOM || entry.status == FolderDiffStatus.BOTTOM_NEWER) && entry.bottomNode != null) {
                        copyTasks.add(entry.bottomNode to destTopDir)
                    }
                }
                FolderSyncDirection.TWO_WAY -> {
                    if ((entry.status == FolderDiffStatus.ONLY_TOP || entry.status == FolderDiffStatus.TOP_NEWER) && entry.topNode != null) {
                        copyTasks.add(entry.topNode to destBotDir)
                    } else if ((entry.status == FolderDiffStatus.ONLY_BOTTOM || entry.status == FolderDiffStatus.BOTTOM_NEWER) && entry.bottomNode != null) {
                        copyTasks.add(entry.bottomNode to destTopDir)
                    }
                }
            }
        }

        if (copyTasks.isEmpty()) {
            emitToast("该方向下没有需要同步的新增或更新文件")
            return
        }

        _uiState.update { it.copy(folderDiffState = diffState.copy(isSyncing = true)) }
        viewModelScope.launch {
            var ok = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                for ((src, destDir) in copyTasks) {
                    val destFile = File(PathRouter.resolveChild(destDir, src.name))
                    if (destFile.exists() && !destFile.isDirectory) {
                        // Overwrite older target cleanly when syncing newer version
                        engine.delete(destFile.absolutePath)
                    }
                    val res = engine.copy(src.path, destDir, src.name)
                    if (res.isSuccess) ok++ else failed++
                }
            }
            engine.invalidateCache(diff.topRootPath)
            engine.invalidateCache(diff.bottomRootPath)
            storageAnalyzer.invalidate(diff.topRootPath)
            storageAnalyzer.invalidate(diff.bottomRootPath)
            emitToast(if (failed == 0) "增量同步完成：已同步 $ok 个文件" else "同步完成：$ok 成功，$failed 失败")
            refreshCurrentDirectory(forceReload = true)
            refreshSecondaryPane(forceReload = true)
            openFolderDiff(recursive = diff.recursive)
        }
    }

    fun openTextDiff(leftNode: FileNode, rightNode: FileNode) {
        _uiState.update {
            it.copy(
                textDiffState = TextDiffUiState(
                    isLoading = true,
                    leftNode = leftNode,
                    rightNode = rightNode
                )
            )
        }
        viewModelScope.launch {
            val maxBytes = 2 * 1024 * 1024
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val leftChunk = engine.readTextChunk(leftNode.path, 0L, maxBytes).getOrThrow()
                    val rightChunk = engine.readTextChunk(rightNode.path, 0L, maxBytes).getOrThrow()
                    DiffSyncEngine.computeLineDiff(
                        leftTitle = leftNode.name,
                        rightTitle = rightNode.name,
                        leftText = leftChunk.text,
                        rightText = rightChunk.text
                    )
                }
            }
            res.fold(
                onSuccess = { diff ->
                    _uiState.update {
                        it.copy(
                            textDiffState = TextDiffUiState(
                                isLoading = false,
                                leftNode = leftNode,
                                rightNode = rightNode,
                                result = diff
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            textDiffState = TextDiffUiState(
                                isLoading = false,
                                leftNode = leftNode,
                                rightNode = rightNode,
                                error = "无法读取对比文件：${err.message}"
                            )
                        )
                    }
                }
            )
        }
    }

    fun closeTextDiff() {
        _uiState.update { it.copy(textDiffState = null) }
    }

    // --- Native Lightweight Media Toolkit (Image->PDF, Batch Compress, Lossless Video Trim & Audio Extract) ---

    private fun resolveSafeOutputDir(preferredDir: String): Pair<File, Boolean> {
        val allowedRoots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        val resolved = if (PathRouter.isRestrictedAndroidPath(preferredDir, allowedRoots)) {
            PathRouter.resolveChild(storageRepo.getPrimaryRootPath(), "Download")
        } else {
            preferredDir
        }
        return File(resolved).apply { mkdirs() } to (resolved != preferredDir)
    }

    fun compressImages(
        nodes: List<FileNode>,
        format: ImageOutputFormat,
        quality: Int,
        maxEdgePx: Int
    ) {
        val imageNodes = nodes.filter { it.isImage }
        if (imageNodes.isEmpty()) return
        clearSelection()
        val baseDir = imageNodes.first().parentPath.ifBlank { _uiState.value.currentPath }
        val (outDir, fellBack) = resolveSafeOutputDir(baseDir)
        emitToast("正在 4 路并发处理 ${imageNodes.size} 张图片...")
        viewModelScope.launch {
            val files = imageNodes.map { File(it.path) }.filter { it.exists() && it.canRead() }
            if (files.isEmpty()) {
                emitToast("无法读取所选图片文件")
                return@launch
            }
            val res = MediaToolkitEngine.batchCompressImages(
                imageFiles = files,
                outputDir = outDir,
                format = format,
                quality = quality,
                maxEdgePx = maxEdgePx
            )
            res.fold(
                onSuccess = { r ->
                    engine.invalidateCache(outDir.absolutePath)
                    storageAnalyzer.invalidate(outDir.absolutePath)
                    val saveStr = if (r.savedPercent > 0) "，节省 ${r.savedPercent}%" else ""
                    val where = if (fellBack) "（已存入 Download）" else ""
                    emitToast(
                        "图片处理完成：${r.succeededCount} 张（${FileFormatters.formatSize(r.totalOriginalBytes)} → ${FileFormatters.formatSize(r.totalOutputBytes)}$saveStr，${r.elapsedMs}ms）$where"
                    )
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err -> emitToast("图片处理失败：${err.message}") }
            )
        }
    }

    fun buildPdfFromImages(
        orderedNodes: List<FileNode>,
        pdfFileName: String,
        fitMode: PdfPageFitMode
    ) {
        if (orderedNodes.isEmpty()) return
        clearSelection()
        val baseDir = orderedNodes.first().parentPath.ifBlank { _uiState.value.currentPath }
        val (outDir, fellBack) = resolveSafeOutputDir(baseDir)
        val cleanName = pdfFileName.trim().let { if (it.endsWith(".pdf", true)) it else "$it.pdf" }
        emitToast("正在合成 ${orderedNodes.size} 页 PDF...")
        viewModelScope.launch {
            val files = orderedNodes.map { File(it.path) }.filter { it.exists() && it.canRead() }
            val outFile = MediaToolkitEngine.resolveNonConflictingFile(outDir, cleanName)
            val res = MediaToolkitEngine.imagesToPdf(files, outFile, fitMode)
            res.fold(
                onSuccess = { r ->
                    engine.invalidateCache(outDir.absolutePath)
                    storageAnalyzer.invalidate(outDir.absolutePath)
                    val label = if (fellBack) "Download/${r.outputFile.name}" else r.outputFile.name
                    emitToast("已生成 $label（${r.pageCount} 页 · ${FileFormatters.formatSize(r.outputBytes)} · ${r.elapsedMs}ms）")
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err -> emitToast("合成 PDF 失败：${err.message}") }
            )
        }
    }

    fun trimVideoNode(node: FileNode, startMs: Long, endMs: Long, outputFileName: String) {
        val srcFile = File(node.path)
        if (!srcFile.exists() || !srcFile.canRead()) {
            emitToast("无法直接读取该视频文件")
            return
        }
        val baseDir = node.parentPath.ifBlank { _uiState.value.currentPath }
        val (outDir, fellBack) = resolveSafeOutputDir(baseDir)
        val cleanName = outputFileName.trim().let { if (it.endsWith(".mp4", true)) it else "$it.mp4" }
        emitToast("正在无损截取视频片段...")
        viewModelScope.launch {
            val outFile = MediaToolkitEngine.resolveNonConflictingFile(outDir, cleanName)
            val res = MediaToolkitEngine.trimVideoLossless(srcFile, outFile, startMs, endMs)
            res.fold(
                onSuccess = { r ->
                    engine.invalidateCache(outDir.absolutePath)
                    storageAnalyzer.invalidate(outDir.absolutePath)
                    val label = if (fellBack) "Download/${r.outputFile.name}" else r.outputFile.name
                    emitToast("无损截取完成：$label (${FileFormatters.formatSize(r.outputBytes)} · ${r.elapsedMs}ms)")
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err -> emitToast("视频截取失败：${err.message}") }
            )
        }
    }

    fun extractAudioFromVideoNode(node: FileNode) {
        val srcFile = File(node.path)
        if (!srcFile.exists() || !srcFile.canRead()) {
            emitToast("无法直接读取该视频文件")
            return
        }
        val baseDir = node.parentPath.ifBlank { _uiState.value.currentPath }
        val (outDir, fellBack) = resolveSafeOutputDir(baseDir)
        val baseStem = node.name.substringBeforeLast('.').ifBlank { node.name }
        emitToast("正在无损提取音轨...")
        viewModelScope.launch {
            val res = MediaToolkitEngine.extractAudioTrackLossless(srcFile, outDir, baseStem)
            res.fold(
                onSuccess = { r ->
                    engine.invalidateCache(outDir.absolutePath)
                    storageAnalyzer.invalidate(outDir.absolutePath)
                    val label = if (fellBack) "Download/${r.outputFile.name}" else r.outputFile.name
                    emitToast("音轨提取完成：$label (${FileFormatters.formatSize(r.outputBytes)} · ${r.elapsedMs}ms)")
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err -> emitToast("提取音轨失败：${err.message}") }
            )
        }
    }

    fun loadRecentFiles() {
        insightsJob?.cancel()
        val roots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        _uiState.update { it.copy(isLoadingRecents = true) }
        insightsJob = viewModelScope.launch {
            val recents = StorageInsightsEngine.loadRecentFiles(app, roots, limit = 150)
            _uiState.update { it.copy(recentFiles = recents, isLoadingRecents = false) }
        }
    }

    fun locateNodeFolder(node: FileNode) {
        val targetPath = PathRouter.normalize(node.path)
        val parent = PathRouter.normalize(node.parentPath.ifBlank { storageRepo.getPrimaryRootPath() })
        val volumes = _uiState.value.volumes.ifEmpty { storageRepo.getStorageVolumes() }
        val folderName = PathRouter.displayNameOf(parent, volumes)

        deepSearchJob?.cancel()
        contentSearchJob?.cancel()
        highlightClearJob?.cancel()
        highlightClearJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update { cur ->
                if (cur.highlightedPath == targetPath) cur.copy(highlightedPath = null) else cur
            }
        }

        if (PathRouter.normalize(_uiState.value.currentPath) == parent) {
            val cfg = _uiState.value.sortConfig
            viewModelScope.launch {
                val sorted = withContext(Dispatchers.Default) {
                    preformatDisplayMeta(NaturalSortComparator.sortNodes(rawCurrentItems, cfg))
                }
                _uiState.update {
                    it.copy(
                        isRecentsMode = false,
                        isUsageChartMode = false,
                        isTrashMode = false,
                        isVaultMode = false,
                        isSplitPaneMode = false,
                        activeTagView = null,
                        isSearchActive = false,
                        searchQuery = "",
                        searchScopeMode = SearchScopeMode.CURRENT_DIR,
                        searchFilter = FileSearchFilter(),
                        isDeepSearch = false,
                        isSearchingDeep = false,
                        searchIncludeRestricted = false,
                        searchElapsedMs = 0L,
                        searchScannedDirs = 0,
                        searchResultTruncated = false,
                        items = sorted,
                        totalItemCount = sorted.size,
                        highlightedPath = targetPath,
                        pendingScrollToPath = targetPath
                    )
                }
            }
            emitToast("已定位到「$folderName」")
        } else {
            _uiState.update {
                it.copy(
                    isRecentsMode = false,
                    isUsageChartMode = false,
                    isTrashMode = false,
                    isVaultMode = false,
                    isSplitPaneMode = false,
                    activeTagView = null,
                    isSearchActive = false,
                    highlightedPath = targetPath,
                    pendingScrollToPath = targetPath
                )
            }
            navigateTo(parent, recordHistory = true, preserveLocate = true)
            emitToast("已打开所在文件夹「$folderName」")
        }
    }

    fun consumePendingScrollToPath() {
        _uiState.update { it.copy(pendingScrollToPath = null) }
    }

    // --- Finder Color Tags ---

    fun toggleTagForNodes(nodes: List<FileNode>, color: FinderTagColor) {
        if (nodes.isEmpty()) return
        val added = tagsStore.toggleTagForPaths(nodes.map { it.path }, color)
        emitToast(if (added) "已添加「${color.label}」标签" else "已移除「${color.label}」标签")
    }

    fun clearTagsForNodes(nodes: List<FileNode>) {
        if (nodes.isEmpty()) return
        tagsStore.clearTagsForPaths(nodes.map { it.path })
        emitToast("已清空所选项的彩色标签")
    }

    fun removeTagFromNode(node: FileNode, color: FinderTagColor) {
        tagsStore.removeTag(node.path, color)
        emitToast("已从「${color.label}」移除 ${node.name}")
    }

    fun openTagView(color: FinderTagColor) {
        _uiState.update {
            it.copy(
                activeTagView = color,
                isRecentsMode = false,
                isUsageChartMode = false,
                isTrashMode = false,
                isVaultMode = false,
                isSplitPaneMode = false,
                isSearchActive = false,
                selectedPaths = emptySet()
            )
        }
        loadTaggedFiles(color)
    }

    fun closeTagView() {
        _uiState.update { it.copy(activeTagView = null) }
    }

    private fun loadTaggedFiles(color: FinderTagColor) {
        val paths = tagsStore.getPathsWithTag(color)
        _uiState.update { it.copy(isLoadingTaggedFiles = true) }
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                paths.mapNotNull { p ->
                    val f = File(p)
                    if (!f.exists()) return@mapNotNull null
                    val isDir = f.isDirectory
                    FileNode(
                        path = p,
                        name = f.name,
                        parentPath = f.parent.orEmpty(),
                        isDirectory = isDir,
                        size = if (isDir) -1L else f.length().coerceAtLeast(0L),
                        lastModified = f.lastModified(),
                        extension = PathRouter.extensionOf(f.name, isDir),
                        isHidden = f.name.startsWith("."),
                        backend = StorageBackend.LOCAL_POSIX
                    )
                }.sortedWith(
                    compareByDescending<FileNode> { it.isDirectory }
                        .thenComparator { a, b -> NaturalSortComparator.compareNatural(a.name, b.name) }
                )
            }
            _uiState.update { cur ->
                if (cur.activeTagView == color) {
                    cur.copy(taggedFiles = resolved, isLoadingTaggedFiles = false)
                } else {
                    cur.copy(isLoadingTaggedFiles = false)
                }
            }
        }
    }

    // --- Batch Renamer ---

    fun getExistingSiblingNames(): Set<String> {
        return rawCurrentItems.map { it.name }.toSet()
    }

    fun executeBatchRename(plan: List<BatchRenamePlanItem>) {
        if (plan.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            val res = BatchRenamer.executePlan(engine, plan)
            for ((oldPath, newPath) in res.renamedPairs) {
                tagsStore.onPathMoved(oldPath, newPath)
            }
            val msg = if (res.failedCount == 0) {
                "已批量重命名 ${res.renamedPairs.size} 项"
            } else {
                "批量重命名完成：${res.renamedPairs.size} 成功，${res.failedCount} 失败${res.errorMessage?.let { " ($it)" }.orEmpty()}"
            }
            emitToast(msg)
            refreshCurrentDirectory(forceReload = true)
            if (_uiState.value.isSplitPaneMode) {
                refreshSecondaryPane(forceReload = true)
            }
        }
    }

    // --- Portrait Dual-Pane Split View ---

    fun setSplitPaneMode(enabled: Boolean) {
        if (_uiState.value.isSplitPaneMode == enabled) return
        val primaryRoot = _uiState.value.volumes.firstOrNull { it.isPrimary }?.rootPath
            ?: storageRepo.getPrimaryRootPath()
        val initialBottomPath = if (enabled) {
            val curSec = _uiState.value.secondaryPane.currentPath
            if (curSec.isNotBlank() && File(curSec).exists()) curSec else primaryRoot
        } else {
            _uiState.value.secondaryPane.currentPath
        }
        _uiState.update {
            it.copy(
                isSplitPaneMode = enabled,
                isUsageChartMode = if (enabled) false else it.isUsageChartMode,
                isRecentsMode = if (enabled) false else it.isRecentsMode,
                isTrashMode = if (enabled) false else it.isTrashMode,
                isVaultMode = if (enabled) false else it.isVaultMode,
                activeTagView = if (enabled) null else it.activeTagView,
                isSearchActive = if (enabled) false else it.isSearchActive,
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false,
                activeSplitPane = SplitPaneSide.TOP,
                secondaryPane = it.secondaryPane.copy(
                    currentPath = initialBottomPath,
                    breadcrumbs = PathRouter.buildBreadcrumbs(initialBottomPath, it.volumes),
                    selectedPaths = emptySet()
                )
            )
        }
        if (enabled) {
            refreshSecondaryPane(forceReload = false)
        }
    }

    fun toggleSplitPaneMode() = setSplitPaneMode(!_uiState.value.isSplitPaneMode)

    fun openInBottomSplit(dirPath: String) {
        val norm = PathRouter.normalize(dirPath)
        _uiState.update {
            it.copy(
                isSplitPaneMode = true,
                isUsageChartMode = false,
                isRecentsMode = false,
                isTrashMode = false,
                isVaultMode = false,
                activeTagView = null,
                isSearchActive = false,
                activeSplitPane = SplitPaneSide.BOTTOM,
                secondaryPane = it.secondaryPane.copy(
                    currentPath = norm,
                    breadcrumbs = PathRouter.buildBreadcrumbs(norm, it.volumes),
                    selectedPaths = emptySet()
                )
            )
        }
        refreshSecondaryPane(forceReload = false)
    }

    fun setActiveSplitPane(side: SplitPaneSide) {
        _uiState.update { it.copy(activeSplitPane = side) }
    }

    fun navigateSecondaryPane(rawPath: String) {
        val st = _uiState.value
        val volumes = st.volumes.ifEmpty { storageRepo.getStorageVolumes() }
        val target = PathRouter.normalize(rawPath)
        if (!PathRouter.isWithinAllowedScope(target, volumes.map { it.rootPath })) {
            emitToast("已限制在存储目录与 Android/data 范围内")
            return
        }
        _uiState.update {
            it.copy(
                activeSplitPane = SplitPaneSide.BOTTOM,
                secondaryPane = it.secondaryPane.copy(
                    currentPath = target,
                    breadcrumbs = PathRouter.buildBreadcrumbs(target, volumes),
                    selectedPaths = emptySet()
                )
            )
        }
        refreshSecondaryPane(forceReload = false)
    }

    fun navigateSecondaryUp(): Boolean {
        val st = _uiState.value
        val parent = PathRouter.parentOf(st.secondaryPane.currentPath, st.volumes.map { it.rootPath })
        return if (parent != null) {
            navigateSecondaryPane(parent)
            true
        } else false
    }

    fun onSecondaryItemClick(node: FileNode) {
        val sec = _uiState.value.secondaryPane
        if (sec.selectedPaths.isNotEmpty()) {
            toggleSecondarySelect(node.path)
            return
        }
        if (node.isDirectory) {
            navigateSecondaryPane(node.path)
        } else {
            onFileClicked(node, contextList = sec.items)
        }
    }

    fun toggleSecondarySelect(path: String) {
        _uiState.update { st ->
            val next = st.secondaryPane.selectedPaths.toMutableSet()
            if (!next.add(path)) next.remove(path)
            st.copy(
                activeSplitPane = SplitPaneSide.BOTTOM,
                selectedPaths = emptySet(),
                secondaryPane = st.secondaryPane.copy(selectedPaths = next)
            )
        }
    }

    fun clearSecondarySelection() {
        _uiState.update { it.copy(secondaryPane = it.secondaryPane.copy(selectedPaths = emptySet())) }
    }

    fun swapSplitPanes() {
        val st = _uiState.value
        val topPath = st.currentPath
        val bottomPath = st.secondaryPane.currentPath
        navigateTo(bottomPath, recordHistory = false)
        navigateSecondaryPane(topPath)
    }

    fun syncSecondaryToPrimary() {
        navigateSecondaryPane(_uiState.value.currentPath)
        emitToast("已将下栏同步到当前目录")
    }

    fun transferAcrossSplitPanes(fromSide: SplitPaneSide, opType: TransferOpType) {
        val st = _uiState.value
        val (sourceNodes, destDir) = if (fromSide == SplitPaneSide.TOP) {
            getSelectedNodes() to st.secondaryPane.currentPath
        } else {
            val sel = st.secondaryPane.selectedPaths
            st.secondaryPane.items.filter { it.path in sel } to st.currentPath
        }
        if (sourceNodes.isEmpty()) return
        if (PathRouter.normalize(sourceNodes.first().parentPath) == PathRouter.normalize(destDir)) {
            emitToast("上下两栏当前为同一目录")
            return
        }

        clearSelection()
        clearSecondarySelection()
        transferManager.executeTransfer(
            type = opType,
            items = sourceNodes,
            destinationDir = destDir
        ) { succeeded, failed, err ->
            viewModelScope.launch {
                val verb = if (opType == TransferOpType.COPY) "复制" else "移动"
                val msg = if (failed == 0) {
                    "已跨栏${verb} $succeeded 项"
                } else {
                    "跨栏${verb}：$succeeded 成功，$failed 失败${err?.let { " ($it)" }.orEmpty()}"
                }
                emitToast(msg)
                storageAnalyzer.invalidate(destDir)
                sourceNodes.forEach { storageAnalyzer.invalidate(it.parentPath) }
                refreshCurrentDirectory(forceReload = true)
                refreshSecondaryPane(forceReload = true)
            }
        }
    }

    fun refreshSecondaryPane(forceReload: Boolean = false) {
        secondaryLoadJob?.cancel()
        val st = _uiState.value
        val targetPath = st.secondaryPane.currentPath
        val sortCfg = st.sortConfig
        if (forceReload) engine.invalidateCache(targetPath)

        secondaryLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(secondaryPane = it.secondaryPane.copy(isLoading = true)) }
            val listing = engine.listDirectory(targetPath, sortCfg.showHidden)
            val sorted = withContext(Dispatchers.Default) {
                preformatDisplayMeta(NaturalSortComparator.sortNodes(listing.items, sortCfg))
            }
            _uiState.update { cur ->
                if (cur.secondaryPane.currentPath != targetPath) cur
                else cur.copy(
                    secondaryPane = cur.secondaryPane.copy(
                        items = sorted,
                        isLoading = false,
                        accessState = listing.accessState
                    )
                )
            }
        }
    }

    fun analyzeCurrentDirectory(forceRefresh: Boolean = false) {
        analysisJob?.cancel()
        val state = _uiState.value
        val path = state.currentPath
        if (!state.hasAllFilesPermission && !state.isCurrentPathRestricted) return

        analysisJob = viewModelScope.launch {
            val vols = state.volumes.ifEmpty { storageRepo.getStorageVolumes() }
            storageAnalyzer.analyzeDirectory(path, vols, forceRefresh).collect { analysis ->
                if (_uiState.value.currentPath == analysis.path) {
                    _uiState.update { it.copy(storageAnalysis = analysis) }
                }
            }
        }
    }

    fun onUsageSliceClick(slice: DonutSlice) {
        when {
            slice.isSystemVirtual -> emitToast("包含已装 App 本体、/data/data 私有数据及系统分区，无 Root 不可浏览")
            slice.isDirectory && slice.path != null -> navigateTo(slice.path, recordHistory = true)
            !slice.isOthersGroup && slice.node != null -> onFileClicked(slice.node)
            slice.isOthersGroup -> emitToast("下方列表可查看全部 ${slice.othersCount} 个较小项目")
        }
    }

    fun onUsageItemClick(item: StorageUsageItem) {
        when {
            item.isSystemVirtual -> emitToast(
                item.subtitleOverride ?: "包含已装 App 本体、/data/data 私有数据及系统分区，无 Root 不可浏览"
            )
            item.isDirectory -> navigateTo(item.path, recordHistory = true)
            item.node != null -> onFileClicked(item.node)
        }
    }

    fun updateSortConfig(transform: (SortConfig) -> SortConfig) {
        val old = _uiState.value.sortConfig
        val updated = transform(old)
        prefs.saveSortConfig(updated)
        _uiState.update { it.copy(sortConfig = updated) }
        if (old.showHidden != updated.showHidden) {
            val st = _uiState.value
            if (st.isSearchActive && st.isDeepSearch && (st.searchQuery.isNotBlank() || st.searchFilter.isActive)) {
                triggerDeepSearch(st.searchQuery)
            } else {
                refreshCurrentDirectory(forceReload = true)
            }
        } else {
            val st = _uiState.value
            if (st.isSearchActive && st.isDeepSearch && (st.searchQuery.isNotBlank() || st.searchFilter.isActive)) {
                val curHits = st.items
                val q = st.searchQuery
                viewModelScope.launch {
                    val ranked = withContext(Dispatchers.Default) {
                        FastFileSearchEngine.rankSearchResults(curHits, q, updated)
                    }
                    _uiState.update { it.copy(items = ranked) }
                }
            } else {
                viewModelScope.launch {
                    val sorted = withContext(Dispatchers.Default) {
                        preformatDisplayMeta(NaturalSortComparator.sortNodes(rawCurrentItems, updated))
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            items = applyLocalFilter(sorted, cur.searchQuery, cur.isSearchActive && !cur.isDeepSearch),
                            totalItemCount = sorted.size
                        )
                    }
                }
            }
        }
    }

    fun setViewDensity(density: ViewDensity) {
        prefs.saveViewDensity(density)
        _uiState.update { it.copy(viewDensity = density) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.saveThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setThemeStyle(style: AppThemeStyle) {
        prefs.saveThemeStyle(style)
        _uiState.update { it.copy(themeStyle = style) }
    }

    fun openFontStudio() {
        _uiState.update { it.copy(showFontStudioSheet = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val fonts = CustomFontManager.listInstalledFonts(app)
            _uiState.update { it.copy(installedCustomFonts = fonts) }
        }
    }

    fun closeFontStudio() {
        _uiState.update { it.copy(showFontStudioSheet = false) }
    }

    fun setFontPreset(preset: AppFontPreset) {
        val next = _uiState.value.fontConfig.copy(preset = preset)
        prefs.saveFontConfig(next)
        _uiState.update { it.copy(fontConfig = next) }
    }

    fun setFontScale(scale: AppFontScale) {
        val next = _uiState.value.fontConfig.copy(fontScale = scale)
        prefs.saveFontConfig(next)
        _uiState.update { it.copy(fontConfig = next) }
    }

    fun selectCustomFont(item: CustomFontItem) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { CustomFontManager.loadFontFamily(item.filePath) }
            if (loaded == null) {
                _toastEvents.tryEmit("字体文件无法加载，可能已被移除")
                return@launch
            }
            val next = _uiState.value.fontConfig.copy(
                preset = AppFontPreset.CUSTOM,
                customFontPath = item.filePath
            )
            prefs.saveFontConfig(next)
            _uiState.update { it.copy(fontConfig = next) }
            _toastEvents.tryEmit("已切换字体：${item.displayName}")
        }
    }

    fun deleteCustomFont(item: CustomFontItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CustomFontManager.deleteCustomFont(item.filePath) }
            val updatedList = withContext(Dispatchers.IO) { CustomFontManager.listInstalledFonts(app) }
            val cur = _uiState.value.fontConfig
            val nextCfg = if (cur.preset == AppFontPreset.CUSTOM && cur.customFontPath == item.filePath) {
                cur.copy(preset = AppFontPreset.SYSTEM, customFontPath = null).also { prefs.saveFontConfig(it) }
            } else {
                cur
            }
            _uiState.update { it.copy(installedCustomFonts = updatedList, fontConfig = nextCfg) }
            _toastEvents.tryEmit("已移除字体：${item.displayName}")
        }
    }

    fun importCustomFontUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { CustomFontManager.importFontFromUri(app, uri) }
            result.fold(
                onSuccess = { item ->
                    val updatedList = withContext(Dispatchers.IO) { CustomFontManager.listInstalledFonts(app) }
                    val next = _uiState.value.fontConfig.copy(
                        preset = AppFontPreset.CUSTOM,
                        customFontPath = item.filePath
                    )
                    prefs.saveFontConfig(next)
                    _uiState.update { it.copy(installedCustomFonts = updatedList, fontConfig = next) }
                    _toastEvents.tryEmit("已导入并应用字体：${item.displayName}")
                },
                onFailure = { err ->
                    _toastEvents.tryEmit(err.message ?: "字体导入失败")
                }
            )
        }
    }

    fun applyFontFileNode(node: FileNode) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val direct = File(node.path)
                if (direct.isFile && direct.canRead()) {
                    CustomFontManager.importFontFromFile(app, direct)
                } else {
                    val tempFile = File(app.cacheDir, "import_${System.currentTimeMillis()}_${node.name}")
                    try {
                        engine.openInputStream(node.path).getOrThrow().use { input ->
                            tempFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        CustomFontManager.importFontFromFile(app, tempFile)
                    } catch (t: Throwable) {
                        Result.failure(t)
                    } finally {
                        runCatching { tempFile.delete() }
                    }
                }
            }
            result.fold(
                onSuccess = { item ->
                    val updatedList = withContext(Dispatchers.IO) { CustomFontManager.listInstalledFonts(app) }
                    val next = _uiState.value.fontConfig.copy(
                        preset = AppFontPreset.CUSTOM,
                        customFontPath = item.filePath
                    )
                    prefs.saveFontConfig(next)
                    _uiState.update { it.copy(installedCustomFonts = updatedList, fontConfig = next) }
                    _toastEvents.tryEmit("已将「${item.displayName}」设为 Folio 应用字体")
                },
                onFailure = { err ->
                    _toastEvents.tryEmit(err.message ?: "无法应用该字体文件")
                }
            )
        }
    }

    fun setSearchActive(active: Boolean) {
        deepSearchJob?.cancel()
        contentSearchJob?.cancel()
        if (!active) {
            viewModelScope.launch {
                val sorted = withContext(Dispatchers.Default) {
                    preformatDisplayMeta(NaturalSortComparator.sortNodes(rawCurrentItems, _uiState.value.sortConfig))
                }
                _uiState.update {
                    it.copy(
                        isSearchActive = false,
                        searchQuery = "",
                        searchScopeMode = SearchScopeMode.CURRENT_DIR,
                        searchFilter = FileSearchFilter(),
                        contentSearchState = ContentSearchState(),
                        isDeepSearch = false,
                        isSearchingDeep = false,
                        searchIncludeRestricted = false,
                        searchElapsedMs = 0L,
                        searchScannedDirs = 0,
                        searchResultTruncated = false,
                        items = sorted,
                        totalItemCount = sorted.size
                    )
                }
            }
        } else {
            val cur = _uiState.value
            // Default to fast recursive SUBDIRS search on local/SD/Shizuku storage; keep CURRENT_DIR on SAF-only
            val defaultScope = if (!cur.isCurrentPathRestricted || cur.activeBackend == StorageBackend.SHIZUKU) {
                SearchScopeMode.SUBDIRS
            } else {
                SearchScopeMode.CURRENT_DIR
            }
            val canIncludeRestricted = engine.canIncludeRestrictedInSearch(cur.currentPath)
            _uiState.update {
                it.copy(
                    isSearchActive = true,
                    searchScopeMode = defaultScope,
                    isDeepSearch = defaultScope == SearchScopeMode.SUBDIRS,
                    isSearchingDeep = false,
                    canIncludeRestrictedInSearch = canIncludeRestricted,
                    searchElapsedMs = 0L,
                    searchScannedDirs = 0,
                    searchResultTruncated = false,
                    isSplitPaneMode = false,
                    isRecentsMode = false,
                    isTrashMode = false,
                    isVaultMode = false,
                    activeTagView = null,
                    isUsageChartMode = false,
                    selectedPaths = emptySet(),
                    selectionAnchorPath = null,
                    isRangePickMode = false
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        when (_uiState.value.searchScopeMode) {
            SearchScopeMode.CURRENT_DIR -> reapplyLocalSearchAndFilter()
            SearchScopeMode.SUBDIRS -> triggerDeepSearch(query)
            SearchScopeMode.CONTENT_GREP -> triggerContentSearch(query)
        }
    }

    fun selectSearchScope(mode: SearchScopeMode) {
        deepSearchJob?.cancel()
        contentSearchJob?.cancel()
        val canIncludeRestricted = engine.canIncludeRestrictedInSearch(_uiState.value.currentPath)
        _uiState.update {
            it.copy(
                searchScopeMode = mode,
                isDeepSearch = mode == SearchScopeMode.SUBDIRS,
                isSearchingDeep = false,
                canIncludeRestrictedInSearch = canIncludeRestricted,
                searchElapsedMs = 0L,
                searchScannedDirs = 0,
                searchResultTruncated = false
            )
        }
        val q = _uiState.value.searchQuery
        when (mode) {
            SearchScopeMode.CURRENT_DIR -> reapplyLocalSearchAndFilter()
            SearchScopeMode.SUBDIRS -> triggerDeepSearch(q)
            SearchScopeMode.CONTENT_GREP -> triggerContentSearch(q)
        }
    }

    fun toggleSearchIncludeRestricted() {
        val next = !_uiState.value.searchIncludeRestricted
        _uiState.update { it.copy(searchIncludeRestricted = next) }
        if (_uiState.value.searchScopeMode == SearchScopeMode.SUBDIRS) {
            triggerDeepSearch(_uiState.value.searchQuery)
        }
    }

    fun updateSearchFilter(transform: (FileSearchFilter) -> FileSearchFilter) {
        _uiState.update { it.copy(searchFilter = transform(it.searchFilter)) }
        when (_uiState.value.searchScopeMode) {
            SearchScopeMode.CURRENT_DIR -> reapplyLocalSearchAndFilter()
            SearchScopeMode.SUBDIRS -> triggerDeepSearch(_uiState.value.searchQuery)
            SearchScopeMode.CONTENT_GREP -> Unit
        }
    }

    fun toggleContentCaseSensitive() {
        _uiState.update {
            it.copy(contentSearchState = it.contentSearchState.copy(caseSensitive = !it.contentSearchState.caseSensitive))
        }
        if (_uiState.value.searchScopeMode == SearchScopeMode.CONTENT_GREP) {
            triggerContentSearch(_uiState.value.searchQuery)
        }
    }

    fun toggleContentRegex() {
        _uiState.update {
            it.copy(contentSearchState = it.contentSearchState.copy(useRegex = !it.contentSearchState.useRegex))
        }
        if (_uiState.value.searchScopeMode == SearchScopeMode.CONTENT_GREP) {
            triggerContentSearch(_uiState.value.searchQuery)
        }
    }

    private fun reapplyLocalSearchAndFilter() {
        val state = _uiState.value
        viewModelScope.launch {
            val filtered = withContext(Dispatchers.Default) {
                val base = preformatDisplayMeta(NaturalSortComparator.sortNodes(rawCurrentItems, state.sortConfig))
                applyLocalFilter(base, state.searchQuery, true, state.searchFilter, state.tagsByPath)
            }
            _uiState.update { it.copy(items = filtered) }
        }
    }

    private fun triggerDeepSearch(query: String) {
        deepSearchJob?.cancel()
        val trimmed = query.trim()
        val filter = _uiState.value.searchFilter
        if (trimmed.isEmpty() && !filter.isActive) {
            val cfg = _uiState.value.sortConfig
            viewModelScope.launch {
                val sorted = withContext(Dispatchers.Default) {
                    preformatDisplayMeta(NaturalSortComparator.sortNodes(rawCurrentItems, cfg))
                }
                _uiState.update {
                    it.copy(
                        isSearchingDeep = false,
                        searchElapsedMs = 0L,
                        searchScannedDirs = 0,
                        searchResultTruncated = false,
                        items = sorted
                    )
                }
            }
            return
        }
        deepSearchJob = viewModelScope.launch {
            delay(110L)
            val snapshot = _uiState.value
            val currentPath = snapshot.currentPath
            val cfg = snapshot.sortConfig
            val tagsMap = snapshot.tagsByPath
            val activeFilter = snapshot.searchFilter
            val includeRestricted = snapshot.searchIncludeRestricted && snapshot.canIncludeRestrictedInSearch
            _uiState.update { it.copy(isSearchingDeep = true) }

            engine.searchStreaming(
                rootPath = currentPath,
                query = trimmed,
                showHidden = cfg.showHidden,
                filter = activeFilter,
                tagsByPath = tagsMap,
                includeRestrictedApps = includeRestricted,
                maxResults = 500
            ).collect { progress ->
                val ranked = withContext(Dispatchers.Default) {
                    preformatDisplayMeta(
                        FastFileSearchEngine.rankSearchResults(progress.results, trimmed, cfg)
                    )
                }
                _uiState.update { cur ->
                    if (!cur.isSearchActive || cur.searchScopeMode != SearchScopeMode.SUBDIRS) {
                        cur
                    } else {
                        cur.copy(
                            items = ranked,
                            isSearchingDeep = progress.isSearching,
                            searchElapsedMs = progress.elapsedMs,
                            searchScannedDirs = progress.scannedDirs,
                            searchResultTruncated = progress.truncated
                        )
                    }
                }
            }
        }
    }

    private fun triggerContentSearch(query: String) {
        contentSearchJob?.cancel()
        val trimmed = query.trim()
        val curGrep = _uiState.value.contentSearchState
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    isSearchingDeep = false,
                    contentSearchState = curGrep.copy(query = "", isSearching = false, scannedFiles = 0, results = emptyList(), error = null)
                )
            }
            return
        }
        contentSearchJob = viewModelScope.launch {
            delay(260L)
            val rootPath = _uiState.value.currentPath
            val showHidden = _uiState.value.sortConfig.showHidden
            ContentSearchEngine.searchContent(
                rootPath = rootPath,
                query = trimmed,
                showHidden = showHidden,
                caseSensitive = curGrep.caseSensitive,
                useRegex = curGrep.useRegex
            ).collect { progress ->
                _uiState.update {
                    it.copy(
                        isSearchingDeep = progress.isSearching,
                        contentSearchState = progress
                    )
                }
            }
        }
    }

    fun toggleSelect(path: String) {
        val cur = _uiState.value
        if (cur.isRangePickMode && cur.isSelectionMode) {
            selectRangeTo(path)
            return
        }
        _uiState.update { state ->
            val next = state.selectedPaths.toMutableSet()
            val added = next.add(path)
            if (!added) next.remove(path)
            state.copy(
                selectedPaths = next,
                selectionAnchorPath = when {
                    added -> path
                    next.isEmpty() -> null
                    state.selectionAnchorPath == path -> next.lastOrNull()
                    else -> state.selectionAnchorPath
                },
                isRangePickMode = if (next.isEmpty()) false else state.isRangePickMode
            )
        }
    }

    /**
     * Long-press gesture: enters selection mode if idle; if ALREADY in selection mode,
     * instantly selects the contiguous range from the anchor item to [node].
     */
    fun onItemLongClick(node: FileNode) {
        val cur = _uiState.value
        if (!cur.isSelectionMode) {
            toggleSelect(node.path)
        } else {
            selectRangeTo(node.path)
        }
    }

    fun selectRangeTo(targetPath: String) {
        val cur = _uiState.value
        val ordered = cur.items.map { it.path }
        val next = RangeSelectionHelper.selectRangeTo(
            orderedPaths = ordered,
            existingSelection = cur.selectedPaths,
            anchorPath = cur.selectionAnchorPath,
            targetPath = targetPath
        )
        val delta = next.size - cur.selectedPaths.size
        _uiState.update {
            it.copy(
                selectedPaths = next,
                selectionAnchorPath = targetPath,
                isRangePickMode = false
            )
        }
        if (delta > 0) {
            emitToast("区间连选完成，已选 ${next.size} 项")
        }
    }

    fun triggerRangeSelectButton() {
        val cur = _uiState.value
        if (cur.selectedPaths.size >= 2) {
            val ordered = cur.items.map { it.path }
            val filled = RangeSelectionHelper.fillBoundingRange(ordered, cur.selectedPaths)
            val added = filled.size - cur.selectedPaths.size
            _uiState.update {
                it.copy(
                    selectedPaths = filled,
                    isRangePickMode = false
                )
            }
            if (added > 0) {
                emitToast("已自动连选首尾区间，共 ${filled.size} 项")
            } else {
                // Already contiguous -> let user pick a new endpoint to extend range
                _uiState.update { it.copy(isRangePickMode = !it.isRangePickMode) }
                if (!cur.isRangePickMode) {
                    emitToast("请点击新的终点项以扩展连选区间")
                }
            }
        } else if (cur.selectedPaths.size == 1) {
            val nextMode = !cur.isRangePickMode
            _uiState.update { it.copy(isRangePickMode = nextMode) }
            if (nextMode) {
                emitToast("请点击终点文件以连选区间")
            }
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            state.copy(
                selectedPaths = state.items.map { it.path }.toSet(),
                isRangePickMode = false
            )
        }
    }

    fun invertSelection() {
        _uiState.update { state ->
            val all = state.items.map { it.path }.toSet()
            val inverted = all - state.selectedPaths
            state.copy(
                selectedPaths = inverted,
                selectionAnchorPath = inverted.lastOrNull(),
                isRangePickMode = false
            )
        }
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false
            )
        }
    }

    fun getSelectedNodes(): List<FileNode> {
        val selected = _uiState.value.selectedPaths
        return _uiState.value.items.filter { it.path in selected }
    }

    fun copySelected() {
        val nodes = getSelectedNodes()
        if (nodes.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboard = ClipboardState(ClipboardOperation.COPY, nodes),
                selectedPaths = emptySet()
            )
        }
        emitToast("已复制 ${nodes.size} 项，前往目标目录即可粘贴")
    }

    fun cutSelected() {
        val nodes = getSelectedNodes()
        if (nodes.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboard = ClipboardState(ClipboardOperation.MOVE, nodes),
                selectedPaths = emptySet()
            )
        }
        emitToast("已剪切 ${nodes.size} 项，前往目标目录即可粘贴")
    }

    fun clearClipboard() {
        _uiState.update { it.copy(clipboard = null) }
    }

    fun pasteIntoCurrentDir() {
        val clip = _uiState.value.clipboard ?: return
        val destDir = _uiState.value.currentPath
        val opType = if (clip.operation == ClipboardOperation.COPY) TransferOpType.COPY else TransferOpType.MOVE
        _uiState.update { it.copy(clipboard = null) }

        transferManager.executeTransfer(
            type = opType,
            items = clip.items,
            destinationDir = destDir
        ) { succeeded, failed, err ->
            viewModelScope.launch {
                val verb = if (opType == TransferOpType.COPY) "复制" else "移动"
                val msg = if (failed == 0) {
                    "已${verb} $succeeded 项"
                } else {
                    "${verb}完成：$succeeded 成功，$failed 失败${err?.let { " ($it)" }.orEmpty()}"
                }
                emitToast(msg)
                storageAnalyzer.invalidate(destDir)
                clip.items.forEach { storageAnalyzer.invalidate(it.parentPath) }
                refreshCurrentDirectory(forceReload = true)
            }
        }
    }

    fun deleteNodes(nodes: List<FileNode>) {
        if (nodes.isEmpty()) return
        _uiState.update { it.copy(selectedPaths = emptySet()) }
        transferManager.executeTransfer(
            type = TransferOpType.DELETE,
            items = nodes
        ) { succeeded, failed, err ->
            viewModelScope.launch {
                val msg = if (failed == 0) {
                    "已删除 $succeeded 项"
                } else {
                    "删除完成：$succeeded 成功，$failed 失败${err?.let { " ($it)" }.orEmpty()}"
                }
                emitToast(msg)
                nodes.forEach {
                    storageAnalyzer.invalidate(it.parentPath)
                    tagsStore.onPathDeleted(it.path)
                }
                refreshCurrentDirectory(forceReload = true)
                val cur = _uiState.value
                if (cur.isRecentsMode) loadRecentFiles()
                if (cur.isUsageChartMode) {
                    when (cur.analyticsSubTab) {
                        AnalyticsSubTab.LARGE_FILES -> scanLargeFiles()
                        AnalyticsSubTab.DUPLICATES -> scanDuplicateFiles()
                        AnalyticsSubTab.DONUT -> Unit
                    }
                }
            }
        }
    }

    fun cancelActiveTransfer() {
        transferManager.cancelActiveTask()
        emitToast("正在取消传输任务...")
    }

    fun createNewFolder(name: String) {
        val clean = name.trim()
        if (clean.isEmpty() || clean.contains('/')) {
            emitToast("文件夹名称无效")
            return
        }
        val target = PathRouter.resolveChild(_uiState.value.currentPath, clean)
        viewModelScope.launch {
            val res = engine.mkdirs(target)
            if (res.isSuccess) {
                emitToast("已创建文件夹 $clean")
                refreshCurrentDirectory(forceReload = true)
            } else {
                emitToast("创建失败：${res.exceptionOrNull()?.message ?: "无权限"}")
            }
        }
    }

    fun createNewFile(name: String) {
        val clean = name.trim()
        if (clean.isEmpty() || clean.contains('/')) {
            emitToast("文件名称无效")
            return
        }
        val target = PathRouter.resolveChild(_uiState.value.currentPath, clean)
        viewModelScope.launch {
            val res = engine.createFile(target)
            if (res.isSuccess) {
                emitToast("已新建文件 $clean")
                refreshCurrentDirectory(forceReload = true)
            } else {
                emitToast("新建失败：${res.exceptionOrNull()?.message ?: "无权限"}")
            }
        }
    }

    fun renameNode(node: FileNode, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty() || clean == node.name || clean.contains('/')) {
            emitToast("名称无效或未更改")
            return
        }
        viewModelScope.launch {
            val res = engine.rename(node.path, clean)
            if (res.isSuccess) {
                tagsStore.onPathMoved(node.path, PathRouter.resolveChild(node.parentPath, clean))
                _uiState.update { it.copy(selectedPaths = emptySet()) }
                emitToast("已重命名为 $clean")
                refreshCurrentDirectory(forceReload = true)
            } else {
                emitToast("重命名失败：${res.exceptionOrNull()?.message ?: "无权限"}")
            }
        }
    }

    fun togglePinFavorite(path: String, label: String? = null) {
        val norm = PathRouter.normalize(path)
        val current = _uiState.value.customFavorites
        val exists = current.any { it.path == norm }
        val updated = if (exists) {
            current.filterNot { it.path == norm }
        } else {
            val display = label ?: PathRouter.displayNameOf(norm, _uiState.value.volumes)
            (current + FavoriteItem(path = norm, label = display, isBuiltIn = false))
                .sortedBy { it.label.lowercase() }
        }
        prefs.saveCustomFavorites(updated)
        _uiState.update { it.copy(customFavorites = updated) }
        emitToast(if (exists) "已取消固定" else "已固定到侧边收藏夹")
    }

    fun isPinnedFavorite(path: String): Boolean {
        val norm = PathRouter.normalize(path)
        return _uiState.value.customFavorites.any { it.path == norm }
    }

    fun openInspector(node: FileNode) {
        inspectorJob?.cancel()
        _uiState.update {
            it.copy(
                inspectorState = InspectorState(
                    node = node,
                    calculatedSize = if (node.isDirectory) null else node.size,
                    isCalculatingSize = node.isDirectory
                )
            )
        }
        if (node.isDirectory) {
            inspectorJob = viewModelScope.launch {
                val total = engine.calculateSize(node.path)
                _uiState.update { state ->
                    val current = state.inspectorState ?: return@update state
                    if (current.node.path != node.path) state
                    else state.copy(
                        inspectorState = current.copy(
                            calculatedSize = total,
                            isCalculatingSize = false
                        )
                    )
                }
            }
        }
    }

    fun computeInspectorChecksums() {
        val current = _uiState.value.inspectorState ?: return
        if (current.node.isDirectory || current.isCalculatingChecksums) return
        _uiState.update {
            it.copy(inspectorState = current.copy(isCalculatingChecksums = true))
        }
        inspectorJob = viewModelScope.launch {
            val res = engine.computeChecksums(current.node.path)
            _uiState.update { state ->
                val active = state.inspectorState ?: return@update state
                if (active.node.path != current.node.path) state
                else state.copy(
                    inspectorState = active.copy(
                        checksums = res.getOrNull(),
                        isCalculatingChecksums = false
                    )
                )
            }
            if (res.isFailure) {
                emitToast("计算校验和失败：${res.exceptionOrNull()?.message}")
            }
        }
    }

    fun closeInspector() {
        inspectorJob?.cancel()
        _uiState.update { it.copy(inspectorState = null) }
    }

    fun onFileClicked(
        node: FileNode,
        currentScrollIndex: Int = -1,
        contextList: List<FileNode>? = null
    ) {
        if (_uiState.value.isSelectionMode && contextList == null) {
            toggleSelect(node.path)
            return
        }
        if (node.isDirectory) {
            if (currentScrollIndex >= 0) {
                saveScrollIndex(_uiState.value.currentPath, currentScrollIndex)
            }
            navigateTo(node.path, recordHistory = true)
            return
        }
        when {
            node.isImage -> openImageGallery(node, contextList ?: _uiState.value.items)
            node.category == FileCategory.VIDEO || node.category == FileCategory.AUDIO -> {
                when (_uiState.value.mediaOpenBehavior) {
                    MediaOpenBehavior.BUILT_IN -> openMediaPreview(node)
                    MediaOpenBehavior.EXTERNAL -> openExternally(node)
                    MediaOpenBehavior.ASK -> _uiState.update { it.copy(pendingMediaChoiceNode = node) }
                }
            }
            node.category == FileCategory.PDF -> openPdfPreview(node)
            UniversalArchiveEngine.isSupportedArchive(node.name) -> openZipBrowser(node)
            node.isTextPreviewable -> openTextPreview(node)
            else -> openExternally(node)
        }
    }

    fun dismissMediaOpenChoice() {
        _uiState.update { it.copy(pendingMediaChoiceNode = null) }
    }

    fun setMediaOpenBehavior(behavior: MediaOpenBehavior) {
        prefs.saveMediaOpenBehavior(behavior)
        _uiState.update { it.copy(mediaOpenBehavior = behavior) }
        val label = when (behavior) {
            MediaOpenBehavior.ASK -> "每次询问"
            MediaOpenBehavior.BUILT_IN -> "始终使用 Folio 内置播放"
            MediaOpenBehavior.EXTERNAL -> "始终选择其他应用打开"
        }
        emitToast("音视频打开方式：$label")
    }

    fun chooseBuiltInMediaPlayer(node: FileNode, rememberChoice: Boolean) {
        if (rememberChoice) {
            prefs.saveMediaOpenBehavior(MediaOpenBehavior.BUILT_IN)
            _uiState.update { it.copy(mediaOpenBehavior = MediaOpenBehavior.BUILT_IN, pendingMediaChoiceNode = null) }
        } else {
            _uiState.update { it.copy(pendingMediaChoiceNode = null) }
        }
        openMediaPreview(node)
    }

    fun chooseExternalMediaPlayer(node: FileNode, rememberChoice: Boolean) {
        if (rememberChoice) {
            prefs.saveMediaOpenBehavior(MediaOpenBehavior.EXTERNAL)
            _uiState.update { it.copy(mediaOpenBehavior = MediaOpenBehavior.EXTERNAL, pendingMediaChoiceNode = null) }
        } else {
            _uiState.update { it.copy(pendingMediaChoiceNode = null) }
        }
        openExternally(node)
    }

    fun openMediaPreview(node: FileNode) {
        val isVideo = node.category == FileCategory.VIDEO
        val direct = File(node.path)
        if ((node.backend == StorageBackend.LOCAL_POSIX || node.backend == StorageBackend.SD_CARD) && direct.canRead()) {
            _uiState.update {
                it.copy(
                    previewState = PreviewModalState.Media(
                        node = node,
                        title = node.name,
                        isVideo = isVideo,
                        sizeBytes = node.size.coerceAtLeast(0L),
                        resolvedFile = direct,
                        isLoading = false
                    )
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                previewState = PreviewModalState.Media(
                    node = node,
                    title = node.name,
                    isVideo = isVideo,
                    sizeBytes = node.size.coerceAtLeast(0L),
                    isLoading = true
                )
            )
        }
        viewModelScope.launch {
            val res = runCatching { ExternalFileOpener.materializeToTempFile(app, engine, node) }
            _uiState.update {
                it.copy(
                    previewState = PreviewModalState.Media(
                        node = node,
                        title = node.name,
                        isVideo = isVideo,
                        sizeBytes = node.size.coerceAtLeast(0L),
                        resolvedFile = res.getOrNull(),
                        isLoading = false,
                        error = res.exceptionOrNull()?.message
                    )
                )
            }
        }
    }

    fun openExternalMediaUri(uri: Uri, displayName: String, isVideo: Boolean) {
        _uiState.update {
            it.copy(
                previewState = PreviewModalState.Media(
                    node = null,
                    title = displayName.ifBlank { if (isVideo) "视频播放" else "音频播放" },
                    isVideo = isVideo,
                    sizeBytes = 0L,
                    externalUri = uri,
                    isLoading = false
                )
            )
        }
    }

    fun dismissChangelogDialog() {
        prefs.saveLastSeenVersionCode(BuildConfig.VERSION_CODE)
        _uiState.update { it.copy(changelogDialogNotes = null, changelogShowFullHistory = false) }
    }

    fun openChangelogHistory() {
        _uiState.update {
            it.copy(
                changelogDialogNotes = FolioChangelog.allReleases,
                changelogShowFullHistory = true
            )
        }
    }

    fun openImageGallery(target: FileNode, sourceList: List<FileNode>) {
        val images = sourceList.filter { it.isImage }.ifEmpty { listOf(target) }
        val idx = images.indexOfFirst { it.path == target.path }.coerceAtLeast(0)
        _uiState.update {
            it.copy(
                previewState = PreviewModalState.ImageGallery(
                    nodes = images,
                    initialIndex = idx
                )
            )
        }
        ensureImageLoaded(images[idx])
    }

    fun ensureImageLoaded(node: FileNode) {
        val current = _uiState.value.previewState as? PreviewModalState.ImageGallery ?: return
        if (current.resolvedFiles.containsKey(node.path) || node.path in current.loadingPaths) return
        _uiState.update { state ->
            val gallery = state.previewState as? PreviewModalState.ImageGallery ?: return@update state
            state.copy(previewState = gallery.copy(loadingPaths = gallery.loadingPaths + node.path))
        }
        viewModelScope.launch {
            val res = runCatching { ExternalFileOpener.materializeToTempFile(app, engine, node) }
            _uiState.update { state ->
                val gallery = state.previewState as? PreviewModalState.ImageGallery ?: return@update state
                val nextLoading = gallery.loadingPaths - node.path
                val file = res.getOrNull()
                val err = res.exceptionOrNull()?.message
                state.copy(
                    previewState = gallery.copy(
                        resolvedFiles = if (file != null) gallery.resolvedFiles + (node.path to file) else gallery.resolvedFiles,
                        loadingPaths = nextLoading,
                        errors = if (err != null) gallery.errors + (node.path to err) else gallery.errors
                    )
                )
            }
        }
    }

    fun openPdfPreview(node: FileNode) {
        _uiState.update {
            it.copy(
                previewState = PreviewModalState.Pdf(
                    node = node,
                    title = node.name,
                    sizeBytes = node.size.coerceAtLeast(0L),
                    resolvedFile = null,
                    isLoading = true
                )
            )
        }
        viewModelScope.launch {
            val res = runCatching { ExternalFileOpener.materializeToTempFile(app, engine, node) }
            _uiState.update {
                it.copy(
                    previewState = PreviewModalState.Pdf(
                        node = node,
                        title = node.name,
                        sizeBytes = node.size.coerceAtLeast(0L),
                        resolvedFile = res.getOrNull(),
                        isLoading = false,
                        error = res.exceptionOrNull()?.message
                    )
                )
            }
        }
    }

    fun openTextPreview(node: FileNode) {
        val editableLimitBytes = 2L * 1024L * 1024L
        val canLoadFullForEdit = node.size in 0L..editableLimitBytes
        val initialChunkSize = if (canLoadFullForEdit) editableLimitBytes.toInt() else 128 * 1024

        _uiState.update {
            it.copy(
                previewState = PreviewModalState.Text(
                    node = node,
                    title = node.name,
                    content = "",
                    loadedBytes = 0L,
                    totalBytes = node.size.coerceAtLeast(0L),
                    hasMore = false,
                    isLoading = true,
                    isEditable = false
                )
            )
        }
        viewModelScope.launch {
            val res = engine.readTextChunk(node.path, offset = 0L, maxBytes = initialChunkSize)
            res.fold(
                onSuccess = { chunk ->
                    _uiState.update {
                        it.copy(
                            previewState = PreviewModalState.Text(
                                node = node,
                                title = node.name,
                                content = chunk.text,
                                loadedBytes = chunk.nextOffset,
                                totalBytes = chunk.totalBytes,
                                hasMore = chunk.hasMore,
                                isLoading = false,
                                isEditable = !chunk.hasMore && chunk.totalBytes <= editableLimitBytes
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            previewState = PreviewModalState.Text(
                                node = node,
                                title = node.name,
                                content = "",
                                loadedBytes = 0L,
                                totalBytes = 0L,
                                hasMore = false,
                                isLoading = false,
                                isEditable = false,
                                error = err.message ?: "无法读取文件"
                            )
                        )
                    }
                }
            )
        }
    }

    fun saveTextFile(node: FileNode, newText: String) {
        val current = _uiState.value.previewState as? PreviewModalState.Text
        if (current != null) {
            _uiState.update { it.copy(previewState = current.copy(isSaving = true)) }
        }
        viewModelScope.launch {
            val bytes = newText.toByteArray(StandardCharsets.UTF_8)
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    engine.openOutputStream(node.path).getOrThrow().use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                }
            }
            res.fold(
                onSuccess = {
                    engine.invalidateCache(node.path)
                    storageAnalyzer.invalidate(node.parentPath)
                    _uiState.update { state ->
                        val active = state.previewState as? PreviewModalState.Text
                        if (active != null && active.node?.path == node.path) {
                            state.copy(
                                previewState = active.copy(
                                    content = newText,
                                    loadedBytes = bytes.size.toLong(),
                                    totalBytes = bytes.size.toLong(),
                                    isSaving = false
                                )
                            )
                        } else {
                            state
                        }
                    }
                    emitToast("已保存 ${node.name}")
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        val active = state.previewState as? PreviewModalState.Text
                        if (active != null) state.copy(previewState = active.copy(isSaving = false)) else state
                    }
                    emitToast("保存失败：${err.message ?: "无写入权限"}")
                }
            )
        }
    }

    fun loadMoreTextPreview() {
        val current = _uiState.value.previewState as? PreviewModalState.Text ?: return
        val node = current.node ?: return
        if (current.isLoading || !current.hasMore) return
        _uiState.update { it.copy(previewState = current.copy(isLoading = true)) }
        viewModelScope.launch {
            val res = engine.readTextChunk(node.path, offset = current.loadedBytes, maxBytes = 128 * 1024)
            res.fold(
                onSuccess = { chunk ->
                    _uiState.update {
                        it.copy(
                            previewState = current.copy(
                                content = current.content + chunk.text,
                                loadedBytes = chunk.nextOffset,
                                totalBytes = chunk.totalBytes,
                                hasMore = chunk.hasMore,
                                isLoading = false
                            )
                        )
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(previewState = current.copy(isLoading = false)) }
                    emitToast("加载更多内容失败")
                }
            )
        }
    }

    fun closePreview() {
        val cur = _uiState.value.previewState
        _uiState.update { it.copy(previewState = PreviewModalState.None) }
        if (cur is PreviewModalState.Pdf && cur.isEphemeralTemp) {
            cur.resolvedFile?.let { tmp ->
                viewModelScope.launch(Dispatchers.IO) { runCatching { tmp.delete() } }
            }
        } else if (cur is PreviewModalState.Media && cur.isEphemeralTemp) {
            cur.resolvedFile?.let { tmp ->
                viewModelScope.launch(Dispatchers.IO) { runCatching { tmp.delete() } }
            }
        }
    }

    // --- Zero-Disk-Residue ZIP / 7z / RAR Browser / Extract / Encrypted Pack ---

    fun dismissArchivePasswordPrompt() {
        pendingPasswordAction = null
        _uiState.update { it.copy(pendingArchivePasswordPrompt = null) }
    }

    fun submitArchivePassword(password: String) {
        val action = pendingPasswordAction ?: return
        _uiState.update { it.copy(pendingArchivePasswordPrompt = null) }
        when (action) {
            is PendingPasswordAction.Browse -> openZipBrowser(action.node, password = password)
            is PendingPasswordAction.OpenEntry -> {
                _uiState.update { s -> s.copy(zipBrowserState = s.zipBrowserState?.copy(password = password)) }
                onZipEntryClick(action.item)
            }
            is PendingPasswordAction.ExtractActive -> {
                _uiState.update { s -> s.copy(zipBrowserState = s.zipBrowserState?.copy(password = password)) }
                extractActiveZip(action.onlySelected, passwordOverride = password)
            }
            is PendingPasswordAction.ExtractDirect -> extractZipNodeDirect(action.node, password = password)
        }
    }

    private fun promptForArchivePassword(
        archiveName: String,
        action: PendingPasswordAction,
        error: String? = null
    ) {
        pendingPasswordAction = action
        _uiState.update {
            it.copy(
                pendingArchivePasswordPrompt = ArchivePasswordPromptState(
                    archiveName = archiveName,
                    error = error
                )
            )
        }
    }

    fun openZipBrowser(node: FileNode, password: String? = null) {
        zipJob?.cancel()
        _uiState.update {
            it.copy(
                zipBrowserState = ZipBrowserUiState(
                    sourceNode = node,
                    password = password,
                    isLoading = true
                )
            )
        }
        zipJob = viewModelScope.launch {
            val zipFileRes = runCatching {
                val direct = File(node.path)
                if ((node.backend == StorageBackend.LOCAL_POSIX || node.backend == StorageBackend.SD_CARD) && direct.canRead()) {
                    direct
                } else {
                    val dir = zipEphemeralDir.apply { mkdirs() }
                    val staged = File(dir, "src_${node.path.hashCode().toUInt()}_${node.name}")
                    engine.openInputStream(node.path).getOrThrow().use { input ->
                        staged.outputStream().use { out -> input.copyTo(out, 256 * 1024) }
                    }
                    staged
                }
            }
            val zipFile = zipFileRes.getOrElse { err ->
                _uiState.update { s ->
                    s.copy(zipBrowserState = s.zipBrowserState?.copy(isLoading = false, error = "无法打开压缩包：${err.message}"))
                }
                return@launch
            }
            val indexed = UniversalArchiveEngine.indexArchive(zipFile, password = password)
            indexed.fold(
                onSuccess = { index ->
                    val rootItems = UniversalArchiveEngine.listVirtualDirectory(index, "")
                    _uiState.update { s ->
                        s.copy(
                            zipBrowserState = ZipBrowserUiState(
                                sourceNode = node,
                                resolvedZipFilePath = zipFile.absolutePath,
                                password = password,
                                index = index,
                                currentSubPath = "",
                                visibleItems = rootItems,
                                isLoading = false
                            )
                        )
                    }
                },
                onFailure = { err ->
                    if (err is ArchivePasswordRequiredException) {
                        _uiState.update { it.copy(zipBrowserState = null) }
                        promptForArchivePassword(
                            archiveName = node.name,
                            action = PendingPasswordAction.Browse(node),
                            error = if (err.wrongPassword) err.message else null
                        )
                    } else {
                        _uiState.update { s ->
                            s.copy(zipBrowserState = s.zipBrowserState?.copy(isLoading = false, error = "解析压缩包失败：${err.message}"))
                        }
                    }
                }
            )
        }
    }

    fun navigateZipSubPath(subPath: String) {
        val zipState = _uiState.value.zipBrowserState ?: return
        val index = zipState.index ?: return
        val visible = UniversalArchiveEngine.listVirtualDirectory(index, subPath)
        _uiState.update {
            it.copy(
                zipBrowserState = zipState.copy(
                    currentSubPath = subPath,
                    visibleItems = visible,
                    selectedEntryPaths = emptySet()
                )
            )
        }
    }

    fun toggleZipEntrySelection(entryPath: String) {
        val zipState = _uiState.value.zipBrowserState ?: return
        val next = zipState.selectedEntryPaths.toMutableSet()
        if (!next.add(entryPath)) next.remove(entryPath)
        _uiState.update { it.copy(zipBrowserState = zipState.copy(selectedEntryPaths = next)) }
    }

    fun onZipEntryClick(item: ZipVirtualItem) {
        val zipState = _uiState.value.zipBrowserState ?: return
        if (zipState.selectedEntryPaths.isNotEmpty()) {
            toggleZipEntrySelection(item.entryPath)
            return
        }
        if (item.isDirectory) {
            navigateZipSubPath(item.entryPath)
            return
        }
        if (item.isEncrypted && zipState.password.isNullOrEmpty()) {
            promptForArchivePassword(
                archiveName = zipState.sourceNode.name,
                action = PendingPasswordAction.OpenEntry(item)
            )
            return
        }
        val zipPath = zipState.resolvedZipFilePath ?: return
        val charset = zipState.index?.charsetName ?: StandardCharsets.UTF_8.name()
        val zipFile = File(zipPath)
        val pwd = zipState.password

        when {
            item.isImage -> {
                viewModelScope.launch {
                    val res = UniversalArchiveEngine.readEntryBytesInMemory(
                        file = zipFile,
                        charsetName = charset,
                        entryPath = item.entryPath,
                        maxBytes = 12 * 1024 * 1024,
                        password = pwd
                    )
                    res.fold(
                        onSuccess = { bytes ->
                            _uiState.update {
                                it.copy(
                                    previewState = PreviewModalState.InMemoryImage(
                                        title = item.name,
                                        bytes = bytes,
                                        sizeBytes = item.uncompressedSize.coerceAtLeast(bytes.size.toLong()),
                                        sourceLabel = "${zipState.index?.formatLabel ?: "压缩包"} 内存预览"
                                    )
                                )
                            }
                        },
                        onFailure = { err ->
                            if (err is ArchivePasswordRequiredException) {
                                promptForArchivePassword(
                                    archiveName = zipState.sourceNode.name,
                                    action = PendingPasswordAction.OpenEntry(item),
                                    error = if (err.wrongPassword) err.message else null
                                )
                            } else {
                                emitToast("读取压缩包图片失败：${err.message}")
                            }
                        }
                    )
                }
            }
            item.isTextPreviewable -> {
                _uiState.update {
                    it.copy(
                        previewState = PreviewModalState.Text(
                            node = null,
                            title = item.name,
                            content = "",
                            loadedBytes = 0L,
                            totalBytes = item.uncompressedSize.coerceAtLeast(0L),
                            hasMore = false,
                            isLoading = true,
                            isEditable = false
                        )
                    )
                }
                viewModelScope.launch {
                    val res = UniversalArchiveEngine.readEntryTextInMemory(zipFile, charset, item.entryPath, password = pwd)
                    res.fold(
                        onSuccess = { chunk ->
                            _uiState.update {
                                it.copy(
                                    previewState = PreviewModalState.Text(
                                        node = null,
                                        title = item.name,
                                        content = chunk.text,
                                        loadedBytes = chunk.nextOffset,
                                        totalBytes = chunk.totalBytes,
                                        hasMore = false,
                                        isLoading = false,
                                        isEditable = false
                                    )
                                )
                            }
                        },
                        onFailure = { err ->
                            if (err is ArchivePasswordRequiredException) {
                                _uiState.update { it.copy(previewState = PreviewModalState.None) }
                                promptForArchivePassword(
                                    archiveName = zipState.sourceNode.name,
                                    action = PendingPasswordAction.OpenEntry(item),
                                    error = if (err.wrongPassword) err.message else null
                                )
                            } else {
                                _uiState.update {
                                    it.copy(
                                        previewState = PreviewModalState.Text(
                                            node = null,
                                            title = item.name,
                                            content = "",
                                            loadedBytes = 0L,
                                            totalBytes = 0L,
                                            hasMore = false,
                                            isLoading = false,
                                            isEditable = false,
                                            error = err.message ?: "读取失败"
                                        )
                                    )
                                }
                            }
                        }
                    )
                }
            }
            item.isPdf -> {
                _uiState.update {
                    it.copy(
                        previewState = PreviewModalState.Pdf(
                            node = null,
                            title = item.name,
                            sizeBytes = item.uncompressedSize.coerceAtLeast(0L),
                            resolvedFile = null,
                            isLoading = true,
                            isEphemeralTemp = true
                        )
                    )
                }
                viewModelScope.launch {
                    val res = UniversalArchiveEngine.extractSingleEntryEphemeral(zipFile, charset, item.entryPath, zipEphemeralDir, password = pwd)
                    val err = res.exceptionOrNull()
                    if (err is ArchivePasswordRequiredException) {
                        _uiState.update { it.copy(previewState = PreviewModalState.None) }
                        promptForArchivePassword(
                            archiveName = zipState.sourceNode.name,
                            action = PendingPasswordAction.OpenEntry(item),
                            error = if (err.wrongPassword) err.message else null
                        )
                    } else {
                        _uiState.update {
                            it.copy(
                                previewState = PreviewModalState.Pdf(
                                    node = null,
                                    title = item.name,
                                    sizeBytes = item.uncompressedSize.coerceAtLeast(0L),
                                    resolvedFile = res.getOrNull(),
                                    isLoading = false,
                                    isEphemeralTemp = true,
                                    error = err?.message
                                )
                            )
                        }
                    }
                }
            }
            else -> emitToast("此格式暂不支持免解压预览，请先勾选并解压后查看")
        }
    }

    fun extractActiveZip(onlySelected: Boolean, passwordOverride: String? = null) {
        val zipState = _uiState.value.zipBrowserState ?: return
        val zipPath = zipState.resolvedZipFilePath ?: return
        val charset = zipState.index?.charsetName
        val prefixes = if (onlySelected) zipState.selectedEntryPaths.takeIf { it.isNotEmpty() } else null
        val parentDir = zipState.sourceNode.parentPath.ifBlank { _uiState.value.currentPath }
        val baseFolderName = UniversalArchiveEngine.stripArchiveExtension(zipState.sourceNode.name)
        extractZipToFolder(
            zipFile = File(zipPath),
            parentDir = parentDir,
            folderName = baseFolderName,
            charsetName = charset,
            onlyPrefixes = prefixes,
            password = passwordOverride ?: zipState.password,
            archiveDisplayName = zipState.sourceNode.name,
            retryAction = PendingPasswordAction.ExtractActive(onlySelected)
        )
    }

    fun extractZipNodeDirect(node: FileNode, password: String? = null) {
        val rawParent = node.parentPath.ifBlank { _uiState.value.currentPath }
        val baseFolderName = UniversalArchiveEngine.stripArchiveExtension(node.name)
        viewModelScope.launch {
            var ephemeralStaged: File? = null
            val zipFile = runCatching {
                val direct = File(node.path)
                if ((node.backend == StorageBackend.LOCAL_POSIX || node.backend == StorageBackend.SD_CARD) && direct.canRead()) {
                    direct
                } else {
                    val dir = zipEphemeralDir.apply { mkdirs() }
                    val staged = File(dir, "direct_${node.path.hashCode().toUInt()}_${node.name}")
                    engine.openInputStream(node.path).getOrThrow().use { input ->
                        staged.outputStream().use { out -> input.copyTo(out, 256 * 1024) }
                    }
                    ephemeralStaged = staged
                    staged
                }
            }.getOrNull()
            if (zipFile == null) {
                emitToast("无法读取压缩包文件")
                return@launch
            }
            extractZipToFolder(
                zipFile = zipFile,
                parentDir = rawParent,
                folderName = baseFolderName,
                charsetName = null,
                onlyPrefixes = null,
                password = password,
                archiveDisplayName = node.name,
                retryAction = PendingPasswordAction.ExtractDirect(node),
                deleteSourceAfter = ephemeralStaged
            )
        }
    }

    private fun extractZipToFolder(
        zipFile: File,
        parentDir: String,
        folderName: String,
        charsetName: String?,
        onlyPrefixes: Set<String>?,
        password: String?,
        archiveDisplayName: String,
        retryAction: PendingPasswordAction,
        deleteSourceAfter: File? = null
    ) {
        val allowedRoots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        val resolvedParent = if (PathRouter.isRestrictedAndroidPath(parentDir, allowedRoots)) {
            PathRouter.resolveChild(storageRepo.getPrimaryRootPath(), "Download")
        } else {
            parentDir
        }
        val fellBackToDownload = resolvedParent != parentDir

        _uiState.update { s ->
            s.copy(
                zipBrowserState = s.zipBrowserState?.copy(
                    isExtracting = true,
                    extractProgressText = "正在解压..."
                )
            )
        }
        viewModelScope.launch {
            try {
                val existing = engine.listDirectory(resolvedParent, showHidden = true).items.map { it.name }.toSet()
                val uniqueFolder = PathRouter.generateNonConflictingName(existing, folderName, isDirectory = true)
                val destDir = File(PathRouter.resolveChild(resolvedParent, uniqueFolder))
                var lastUiMs = 0L
                val res = UniversalArchiveEngine.extractArchive(
                    file = zipFile,
                    destDir = destDir,
                    charsetName = charsetName,
                    onlyEntryPrefixes = onlyPrefixes,
                    password = password
                ) { count, name ->
                    val now = System.currentTimeMillis()
                    if (now - lastUiMs >= 120L) {
                        lastUiMs = now
                        _uiState.update { s ->
                            s.copy(
                                zipBrowserState = s.zipBrowserState?.copy(
                                    extractProgressText = "已解压 $count 个 · $name"
                                )
                            )
                        }
                    }
                }
                _uiState.update { s ->
                    s.copy(
                        zipBrowserState = s.zipBrowserState?.copy(
                            isExtracting = false,
                            extractProgressText = null,
                            selectedEntryPaths = emptySet()
                        )
                    )
                }
                res.fold(
                    onSuccess = { count ->
                        engine.invalidateCache(resolvedParent)
                        storageAnalyzer.invalidate(resolvedParent)
                        val destLabel = if (fellBackToDownload) "Download/$uniqueFolder" else uniqueFolder
                        emitToast("已解压 $count 个文件到「$destLabel」")
                        refreshCurrentDirectory(forceReload = true)
                    },
                    onFailure = { err ->
                        runCatching { if (destDir.exists() && destDir.list()?.isEmpty() == true) destDir.delete() }
                        if (err is ArchivePasswordRequiredException) {
                            promptForArchivePassword(
                                archiveName = archiveDisplayName,
                                action = retryAction,
                                error = if (err.wrongPassword) err.message else null
                            )
                        } else {
                            emitToast("解压失败：${err.message ?: "请检查存储权限"}")
                        }
                    }
                )
            } finally {
                deleteSourceAfter?.let { tmp ->
                    withContext(Dispatchers.IO) { runCatching { tmp.delete() } }
                }
            }
        }
    }

    fun compressNodesToZip(
        nodes: List<FileNode>,
        desiredArchiveName: String,
        password: String? = null,
        encryptionMode: ZipEncryptionMode = ZipEncryptionMode.NONE
    ) {
        if (nodes.isEmpty()) return
        val allowedRoots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
        val currentDir = _uiState.value.currentPath
        val destDir = if (PathRouter.isRestrictedAndroidPath(currentDir, allowedRoots)) {
            PathRouter.resolveChild(storageRepo.getPrimaryRootPath(), "Download")
        } else {
            currentDir
        }
        val fellBackToDownload = destDir != currentDir
        val cleanName = desiredArchiveName.trim().let {
            if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip"
        }
        if (cleanName == ".zip" || cleanName.contains('/')) {
            emitToast("压缩包文件名无效")
            return
        }
        val isEncrypted = !password.isNullOrEmpty() && encryptionMode != ZipEncryptionMode.NONE
        _uiState.update { it.copy(selectedPaths = emptySet()) }
        emitToast(if (isEncrypted) "正在后台加密打包 $cleanName (${encryptionMode.label.substringBefore('（')})..." else "正在后台打包 $cleanName ...")
        viewModelScope.launch {
            val existing = engine.listDirectory(destDir, showHidden = true).items.map { it.name }.toSet()
            val finalName = PathRouter.generateNonConflictingName(existing, cleanName, isDirectory = false)
            val outputZip = File(PathRouter.resolveChild(destDir, finalName))
            val res = ZipArchiveEngine.compressToZip(
                engine = engine,
                sourceNodes = nodes,
                outputZipFile = outputZip,
                password = password,
                encryptionMode = encryptionMode
            )
            res.fold(
                onSuccess = { file ->
                    engine.invalidateCache(destDir)
                    storageAnalyzer.invalidate(destDir)
                    val where = if (fellBackToDownload) "Download/${file.name}" else file.name
                    val encTag = if (isEncrypted) " · 已加密" else ""
                    emitToast("已打包 $where (${FileFormatters.formatSize(file.length())}$encTag)")
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err ->
                    emitToast("打包失败：${err.message ?: "无写入权限"}")
                }
            )
        }
    }

    fun closeZipBrowser() {
        zipJob?.cancel()
        _uiState.update { it.copy(zipBrowserState = null) }
        // Immediately wipe any ephemeral cache so zero disk space remains occupied after browsing!
        viewModelScope.launch(Dispatchers.IO) {
            cleanupZipEphemeralCache()
        }
    }

    private fun cleanupZipEphemeralCache() {
        runCatching {
            val dir = zipEphemeralDir
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    // --- Local AES-256 Privacy Vault ---

    fun setVaultMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                isVaultMode = enabled,
                isRecentsMode = if (enabled) false else it.isRecentsMode,
                isUsageChartMode = if (enabled) false else it.isUsageChartMode,
                isTrashMode = if (enabled) false else it.isTrashMode,
                isSplitPaneMode = if (enabled) false else it.isSplitPaneMode,
                activeTagView = if (enabled) null else it.activeTagView,
                isSearchActive = if (enabled) false else it.isSearchActive,
                selectedPaths = emptySet(),
                selectionAnchorPath = null,
                isRangePickMode = false
            )
        }
    }

    fun setupVault(pin: String, enableBiometric: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultState = it.vaultState.copy(isBusy = true, error = null)) }
            val res = vaultManager.setupNewVault(pin, enableBiometric)
            res.fold(
                onSuccess = {
                    emitToast("隐私保险箱已创建并解锁")
                    flushPendingVaultImports()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(vaultState = it.vaultState.copy(isBusy = false, error = err.message)) }
                }
            )
        }
    }

    fun unlockVaultWithPin(pin: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultState = it.vaultState.copy(isBusy = true, error = null)) }
            val res = vaultManager.unlockWithPin(pin)
            res.fold(
                onSuccess = { flushPendingVaultImports() },
                onFailure = { err ->
                    _uiState.update { it.copy(vaultState = it.vaultState.copy(isBusy = false, error = err.message ?: "密码错误")) }
                }
            )
        }
    }

    fun unlockVaultWithBiometric() {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultState = it.vaultState.copy(isBusy = true, error = null)) }
            val res = vaultManager.unlockWithBiometric()
            res.fold(
                onSuccess = { flushPendingVaultImports() },
                onFailure = { err ->
                    _uiState.update { it.copy(vaultState = it.vaultState.copy(isBusy = false, error = err.message ?: "生物识别解密失败")) }
                }
            )
        }
    }

    fun lockVault() {
        pendingVaultImportNodes = emptyList()
        if (_uiState.value.isVaultMode && _uiState.value.previewState !is PreviewModalState.None) {
            closePreview()
        }
        vaultManager.lock()
    }

    fun setVaultBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val res = vaultManager.setBiometricEnabled(enabled)
            if (res.isSuccess) {
                emitToast(if (enabled) "已开启指纹/面容解锁" else "已关闭生物识别解锁")
            } else {
                emitToast("设置失败：${res.exceptionOrNull()?.message}")
            }
        }
    }

    fun changeVaultPin(oldPin: String, newPin: String) {
        viewModelScope.launch {
            val res = vaultManager.changePin(oldPin, newPin)
            if (res.isSuccess) {
                emitToast("保险箱密码已更新")
            } else {
                emitToast("修改失败：${res.exceptionOrNull()?.message}")
            }
        }
    }

    fun moveNodesToVault(nodes: List<FileNode>) {
        val filesOnly = nodes.filterNot { it.isDirectory }
        if (filesOnly.isEmpty()) {
            emitToast("保险箱当前支持加密文件（不支持直接加密整个文件夹）")
            return
        }
        if (!vaultManager.isUnlocked()) {
            pendingVaultImportNodes = filesOnly
            setVaultMode(true)
            emitToast("请先解锁或创建隐私保险箱，解锁后将自动加密移入 ${filesOnly.size} 个文件")
            return
        }
        executeVaultImport(filesOnly)
    }

    private fun flushPendingVaultImports() {
        val pending = pendingVaultImportNodes
        if (pending.isNotEmpty()) {
            pendingVaultImportNodes = emptyList()
            executeVaultImport(pending)
        }
    }

    private fun executeVaultImport(files: List<FileNode>) {
        clearSelection()
        viewModelScope.launch {
            emitToast("正在使用 AES-256 加密 ${files.size} 个文件...")
            val res = vaultManager.importFiles(engine, files, deleteOriginals = true)
            res.fold(
                onSuccess = { count ->
                    files.forEach {
                        engine.invalidateCache(it.parentPath)
                        storageAnalyzer.invalidate(it.parentPath)
                        tagsStore.onPathDeleted(it.path)
                    }
                    emitToast("已加密移入保险箱（$count 个文件，原文件已安全移除）")
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err ->
                    emitToast("移入保险箱失败：${err.message}")
                }
            )
        }
    }

    fun openVaultEntry(entry: VaultEntry) {
        when {
            entry.isImage -> {
                viewModelScope.launch {
                    val res = vaultManager.decryptToMemory(entry, maxBytes = 16 * 1024 * 1024)
                    res.fold(
                        onSuccess = { bytes ->
                            _uiState.update {
                                it.copy(
                                    previewState = PreviewModalState.InMemoryImage(
                                        title = entry.originalName,
                                        bytes = bytes,
                                        sizeBytes = entry.sizeBytes,
                                        sourceLabel = "保险箱纯内存解密"
                                    )
                                )
                            }
                        },
                        onFailure = { emitToast("解密预览失败：${it.message}") }
                    )
                }
            }
            entry.isTextPreviewable -> {
                _uiState.update {
                    it.copy(
                        previewState = PreviewModalState.Text(
                            node = null,
                            title = entry.originalName,
                            content = "",
                            loadedBytes = 0L,
                            totalBytes = entry.sizeBytes,
                            hasMore = false,
                            isLoading = true,
                            isEditable = false
                        )
                    )
                }
                viewModelScope.launch {
                    val res = vaultManager.decryptToMemory(entry, maxBytes = 2 * 1024 * 1024)
                    res.fold(
                        onSuccess = { bytes ->
                            val txt = ZipArchiveEngine.decodeTextAutoUtf8OrGbk(bytes)
                            _uiState.update {
                                it.copy(
                                    previewState = PreviewModalState.Text(
                                        node = null,
                                        title = entry.originalName,
                                        content = txt,
                                        loadedBytes = bytes.size.toLong(),
                                        totalBytes = entry.sizeBytes,
                                        hasMore = false,
                                        isLoading = false,
                                        isEditable = false
                                    )
                                )
                            }
                        },
                        onFailure = { err ->
                            _uiState.update {
                                it.copy(
                                    previewState = PreviewModalState.Text(
                                        node = null,
                                        title = entry.originalName,
                                        content = "",
                                        loadedBytes = 0L,
                                        totalBytes = 0L,
                                        hasMore = false,
                                        isLoading = false,
                                        error = err.message
                                    )
                                )
                            }
                        }
                    )
                }
            }
            entry.isPdf -> {
                _uiState.update {
                    it.copy(
                        previewState = PreviewModalState.Pdf(
                            node = null,
                            title = entry.originalName,
                            sizeBytes = entry.sizeBytes,
                            resolvedFile = null,
                            isLoading = true,
                            isEphemeralTemp = true
                        )
                    )
                }
                viewModelScope.launch {
                    val res = vaultManager.decryptToEphemeralFile(entry)
                    _uiState.update {
                        it.copy(
                            previewState = PreviewModalState.Pdf(
                                node = null,
                                title = entry.originalName,
                                sizeBytes = entry.sizeBytes,
                                resolvedFile = res.getOrNull(),
                                isLoading = false,
                                isEphemeralTemp = true,
                                error = res.exceptionOrNull()?.message
                            )
                        )
                    }
                }
            }
            entry.category == FileCategory.VIDEO || entry.category == FileCategory.AUDIO -> {
                val isVid = entry.category == FileCategory.VIDEO
                _uiState.update {
                    it.copy(
                        previewState = PreviewModalState.Media(
                            node = null,
                            title = entry.originalName,
                            isVideo = isVid,
                            sizeBytes = entry.sizeBytes,
                            isLoading = true,
                            isEphemeralTemp = true
                        )
                    )
                }
                viewModelScope.launch {
                    val res = vaultManager.decryptToEphemeralFile(entry)
                    _uiState.update {
                        it.copy(
                            previewState = PreviewModalState.Media(
                                node = null,
                                title = entry.originalName,
                                isVideo = isVid,
                                sizeBytes = entry.sizeBytes,
                                resolvedFile = res.getOrNull(),
                                isLoading = false,
                                isEphemeralTemp = true,
                                error = res.exceptionOrNull()?.message
                            )
                        )
                    }
                }
            }
            else -> emitToast("此格式暂不支持内存预览，请先点击右侧「移出」解密后打开")
        }
    }

    fun restoreVaultEntries(entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        val fallback = File(PathRouter.resolveChild(storageRepo.getPrimaryRootPath(), "Download/VaultRestored"))
        viewModelScope.launch {
            val res = vaultManager.exportAndRestore(entries, fallback)
            res.fold(
                onSuccess = { count ->
                    emitToast("已解密还原 $count 个文件到原目录")
                    refreshCurrentDirectory(forceReload = true)
                },
                onFailure = { err -> emitToast("还原失败：${err.message}") }
            )
        }
    }

    fun permanentlyDeleteVaultEntries(entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            val res = vaultManager.permanentlyDelete(entries)
            res.fold(
                onSuccess = { count -> emitToast("已彻底销毁 $count 个加密文件") },
                onFailure = { err -> emitToast("销毁失败：${err.message}") }
            )
        }
    }

    // --- Photo EXIF Inspector & Lossless Privacy Scrubber ---

    fun openPhotoExif(node: FileNode) {
        _uiState.update { it.copy(photoExifState = PhotoExifSheetState(node = node, isLoading = true)) }
        viewModelScope.launch {
            val fileRes = runCatching { ExternalFileOpener.materializeToTempFile(app, engine, node) }
            val file = fileRes.getOrElse { err ->
                _uiState.update {
                    it.copy(photoExifState = PhotoExifSheetState(node = node, isLoading = false, error = "无法读取图片：${err.message}"))
                }
                return@launch
            }
            val exifRes = PhotoExifHelper.readExif(file)
            _uiState.update {
                it.copy(
                    photoExifState = PhotoExifSheetState(
                        node = node,
                        isLoading = false,
                        info = exifRes.getOrNull(),
                        error = exifRes.exceptionOrNull()?.message
                    )
                )
            }
        }
    }

    fun closePhotoExif() {
        _uiState.update { it.copy(photoExifState = null) }
    }

    fun exportCleanPhotoCopy(node: FileNode) {
        _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = true)) }
        viewModelScope.launch {
            val src = runCatching { ExternalFileOpener.materializeToTempFile(app, engine, node) }.getOrNull()
            if (src == null) {
                emitToast("无法读取原图片")
                _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = false)) }
                return@launch
            }
            val allowedRoots = _uiState.value.volumes.map { it.rootPath }.ifEmpty { storageRepo.getAllowedRootPaths() }
            val rawParent = node.parentPath.ifBlank { storageRepo.getPrimaryRootPath() }
            val destDir = if (PathRouter.isRestrictedAndroidPath(rawParent, allowedRoots)) {
                PathRouter.resolveChild(storageRepo.getPrimaryRootPath(), "Download")
            } else rawParent

            val stem = node.name.substringBeforeLast('.').ifBlank { node.name }
            val ext = node.extension.lowercase().let { if (it in setOf("heic", "heif")) "jpg" else it.ifBlank { "jpg" } }
            val existing = engine.listDirectory(destDir, showHidden = true).items.map { it.name }.toSet()
            val cleanName = PathRouter.generateNonConflictingName(existing, "${stem}_无隐私.$ext", isDirectory = false)
            val targetFile = File(PathRouter.resolveChild(destDir, cleanName))

            val res = PhotoExifHelper.stripPrivacyToFile(src, targetFile)
            _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = false)) }
            res.fold(
                onSuccess = { out ->
                    engine.invalidateCache(destDir)
                    emitToast("已生成无隐私副本：${out.name}")
                    refreshCurrentDirectory(forceReload = true)
                    closePhotoExif()
                },
                onFailure = { err -> emitToast("生成失败：${err.message}") }
            )
        }
    }

    fun stripPhotoExifInPlace(node: FileNode) {
        if (node.backend != StorageBackend.LOCAL_POSIX && node.backend != StorageBackend.SD_CARD) {
            emitToast("受限目录不支持原地改写，请使用「一键生成无隐私副本」")
            return
        }
        val origFile = File(node.path)
        if (!origFile.canWrite()) {
            emitToast("原文件不可写，请使用「一键生成无隐私副本」")
            return
        }
        _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = true)) }
        viewModelScope.launch {
            val res = PhotoExifHelper.stripPrivacyToFile(origFile, origFile)
            res.fold(
                onSuccess = {
                    engine.invalidateCache(node.parentPath)
                    emitToast("已无损抹除原图 GPS 与拍摄隐私")
                    openPhotoExif(node)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = false)) }
                    emitToast("抹除失败：${err.message}")
                }
            )
        }
    }

    fun shareCleanPhotoCopy(node: FileNode) {
        _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = true)) }
        viewModelScope.launch {
            val src = runCatching { ExternalFileOpener.materializeToTempFile(app, engine, node) }.getOrNull()
            if (src == null) {
                emitToast("无法读取图片")
                _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = false)) }
                return@launch
            }
            val dir = File(app.cacheDir, "folio_preview").apply { mkdirs() }
            val stem = node.name.substringBeforeLast('.').ifBlank { "photo" }
            val ext = node.extension.lowercase().let { if (it in setOf("heic", "heif")) "jpg" else it.ifBlank { "jpg" } }
            val cleanTemp = File(dir, "${stem}_clean.$ext")
            val res = PhotoExifHelper.stripPrivacyToFile(src, cleanTemp)
            _uiState.update { it.copy(photoExifState = it.photoExifState?.copy(isScrubbing = false)) }
            res.fold(
                onSuccess = { out ->
                    ExternalFileOpener.shareLocalFile(app, out, "image/*")
                },
                onFailure = { err -> emitToast("去隐私分享失败：${err.message}") }
            )
        }
    }

    override fun onCleared() {
        cleanupZipEphemeralCache()
        vaultManager.lock()
        super.onCleared()
    }

    fun shareNode(node: FileNode) {
        viewModelScope.launch {
            val res = ExternalFileOpener.shareFiles(app, engine, listOf(node))
            if (res.isFailure) {
                emitToast(res.exceptionOrNull()?.message ?: "无法分享该文件")
            }
        }
    }

    fun openExternally(node: FileNode) {
        viewModelScope.launch {
            val res = ExternalFileOpener.openFileExternally(app, engine, node)
            if (res.isFailure) {
                emitToast("未找到可打开此文件的应用")
            }
        }
    }

    fun shareSelected() {
        val nodes = getSelectedNodes()
        if (nodes.isEmpty()) return
        viewModelScope.launch {
            val res = ExternalFileOpener.shareFiles(app, engine, nodes)
            if (res.isFailure) {
                emitToast(res.exceptionOrNull()?.message ?: "无法分享所选内容")
            } else {
                clearSelection()
            }
        }
    }

    fun onSafTreeGranted(uri: Uri) {
        app.safEngine.persistTreeGrant(uri)
        engine.invalidateCache()
        storageAnalyzer.invalidate()
        emitToast("目录授权成功")
        refreshCurrentDirectory(forceReload = true)
        loadInstalledAppsForSaf()
    }

    fun loadInstalledAppsForSaf() {
        val currentPath = _uiState.value.currentPath
        _uiState.update { it.copy(isLoadingInstalledApps = true) }
        viewModelScope.launch {
            val granted = app.safEngine.getGrantedPaths()
            val apps = storageRepo.getInstalledUserApps(currentPath, granted)
            _uiState.update {
                it.copy(
                    installedAppsForSaf = apps,
                    isLoadingInstalledApps = false
                )
            }
        }
    }

    fun buildSafIntentForPath(path: String) = app.safEngine.buildOpenDocumentTreeIntent(path)

    fun requestShizukuPermission() {
        shizukuController.refreshStateAndBind()
        _uiState.update { it.copy(remoteControlBackend = lanController.getRemoteControlBackend()) }
        when (shizukuController.status.value) {
            ShizukuStatus.READY -> refreshCurrentDirectory(forceReload = true)
            ShizukuStatus.CONNECTING -> emitToast("正在连接 Shizuku 服务...")
            ShizukuStatus.NOT_RUNNING -> {
                emitToast("未检测到 Shizuku 服务连接，正在打开 Shizuku")
                shizukuController.requestPermission()
            }
            else -> shizukuController.requestPermission()
        }
    }

    private fun preformatDisplayMeta(nodes: List<FileNode>): List<FileNode> {
        if (nodes.isEmpty()) return nodes
        val nowMs = System.currentTimeMillis()
        return nodes.map { node ->
            if (node.displayMeta.isNotEmpty()) {
                node
            } else {
                val meta = buildString(32) {
                    if (!node.isDirectory && node.size >= 0L) {
                        append(FileFormatters.formatSize(node.size))
                    } else if (node.isDirectory && node.childCount >= 0) {
                        append(node.childCount)
                        append(" 项")
                    }
                    val date = FileFormatters.formatRelativeDate(node.lastModified, nowMs)
                    if (date.isNotEmpty()) {
                        if (isNotEmpty()) append(" · ")
                        append(date)
                    }
                }
                node.copy(displayMeta = meta)
            }
        }
    }

    private fun applyLocalFilter(
        items: List<FileNode>,
        query: String,
        active: Boolean,
        filter: FileSearchFilter = _uiState.value.searchFilter,
        tagsMap: Map<String, Set<FinderTagColor>> = _uiState.value.tagsByPath
    ): List<FileNode> {
        if (!active) return items
        val needle = query.trim().lowercase()
        val hasQuery = needle.isNotEmpty()
        val hasFilter = filter.isActive
        if (!hasQuery && !hasFilter) return items
        val nowMs = System.currentTimeMillis()
        return items.filter { node ->
            val nameOk = !hasQuery ||
                node.name.lowercase().contains(needle) ||
                (node.appLabel?.lowercase()?.contains(needle) == true)
            val filterOk = !hasFilter ||
                filter.matches(node, tagsMap[PathRouter.normalize(node.path)].orEmpty(), nowMs)
            nameOk && filterOk
        }
    }

    // --- In-App GitHub Release Update Manager (Release APKs Only) ---

    fun openAppUpdateOverlay() {
        val cur = _uiState.value.appUpdateState
        _uiState.update { it.copy(appUpdateState = cur.copy(isVisible = true)) }
        if (cur.releases.isEmpty() || cur.errorMessage != null) {
            checkAppUpdates(silent = false)
        }
    }

    fun closeAppUpdateOverlay() {
        _uiState.update { it.copy(appUpdateState = it.appUpdateState.copy(isVisible = false)) }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        prefs.saveAutoCheckUpdates(enabled)
        _uiState.update { it.copy(appUpdateState = it.appUpdateState.copy(autoCheckEnabled = enabled)) }
    }

    fun toggleSelectUpdateRelease(tagName: String) {
        var needsAssetLookup = false
        _uiState.update { cur ->
            val upd = cur.appUpdateState
            val next = if (upd.selectedTag == tagName) null else tagName
            if (next != null) {
                val target = upd.releases.firstOrNull { it.tagName == next }
                if (target != null && !target.assetChecked) {
                    needsAssetLookup = true
                }
            }
            cur.copy(appUpdateState = upd.copy(selectedTag = next))
        }
        if (needsAssetLookup) {
            resolveReleaseAssetLazily(tagName)
        }
    }

    private fun resolveReleaseAssetLazily(tagName: String) {
        viewModelScope.launch {
            val asset = GitHubUpdateEngine.fetchReleaseAssetForTag(tagName)
            _uiState.update { cur ->
                val updatedList = cur.appUpdateState.releases.map { rel ->
                    if (rel.tagName == tagName) {
                        rel.copy(releaseApk = asset, assetChecked = true)
                    } else {
                        rel
                    }
                }
                cur.copy(appUpdateState = cur.appUpdateState.copy(releases = updatedList))
            }
        }
    }

    fun checkAppUpdates(silent: Boolean = false) {
        updateCheckJob?.cancel()
        if (!silent) {
            _uiState.update {
                it.copy(
                    appUpdateState = it.appUpdateState.copy(
                        isLoading = true,
                        errorMessage = null
                    )
                )
            }
        }
        updateCheckJob = viewModelScope.launch {
            val result = GitHubUpdateEngine.fetchReleasesSmart(
                userAgent = "Folio-Android/${BuildConfig.VERSION_NAME}",
                connectTimeoutMs = if (silent) 5_000 else 9_000,
                readTimeoutMs = if (silent) 7_000 else 15_000
            )
            result.onSuccess { fetched ->
                val releases = fetched.releases
                val newestAvailable = releases.firstOrNull { rel ->
                    GitHubUpdateEngine.relationToCurrent(rel.versionName, BuildConfig.VERSION_NAME) == VersionRelation.NEWER &&
                        rel.releaseApk != null &&
                        !rel.releaseApk.isUnsigned
                }
                _uiState.update { cur ->
                    val prev = cur.appUpdateState
                    val defaultExpanded = prev.selectedTag
                        ?.takeIf { sel -> releases.any { it.tagName == sel } }
                        ?: newestAvailable?.tagName
                        ?: releases.firstOrNull()?.tagName
                    cur.copy(
                        appUpdateState = prev.copy(
                            isLoading = false,
                            releases = releases,
                            sourceLabel = fetched.sourceLabel,
                            latestAvailableRelease = newestAvailable,
                            selectedTag = defaultExpanded,
                            errorMessage = null
                        )
                    )
                }
            }.onFailure { err ->
                if (!silent) {
                    val raw = err.message.orEmpty()
                    val friendly = when {
                        raw.contains("GitHub") -> raw
                        else -> "连接 GitHub 超时或失败，请确认设备已开启可访问 GitHub 的外网环境。（$raw）"
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            appUpdateState = cur.appUpdateState.copy(
                                isLoading = false,
                                errorMessage = friendly
                            )
                        )
                    }
                }
            }
        }
    }

    fun downloadReleaseUpdate(release: GitHubReleaseItem) {
        updateDownloadJob?.cancel()
        updateDownloadCancelled.set(false)

        updateDownloadJob = viewModelScope.launch {
            val asset = if (release.assetChecked) {
                release.releaseApk
            } else {
                emitToast("正在获取 ${release.tagName} 安装包信息...")
                val resolved = GitHubUpdateEngine.fetchReleaseAssetForTag(release.tagName)
                _uiState.update { cur ->
                    cur.copy(
                        appUpdateState = cur.appUpdateState.copy(
                            releases = cur.appUpdateState.releases.map { r ->
                                if (r.tagName == release.tagName) r.copy(releaseApk = resolved, assetChecked = true) else r
                            }
                        )
                    )
                }
                resolved
            }

            if (asset == null) {
                emitToast("该版本暂未提供 Release 安装包")
                return@launch
            }
            if (asset.isUnsigned) {
                emitToast("该版本仅为未签名包，无法直接安装")
                return@launch
            }

            val relation = GitHubUpdateEngine.relationToCurrent(release.versionName, BuildConfig.VERSION_NAME)
            val isOlder = relation == VersionRelation.OLDER
            val safeTag = release.tagName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val targetFile = File(ApkInstallerHelper.updateCacheDir(app), "Folio_${safeTag}_${asset.name}")

            _uiState.update { cur ->
                cur.copy(
                    appUpdateState = cur.appUpdateState.copy(
                        downloadingTag = release.tagName,
                        downloadingFileName = asset.name,
                        downloadedBytes = 0L,
                        totalBytes = asset.sizeBytes,
                        speedBytesPerSec = 0L,
                        readyApkFile = null,
                        readyApkTag = null,
                        readyApkFileName = null,
                        readyApkIsOlder = isOlder,
                        needsInstallPermission = false,
                        errorMessage = null
                    )
                )
            }

            val result = GitHubUpdateEngine.downloadApk(
                url = asset.downloadUrl,
                targetFile = targetFile,
                expectedSize = asset.sizeBytes,
                isCancelled = { updateDownloadCancelled.get() },
                onProgress = { dl, total, bps ->
                    _uiState.update { cur ->
                        cur.copy(
                            appUpdateState = cur.appUpdateState.copy(
                                downloadedBytes = dl,
                                totalBytes = total,
                                speedBytesPerSec = bps
                            )
                        )
                    }
                }
            )
            result.onSuccess { apkFile ->
                val canInstall = ApkInstallerHelper.canRequestPackageInstalls(app)
                _uiState.update { cur ->
                    cur.copy(
                        appUpdateState = cur.appUpdateState.copy(
                            downloadingTag = null,
                            downloadingFileName = null,
                            speedBytesPerSec = 0L,
                            readyApkFile = apkFile,
                            readyApkTag = release.tagName,
                            readyApkFileName = asset.name,
                            readyApkIsOlder = isOlder,
                            needsInstallPermission = !isOlder && !canInstall
                        )
                    )
                }
                if (isOlder) {
                    emitToast("已下载 ${release.tagName}，降级请先保存安装包并卸载当前版本")
                } else if (canInstall) {
                    installReadyUpdateApk()
                } else {
                    emitToast("下载完成，请允许 Folio「安装未知应用」权限")
                }
            }.onFailure { err ->
                val wasCancelled = updateDownloadCancelled.get()
                _uiState.update { cur ->
                    cur.copy(
                        appUpdateState = cur.appUpdateState.copy(
                            downloadingTag = null,
                            downloadingFileName = null,
                            speedBytesPerSec = 0L
                        )
                    )
                }
                if (wasCancelled) {
                    emitToast("已取消下载")
                } else {
                    emitToast(err.message ?: "下载安装包失败，请检查外网连接")
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadCancelled.set(true)
        updateDownloadJob?.cancel()
        _uiState.update { cur ->
            cur.copy(
                appUpdateState = cur.appUpdateState.copy(
                    downloadingTag = null,
                    downloadingFileName = null,
                    speedBytesPerSec = 0L
                )
            )
        }
    }

    fun installReadyUpdateApk() {
        val upd = _uiState.value.appUpdateState
        val file = upd.readyApkFile ?: return
        if (!file.exists()) {
            emitToast("安装包已失效，请重新下载")
            _uiState.update { it.copy(appUpdateState = it.appUpdateState.copy(readyApkFile = null)) }
            return
        }
        if (!ApkInstallerHelper.canRequestPackageInstalls(app)) {
            _uiState.update { it.copy(appUpdateState = it.appUpdateState.copy(needsInstallPermission = true)) }
            openInstallPermissionSettings()
            return
        }
        ApkInstallerHelper.launchApkInstall(app, file).onFailure { err ->
            emitToast("无法启动安装器：${err.message ?: "未知错误"}")
        }
    }

    fun openInstallPermissionSettings() {
        ApkInstallerHelper.openUnknownSourcesSettings(app).onFailure {
            emitToast("无法打开安装权限设置，请在系统设置中手动开启")
        }
    }

    fun saveReadyUpdateApkToDownloads() {
        val upd = _uiState.value.appUpdateState
        val file = upd.readyApkFile ?: return
        val tag = upd.readyApkTag.orEmpty().ifBlank { "update" }
        val baseName = upd.readyApkFileName ?: "Folio-release.apk"
        val outName = if (baseName.contains(tag, ignoreCase = true)) baseName else "Folio-$tag-$baseName"
        viewModelScope.launch {
            ApkInstallerHelper.copyApkToDownloads(file, outName).onSuccess { saved ->
                emitToast("已保存到 Download/${saved.name}")
            }.onFailure { err ->
                emitToast("保存失败：${err.message ?: "请检查存储权限"}")
            }
        }
    }

    fun openExternalUrl(url: String) {
        ApkInstallerHelper.openUrlInBrowser(app, url).onFailure {
            emitToast("未找到可用浏览器")
        }
    }

    private fun emitToast(message: String) {
        _toastEvents.tryEmit(message)
    }
}
