package com.folio.files.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.folio.files.FolioApplication
import com.folio.files.data.AppThemeMode
import com.folio.files.engine.ChecksumResult
import com.folio.files.engine.NaturalSortComparator
import com.folio.files.engine.PathRouter
import com.folio.files.model.BreadcrumbSegment
import com.folio.files.model.BrowserTab
import com.folio.files.model.ClipboardOperation
import com.folio.files.model.ClipboardState
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.DonutSlice
import com.folio.files.model.FavoriteItem
import com.folio.files.model.FileNode
import com.folio.files.model.InstalledAppEntry
import com.folio.files.model.ShizukuStatus
import com.folio.files.model.SortConfig
import com.folio.files.model.StorageAnalysisState
import com.folio.files.model.StorageBackend
import com.folio.files.model.StorageUsageItem
import com.folio.files.model.StorageVolumeInfo
import com.folio.files.model.TransferOpType
import com.folio.files.model.TransferTask
import com.folio.files.model.ViewDensity
import com.folio.files.util.ExternalFileOpener
import com.folio.files.util.FileFormatters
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
    data class Image(val node: FileNode, val resolvedFile: File?, val isLoading: Boolean, val error: String? = null) : PreviewModalState
    data class Text(
        val node: FileNode,
        val content: String,
        val loadedBytes: Long,
        val totalBytes: Long,
        val hasMore: Boolean,
        val isLoading: Boolean,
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
data class FileBrowserUiState(
    val hasAllFilesPermission: Boolean = false,
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val builtInShortcuts: List<FavoriteItem> = emptyList(),
    val customFavorites: List<FavoriteItem> = emptyList(),
    val tabs: List<BrowserTab> = emptyList(),
    val activeTabId: String = "",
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
    val selectedPaths: Set<String> = emptySet(),
    val clipboard: ClipboardState? = null,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val isDeepSearch: Boolean = false,
    val isSearchingDeep: Boolean = false,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_INSTALLED,
    val transferTask: TransferTask? = null,
    val inspectorState: InspectorState? = null,
    val previewState: PreviewModalState = PreviewModalState.None,
    val installedAppsForSaf: List<InstalledAppEntry> = emptyList(),
    val isLoadingInstalledApps: Boolean = false,
    val isUsageChartMode: Boolean = false,
    val storageAnalysis: StorageAnalysisState = StorageAnalysisState()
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

    private val _uiState = MutableStateFlow(FileBrowserUiState())
    val uiState: StateFlow<FileBrowserUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var rawCurrentItems: List<FileNode> = emptyList()
    private var loadJob: Job? = null
    private var deepSearchJob: Job? = null
    private var inspectorJob: Job? = null
    private var analysisJob: Job? = null

    init {
        val sortCfg = prefs.loadSortConfig()
        val density = prefs.loadViewDensity()
        val theme = prefs.loadThemeMode()
        val customFavs = prefs.loadCustomFavorites()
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
            shizukuStatus = shizukuController.status.value
        )

        viewModelScope.launch {
            shizukuController.status.collect { status ->
                val prev = _uiState.value.shizukuStatus
                _uiState.update { it.copy(shizukuStatus = status) }
                if (status == ShizukuStatus.READY && prev != ShizukuStatus.READY) {
                    storageAnalyzer.invalidate()
                    if (_uiState.value.isCurrentPathRestricted) {
                        refreshCurrentDirectory(forceReload = true)
                    } else if (_uiState.value.isUsageChartMode) {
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
            delay(600L)
            storageRepo.warmUpAppLabels()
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

    fun navigateTo(rawPath: String, recordHistory: Boolean = true) {
        val state = _uiState.value
        val volumes = state.volumes.ifEmpty { storageRepo.getStorageVolumes() }
        val allowedRoots = volumes.map { it.rootPath }
        val target = PathRouter.normalize(rawPath)
        if (!PathRouter.isWithinAllowedScope(target, allowedRoots)) {
            emitToast("已限制在存储目录与 Android/data 范围内")
            return
        }

        val currentTab = state.activeTab ?: return
        val newBackStack = if (recordHistory && currentTab.currentPath != target) {
            (currentTab.backStack + currentTab.currentPath).takeLast(30)
        } else {
            currentTab.backStack
        }
        val updatedTab = currentTab.copy(
            currentPath = target,
            title = PathRouter.displayNameOf(target, volumes),
            backStack = newBackStack
        )

        _uiState.update {
            it.copy(
                tabs = it.tabs.map { t -> if (t.id == updatedTab.id) updatedTab else t },
                currentPath = target,
                breadcrumbs = PathRouter.buildBreadcrumbs(target, volumes),
                selectedPaths = emptySet(),
                isSearchActive = false,
                searchQuery = "",
                isDeepSearch = false,
                isSearchingDeep = false
            )
        }
        deepSearchJob?.cancel()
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
        if (state.previewState !is PreviewModalState.None) {
            closePreview()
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

    fun openNewTab(initialPath: String? = null) {
        val state = _uiState.value
        if (state.tabs.size >= 8) {
            emitToast("最多同时打开 8 个标签页")
            return
        }
        val path = PathRouter.normalize(initialPath ?: state.currentPath)
        val newTab = BrowserTab(
            id = UUID.randomUUID().toString(),
            currentPath = path,
            title = PathRouter.displayNameOf(path, state.volumes)
        )
        _uiState.update {
            it.copy(
                tabs = it.tabs + newTab,
                activeTabId = newTab.id,
                currentPath = path,
                breadcrumbs = PathRouter.buildBreadcrumbs(path, it.volumes),
                selectedPaths = emptySet(),
                isSearchActive = false,
                searchQuery = "",
                isDeepSearch = false
            )
        }
        refreshCurrentDirectory(forceReload = false)
    }

    fun switchTab(tabId: String) {
        val state = _uiState.value
        if (tabId == state.activeTabId) return
        val targetTab = state.tabs.firstOrNull { it.id == tabId } ?: return
        _uiState.update {
            it.copy(
                activeTabId = targetTab.id,
                currentPath = targetTab.currentPath,
                breadcrumbs = PathRouter.buildBreadcrumbs(targetTab.currentPath, it.volumes),
                selectedPaths = emptySet(),
                isSearchActive = false,
                searchQuery = "",
                isDeepSearch = false
            )
        }
        refreshCurrentDirectory(forceReload = false)
    }

    fun closeTab(tabId: String) {
        val state = _uiState.value
        if (state.tabs.size <= 1) return
        val idx = state.tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val remaining = state.tabs.filterNot { it.id == tabId }
        val nextActive = if (tabId == state.activeTabId) {
            remaining[minOf(idx, remaining.lastIndex)]
        } else {
            remaining.firstOrNull { it.id == state.activeTabId } ?: remaining.first()
        }
        _uiState.update {
            it.copy(
                tabs = remaining,
                activeTabId = nextActive.id,
                currentPath = nextActive.currentPath,
                breadcrumbs = PathRouter.buildBreadcrumbs(nextActive.currentPath, it.volumes),
                selectedPaths = emptySet()
            )
        }
        refreshCurrentDirectory(forceReload = false)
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
                selectedPaths = emptySet(),
                isSearchActive = if (enabled) false else it.isSearchActive
            )
        }
        if (enabled) {
            analyzeCurrentDirectory(forceRefresh = false)
        } else {
            analysisJob?.cancel()
        }
    }

    fun toggleUsageChartMode() {
        setUsageChartMode(!_uiState.value.isUsageChartMode)
    }

    fun openUsageChartAt(path: String) {
        _uiState.update {
            it.copy(
                isUsageChartMode = true,
                selectedPaths = emptySet(),
                isSearchActive = false
            )
        }
        if (PathRouter.normalize(path) == _uiState.value.currentPath) {
            analyzeCurrentDirectory(forceRefresh = false)
        } else {
            navigateTo(path, recordHistory = true)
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
            refreshCurrentDirectory(forceReload = true)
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

    fun setViewDensity(density: ViewDensity) {
        prefs.saveViewDensity(density)
        _uiState.update { it.copy(viewDensity = density) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.saveThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setSearchActive(active: Boolean) {
        deepSearchJob?.cancel()
        if (!active) {
            viewModelScope.launch {
                val sorted = withContext(Dispatchers.Default) {
                    NaturalSortComparator.sortNodes(rawCurrentItems, _uiState.value.sortConfig)
                }
                _uiState.update {
                    it.copy(
                        isSearchActive = false,
                        searchQuery = "",
                        isDeepSearch = false,
                        isSearchingDeep = false,
                        items = sorted,
                        totalItemCount = sorted.size
                    )
                }
            }
        } else {
            _uiState.update { it.copy(isSearchActive = true, selectedPaths = emptySet()) }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        if (_uiState.value.isDeepSearch) {
            triggerDeepSearch(query)
        } else {
            viewModelScope.launch {
                val sorted = withContext(Dispatchers.Default) {
                    val base = NaturalSortComparator.sortNodes(rawCurrentItems, _uiState.value.sortConfig)
                    applyLocalFilter(base, query, true)
                }
                _uiState.update { it.copy(items = sorted) }
            }
        }
    }

    fun setDeepSearch(enabled: Boolean) {
        _uiState.update { it.copy(isDeepSearch = enabled) }
        if (enabled) {
            triggerDeepSearch(_uiState.value.searchQuery)
        } else {
            deepSearchJob?.cancel()
            _uiState.update { it.copy(isSearchingDeep = false) }
            updateSearchQuery(_uiState.value.searchQuery)
        }
    }

    private fun triggerDeepSearch(query: String) {
        deepSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(isSearchingDeep = false, items = emptyList()) }
            return
        }
        deepSearchJob = viewModelScope.launch {
            delay(220L)
            _uiState.update { it.copy(isSearchingDeep = true) }
            val currentPath = _uiState.value.currentPath
            val cfg = _uiState.value.sortConfig
            val hits = engine.search(currentPath, trimmed, cfg.showHidden, maxResults = 300)
            val sorted = withContext(Dispatchers.Default) {
                preformatDisplayMeta(NaturalSortComparator.sortNodes(hits, cfg))
            }
            _uiState.update { it.copy(items = sorted, isSearchingDeep = false) }
        }
    }

    fun toggleSelect(path: String) {
        _uiState.update { state ->
            val next = state.selectedPaths.toMutableSet()
            if (!next.add(path)) next.remove(path)
            state.copy(selectedPaths = next)
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            state.copy(selectedPaths = state.items.map { it.path }.toSet())
        }
    }

    fun invertSelection() {
        _uiState.update { state ->
            val all = state.items.map { it.path }.toSet()
            state.copy(selectedPaths = all - state.selectedPaths)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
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
                nodes.forEach { storageAnalyzer.invalidate(it.parentPath) }
                refreshCurrentDirectory(forceReload = true)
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

    fun onFileClicked(node: FileNode, currentScrollIndex: Int = -1) {
        if (_uiState.value.isSelectionMode) {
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
            node.isImage -> openImagePreview(node)
            node.isTextPreviewable -> openTextPreview(node)
            else -> openExternally(node)
        }
    }

    fun openImagePreview(node: FileNode) {
        _uiState.update {
            it.copy(previewState = PreviewModalState.Image(node, resolvedFile = null, isLoading = true))
        }
        viewModelScope.launch {
            val res = runCatching { ExternalFileOpener.materializeToTempFile(app, engine, node) }
            _uiState.update {
                it.copy(
                    previewState = PreviewModalState.Image(
                        node = node,
                        resolvedFile = res.getOrNull(),
                        isLoading = false,
                        error = res.exceptionOrNull()?.message
                    )
                )
            }
        }
    }

    fun openTextPreview(node: FileNode) {
        _uiState.update {
            it.copy(
                previewState = PreviewModalState.Text(
                    node = node,
                    content = "",
                    loadedBytes = 0L,
                    totalBytes = node.size.coerceAtLeast(0L),
                    hasMore = false,
                    isLoading = true
                )
            )
        }
        viewModelScope.launch {
            val res = engine.readTextChunk(node.path, offset = 0L, maxBytes = 128 * 1024)
            res.fold(
                onSuccess = { chunk ->
                    _uiState.update {
                        it.copy(
                            previewState = PreviewModalState.Text(
                                node = node,
                                content = chunk.text,
                                loadedBytes = chunk.nextOffset,
                                totalBytes = chunk.totalBytes,
                                hasMore = chunk.hasMore,
                                isLoading = false
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            previewState = PreviewModalState.Text(
                                node = node,
                                content = "",
                                loadedBytes = 0L,
                                totalBytes = 0L,
                                hasMore = false,
                                isLoading = false,
                                error = err.message ?: "无法读取文件"
                            )
                        )
                    }
                }
            )
        }
    }

    fun loadMoreTextPreview() {
        val current = _uiState.value.previewState as? PreviewModalState.Text ?: return
        if (current.isLoading || !current.hasMore) return
        _uiState.update { it.copy(previewState = current.copy(isLoading = true)) }
        viewModelScope.launch {
            val res = engine.readTextChunk(current.node.path, offset = current.loadedBytes, maxBytes = 128 * 1024)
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
        _uiState.update { it.copy(previewState = PreviewModalState.None) }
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

    private fun applyLocalFilter(items: List<FileNode>, query: String, active: Boolean): List<FileNode> {
        if (!active || query.isBlank()) return items
        val needle = query.trim().lowercase()
        return items.filter { node ->
            node.name.lowercase().contains(needle) ||
                (node.appLabel?.lowercase()?.contains(needle) == true)
        }
    }

    private fun emitToast(message: String) {
        _toastEvents.tryEmit(message)
    }
}
