package com.folio.files.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.viewmodel.PreviewModalState
import com.folio.files.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

@Composable
fun QuickLookOverlay(
    state: PreviewModalState,
    onClose: () -> Unit,
    onOpenExternally: (FileNode) -> Unit,
    onShareNode: (FileNode) -> Unit,
    onInspectExif: (FileNode) -> Unit = {},
    onEnsureImageLoaded: (FileNode) -> Unit,
    onLoadMoreText: () -> Unit,
    onSaveText: (FileNode, String) -> Unit
) {
    when (state) {
        PreviewModalState.None -> Unit
        is PreviewModalState.ImageGallery -> ImageGalleryQuickLook(
            state = state,
            onClose = onClose,
            onOpenExternally = onOpenExternally,
            onShareNode = onShareNode,
            onInspectExif = onInspectExif,
            onEnsureImageLoaded = onEnsureImageLoaded
        )
        is PreviewModalState.InMemoryImage -> InMemoryImageQuickLook(
            state = state,
            onClose = onClose
        )
        is PreviewModalState.Pdf -> PdfQuickLook(
            state = state,
            onClose = onClose,
            onOpenExternally = { state.node?.let(onOpenExternally) }
        )
        is PreviewModalState.Media -> MediaQuickLookPlayer(
            state = state,
            onClose = onClose,
            onOpenExternally = onOpenExternally,
            onShareNode = onShareNode
        )
        is PreviewModalState.Text -> TextQuickLook(
            state = state,
            onClose = onClose,
            onOpenExternally = { state.node?.let(onOpenExternally) },
            onLoadMore = onLoadMoreText,
            onSave = { newText -> state.node?.let { onSaveText(it, newText) } }
        )
    }
}

@Composable
private fun ImageGalleryQuickLook(
    state: PreviewModalState.ImageGallery,
    onClose: () -> Unit,
    onOpenExternally: (FileNode) -> Unit,
    onShareNode: (FileNode) -> Unit,
    onInspectExif: (FileNode) -> Unit,
    onEnsureImageLoaded: (FileNode) -> Unit
) {
    val safeInitial = state.initialIndex.coerceIn(0, (state.nodes.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { state.nodes.size })
    var currentPageZoomed by remember { mutableStateOf(false) }

    val currentNode = state.nodes.getOrNull(pagerState.currentPage) ?: return

    // Preload current + adjacent sibling images smoothly
    LaunchedEffect(pagerState.currentPage, state.nodes) {
        currentPageZoomed = false
        val idx = pagerState.currentPage
        state.nodes.getOrNull(idx)?.let(onEnsureImageLoaded)
        state.nodes.getOrNull(idx + 1)?.let(onEnsureImageLoaded)
        state.nodes.getOrNull(idx - 1)?.let(onEnsureImageLoaded)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !currentPageZoomed,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val node = state.nodes[page]
            val resolvedFile = state.resolvedFiles[node.path]
            val isLoading = node.path in state.loadingPaths
            val error = state.errors[node.path]

            ZoomableImagePage(
                model = resolvedFile,
                contentDescription = node.name,
                isLoading = isLoading,
                error = error,
                isActivePage = page == pagerState.currentPage,
                onZoomChanged = { zoomed ->
                    if (page == pagerState.currentPage) {
                        currentPageZoomed = zoomed
                    }
                }
            )
        }

        // Translucent top header with gallery counter, share, and open-with
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.58f))
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentNode.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val counter = if (state.nodes.size > 1) "${pagerState.currentPage + 1} / ${state.nodes.size} · " else ""
                Text(
                    text = "$counter${FileFormatters.formatSize(currentNode.size)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
            IconButton(onClick = { onInspectExif(currentNode) }) {
                Icon(Icons.Rounded.Info, contentDescription = "照片 EXIF 与隐私抹除", tint = Color.White)
            }
            IconButton(onClick = { onShareNode(currentNode) }) {
                Icon(Icons.Rounded.Share, contentDescription = "分享图片", tint = Color.White)
            }
            IconButton(onClick = { onOpenExternally(currentNode) }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "用外部应用打开", tint = Color.White)
            }
        }
    }
}

@Composable
private fun InMemoryImageQuickLook(
    state: PreviewModalState.InMemoryImage,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        ZoomableImagePage(
            model = state.bytes,
            contentDescription = state.title,
            isLoading = false,
            error = null,
            isActivePage = true,
            onZoomChanged = {}
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.58f))
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${state.sourceLabel}（不占磁盘）· ${FileFormatters.formatSize(state.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
        }
    }
}

/**
 * Pinch-to-zoom + double-tap zoom image page that yields horizontal swipe gestures to
 * HorizontalPager cleanly whenever scale == 1f.
 */
@Composable
private fun ZoomableImagePage(
    model: Any?,
    contentDescription: String,
    isLoading: Boolean,
    error: String?,
    isActivePage: Boolean,
    onZoomChanged: (Boolean) -> Unit
) {
    var scale by remember(model) { mutableFloatStateOf(1f) }
    var offset by remember(model) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(model) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.15f) {
                            scale = 1f
                            offset = Offset.Zero
                            onZoomChanged(false)
                        } else {
                            scale = 2.6f
                            onZoomChanged(true)
                        }
                    }
                )
            }
            .pointerInput(model) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pointerCount >= 2 || scale > 1.02f) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, 6f)
                            val zoomed = nextScale > 1.02f
                            scale = if (zoomed) nextScale else 1f
                            if (zoomed) {
                                val maxOffsetX = (size.width * (scale - 1f)) / 2f
                                val maxOffsetY = (size.height * (scale - 1f)) / 2f
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxOffsetX, maxOffsetX),
                                    y = (offset.y + panChange.y).coerceIn(-maxOffsetY, maxOffsetY)
                                )
                            } else {
                                offset = Offset.Zero
                            }
                            onZoomChanged(zoomed)

                            // Consume only when pinching or panning a zoomed image so 1x swipe goes to Pager
                            if (pointerCount >= 2 || (zoomed && (abs(panChange.x) > 0.5f || abs(panChange.y) > 0.5f))) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            isLoading && model == null -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
            error != null -> Text(error, color = Color.White.copy(alpha = 0.85f))
            model != null -> AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }
    }
}

/**
 * Built-in native PDF Viewer using Android's PdfRenderer (zero third-party library bloat).
 * Renders pages asynchronously on Dispatchers.IO with a bounded 6-page LRU Bitmap cache.
 */
@Composable
private fun PdfQuickLook(
    state: PreviewModalState.Pdf,
    onClose: () -> Unit,
    onOpenExternally: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var pageCount by remember(state.resolvedFile) { mutableIntStateOf(0) }
    var rendererError by remember(state.resolvedFile) { mutableStateOf<String?>(null) }
    var pdfHolder by remember(state.resolvedFile) { mutableStateOf<PdfSession?>(null) }

    val screenWidthPx = with(LocalDensity.current) {
        (LocalConfiguration.current.screenWidthDp.dp.toPx() * 1.6f).toInt().coerceIn(720, 1800)
    }

    LaunchedEffect(state.resolvedFile) {
        val file = state.resolvedFile ?: return@LaunchedEffect
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                PdfSession(pfd, renderer)
            }
        }
        opened.fold(
            onSuccess = { session ->
                pdfHolder = session
                pageCount = session.renderer.pageCount
                rendererError = null
            },
            onFailure = { err ->
                rendererError = err.message ?: "无法解析此 PDF 文件（可能已加密或损坏）"
            }
        )
    }

    DisposableEffect(pdfHolder) {
        val active = pdfHolder
        onDispose {
            active?.closeQuietly()
        }
    }

    val listState = rememberLazyListState()
    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceAtLeast(1) }
    }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffsetX by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surfaceElevated)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (pageCount > 0) {
                        "第 $currentPage / $pageCount 页 · ${FileFormatters.formatSize(state.sizeBytes)}"
                    } else {
                        FileFormatters.formatSize(state.sizeBytes)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
            if (zoomScale > 1.05f) {
                TextButton(onClick = { zoomScale = 1f; panOffsetX = 0f }) {
                    Text("重置缩放", color = palette.accent)
                }
            }
            if (state.node != null) {
                IconButton(onClick = onOpenExternally) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "用外部应用打开", tint = palette.textPrimary)
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val next = (zoomScale * zoom).coerceIn(1f, 3.5f)
                        zoomScale = next
                        panOffsetX = if (next > 1.02f) {
                            val maxPan = size.width * (next - 1f) / 2f
                            (panOffsetX + pan.x).coerceIn(-maxPan, maxPan)
                        } else {
                            0f
                        }
                    }
                }
        ) {
            when {
                state.isLoading || (state.resolvedFile != null && pdfHolder == null && rendererError == null) -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }
                }
                state.error != null || rendererError != null -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = state.error ?: rendererError ?: "PDF 加载失败",
                            color = palette.danger,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                pdfHolder != null && pageCount > 0 -> {
                    val session = pdfHolder!!
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = panOffsetX
                            }
                    ) {
                        items(count = pageCount, key = { it }) { pageIdx ->
                            PdfPageCard(
                                session = session,
                                pageIndex = pageIdx,
                                targetWidthPx = screenWidthPx
                            )
                        }
                    }

                    // Floating page indicator badge
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Black.copy(alpha = 0.62f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                    ) {
                        Text(
                            text = "$currentPage / $pageCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

private class PdfSession(
    private val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer
) {
    private val mutex = Mutex()
    private val bitmapCache = LruCache<Int, Bitmap>(6)
    @Volatile
    private var closed = false

    suspend fun renderPage(index: Int, targetWidthPx: Int): Bitmap? {
        bitmapCache.get(index)?.takeIf { !it.isRecycled }?.let { return it }
        return mutex.withLock {
            if (closed) return@withLock null
            bitmapCache.get(index)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            withContext(Dispatchers.IO) {
                if (closed || index < 0 || index >= renderer.pageCount) return@withContext null
                runCatching {
                    renderer.openPage(index).use { page ->
                        val ratio = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val w = targetWidthPx
                        val h = (w * ratio).toInt().coerceIn(200, 3600)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmapCache.put(index, bmp)
                        bmp
                    }
                }.getOrNull()
            }
        }
    }

    fun closeQuietly() {
        closed = true
        runCatching { bitmapCache.evictAll() }
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

@Composable
private fun PdfPageCard(
    session: PdfSession,
    pageIndex: Int,
    targetWidthPx: Int
) {
    val palette = FolioThemeTokens.palette
    var bitmap by remember(session, pageIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(session, pageIndex, targetWidthPx) {
        bitmap = session.renderPage(pageIndex, targetWidthPx)
    }

    val bmp = bitmap
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (bmp != null && !bmp.isRecycled) {
            val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.4f, 2.5f)
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "第 ${pageIndex + 1} 页",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.71f)
                    .background(palette.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        }
    }
}

/**
 * Lightweight Text/Code/Log Quick Look with full Edit & Save mode for files <= 2 MB,
 * and chunked streaming read-only mode for huge multi-hundred-MB log files.
 */
@Composable
private fun TextQuickLook(
    state: PreviewModalState.Text,
    onClose: () -> Unit,
    onOpenExternally: () -> Unit,
    onLoadMore: () -> Unit,
    onSave: (String) -> Unit
) {
    val palette = FolioThemeTokens.palette
    var fontSizeSp by remember { mutableFloatStateOf(13f) }
    var wrapLines by remember { mutableStateOf(true) }
    var isEditing by remember(state.title) { mutableStateOf(false) }
    var draftText by remember(state.title, state.content) { mutableStateOf(state.content) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    val isDirty = isEditing && draftText != state.content

    val attemptClose = {
        if (isDirty) {
            showDiscardDialog = true
        } else {
            onClose()
        }
    }

    BackHandler(enabled = isDirty) {
        showDiscardDialog = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.surfaceElevated)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = attemptClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isDirty) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "● 未保存",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.warning
                        )
                    }
                }
                Text(
                    text = if (isEditing) {
                        "编辑模式 · ${draftText.length} 字符"
                    } else {
                        "已加载 ${FileFormatters.formatSize(state.loadedBytes)} / ${FileFormatters.formatSize(state.totalBytes)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }

            if (isEditing) {
                TextButton(
                    enabled = isDirty && !state.isSaving,
                    onClick = {
                        onSave(draftText)
                        isEditing = false
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = if (isDirty) palette.accent else palette.textMuted,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (state.isSaving) "保存中" else "保存",
                        color = if (isDirty) palette.accent else palette.textMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                if (state.isEditable && !state.hasMore && state.error == null && !state.isLoading) {
                    IconButton(onClick = { draftText = state.content; isEditing = true }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "编辑文本", tint = palette.accent)
                    }
                }
                TextButton(onClick = { wrapLines = !wrapLines }) {
                    Text(if (wrapLines) "不换行" else "换行", color = palette.textSecondary)
                }
                TextButton(onClick = { fontSizeSp = if (fontSizeSp >= 16f) 11f else fontSizeSp + 1.5f }) {
                    Text("A±", color = palette.textSecondary)
                }
                if (state.node != null) {
                    IconButton(onClick = onOpenExternally) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "外部打开", tint = palette.textPrimary)
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

        if (state.isLoading && state.content.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
            }
        } else if (state.error != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.error, color = palette.danger)
            }
        } else if (isEditing) {
            val vScroll = rememberScrollState()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(vScroll)
                    .padding(16.dp)
            ) {
                BasicTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.5f).sp,
                        color = palette.textPrimary
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            val vScroll = rememberScrollState()
            val hScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(vScroll)
                    .then(if (!wrapLines) Modifier.horizontalScroll(hScroll) else Modifier)
                    .padding(16.dp)
            ) {
                SelectionContainer {
                    Text(
                        text = state.content.ifEmpty { "(空白文件)" },
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.48f).sp,
                        color = palette.textPrimary
                    )
                }

                if (state.hasMore) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Button(
                            onClick = onLoadMore,
                            enabled = !state.isLoading,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (state.isLoading) "加载中..." else "加载下一段 (128 KB)")
                        }
                    }
                }
            }
        }
    }

    if (showDiscardDialog) {
        FolioElegantDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = "有未保存的更改",
            subtitle = state.title,
            icon = Icons.Rounded.Edit,
            iconTint = palette.warning,
            content = {
                Text(
                    text = "关闭前是否保存对「${state.title}」的修改？",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            },
            actions = {
                FolioDialogActionBar(
                    dismissLabel = "放弃修改",
                    confirmLabel = "保存并关闭",
                    onDismiss = {
                        showDiscardDialog = false
                        onClose()
                    },
                    onConfirm = {
                        showDiscardDialog = false
                        onSave(draftText)
                        onClose()
                    }
                )
            }
        )
    }
}
