package com.folio.files.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.engine.ContentSearchFileResult
import com.folio.files.engine.ContentSearchState
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens

/**
 * Displays streaming text-content Grep results with highlighted line snippets and line numbers.
 */
@Composable
fun ContentSearchResultsView(
    state: ContentSearchState,
    searchRootPath: String,
    onOpenFile: (FileNode) -> Unit,
    onLocateFolder: (FileNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val totalHits = state.results.sumOf { it.totalHits }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        if (state.error != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.danger.copy(alpha = 0.1f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(state.error, style = MaterialTheme.typography.bodySmall, color = palette.danger)
            }
        } else if (state.query.isNotBlank()) {
            Text(
                text = if (state.isSearching) {
                    "正在流式搜索文本内容（已扫描 ${state.scannedFiles} 个文件，命中 ${state.results.size} 个）..."
                } else {
                    "共扫描 ${state.scannedFiles} 个文件 · 在 ${state.results.size} 个文件中找到 $totalHits 处匹配"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        when {
            state.query.isBlank() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FindInPage,
                        contentDescription = null,
                        tint = palette.textMuted.copy(alpha = 0.55f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("全文内容搜索（Grep）", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "输入关键词或正则表达式，自动跳过二进制文件并定位行号",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }
            !state.isSearching && state.results.isEmpty() && state.error == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("未在当前目录及子目录文本文件中找到匹配内容", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.results, key = { it.node.path }) { res ->
                        ContentMatchCard(
                            result = res,
                            searchRootPath = searchRootPath,
                            onOpen = { onOpenFile(res.node) },
                            onLocate = { onLocateFolder(res.node) }
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ContentMatchCard(
    result: ContentSearchFileResult,
    searchRootPath: String,
    onOpen: () -> Unit,
    onLocate: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val relParent = result.node.parentPath
        .removePrefix(searchRootPath)
        .trimStart('/')
        .ifEmpty { "当前目录" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(palette.surfaceElevated)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(13.dp))
            .clickable(onClick = onOpen)
            .padding(vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileIconBadge(node = result.node, isSelected = false, size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.node.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = relParent,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(palette.accentSoft)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${result.totalHits} 处",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent
                )
            }
            IconButton(onClick = onLocate, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.FolderSpecial, contentDescription = "定位目录", tint = palette.textMuted, modifier = Modifier.size(17.dp))
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), thickness = 0.5.dp, color = palette.hairline)

        result.snippets.forEach { line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 3.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = "L${line.lineNumber}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = palette.textMuted,
                    modifier = Modifier.width(42.dp)
                )
                val annotated = buildAnnotatedString {
                    val s = line.matchStart.coerceIn(0, line.lineText.length)
                    val e = line.matchEnd.coerceIn(s, line.lineText.length)
                    append(line.lineText.substring(0, s))
                    if (e > s) {
                        withStyle(
                            SpanStyle(
                                color = palette.accent,
                                background = palette.accentSoft,
                                fontWeight = FontWeight.Bold
                            )
                        ) {
                            append(line.lineText.substring(s, e))
                        }
                    }
                    append(line.lineText.substring(e))
                }
                Text(
                    text = annotated,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
