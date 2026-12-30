package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.viewmodel.PreviewModalState
import com.folio.files.util.FileFormatters

@Composable
fun QuickLookOverlay(
    state: PreviewModalState,
    onClose: () -> Unit,
    onOpenExternally: (FileNode) -> Unit,
    onLoadMoreText: () -> Unit
) {
    when (state) {
        PreviewModalState.None -> Unit
        is PreviewModalState.Image -> ImageQuickLook(
            state = state,
            onClose = onClose,
            onOpenExternally = { onOpenExternally(state.node) }
        )
        is PreviewModalState.Text -> TextQuickLook(
            state = state,
            onClose = onClose,
            onOpenExternally = { onOpenExternally(state.node) },
            onLoadMore = onLoadMoreText
        )
    }
}

@Composable
private fun ImageQuickLook(
    state: PreviewModalState.Image,
    onClose: () -> Unit,
    onOpenExternally: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 6f)
                        scale = nextScale
                        offset = if (nextScale > 1f) offset + pan else Offset.Zero
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                state.isLoading -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                state.error != null -> Text(state.error, color = Color.White.copy(alpha = 0.8f))
                state.resolvedFile != null -> AsyncImage(
                    model = state.resolvedFile,
                    contentDescription = state.node.name,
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.node.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = FileFormatters.formatSize(state.node.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
            IconButton(onClick = onOpenExternally) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "用外部应用打开", tint = Color.White)
            }
        }
    }
}

@Composable
private fun TextQuickLook(
    state: PreviewModalState.Text,
    onClose: () -> Unit,
    onOpenExternally: () -> Unit,
    onLoadMore: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var fontSizeSp by remember { mutableFloatStateOf(13f) }
    var wrapLines by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.surfaceElevated)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.node.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "已加载 ${FileFormatters.formatSize(state.loadedBytes)} / ${FileFormatters.formatSize(state.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
            TextButton(onClick = { wrapLines = !wrapLines }) {
                Text(if (wrapLines) "不换行" else "自动换行", color = palette.accent)
            }
            TextButton(onClick = { fontSizeSp = if (fontSizeSp >= 16f) 11f else fontSizeSp + 1.5f }) {
                Text("A±", color = palette.textSecondary)
            }
            IconButton(onClick = onOpenExternally) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "外部打开", tint = palette.textPrimary)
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
}
