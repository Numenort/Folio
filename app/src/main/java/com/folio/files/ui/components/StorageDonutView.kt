package com.folio.files.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.engine.DonutChartMath
import com.folio.files.model.DirectoryAccessState
import com.folio.files.model.DonutSlice
import com.folio.files.model.FileNode
import com.folio.files.model.StorageAnalysisState
import com.folio.files.model.StorageUsageItem
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.ui.theme.LocalFolioAdaptiveMetrics
import com.folio.files.util.FileFormatters
import java.util.Locale

private val DonutSliceColors = listOf(
    Color(0xFF3B82F6), // Cobalt Blue
    Color(0xFF8B5CF6), // Indigo Violet
    Color(0xFFF43F5E), // Rose Coral
    Color(0xFFF59E0B), // Warm Amber
    Color(0xFF10B981), // Emerald Mint
    Color(0xFF06B6D4), // Cyan Teal
    Color(0xFFEC4899), // Fuchsia Pink
    Color(0xFF94A3B8), // Soft Slate ("其他")
    Color(0xFF64748B)  // Muted Graphite ("应用与系统占用")
)

fun donutColorForIndex(index: Int): Color =
    DonutSliceColors[index.coerceIn(0, DonutSliceColors.lastIndex)]

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StorageDonutView(
    currentTitle: String,
    canNavigateUp: Boolean,
    accessState: DirectoryAccessState,
    analysis: StorageAnalysisState,
    onSliceClick: (DonutSlice) -> Unit,
    onItemClick: (StorageUsageItem) -> Unit,
    onItemLongClick: (FileNode) -> Unit,
    onNavigateUp: () -> Unit,
    onForceRefresh: () -> Unit,
    onCloseChartMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val adaptive = LocalFolioAdaptiveMetrics.current

    if (accessState != DirectoryAccessState.ACCESSIBLE &&
        accessState != DirectoryAccessState.PARTIAL_SAF_ACCESS
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(palette.canvas)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = analysis.errorMessage ?: "请先授权访问该目录以统计空间占用",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
        }
        return
    }

    if (adaptive.useSideBySideAnalytics) {
        // TABLET LANDSCAPE: Side-by-side Donut Chart (left) + Ranked Usage Breakdown (right)
        Row(
            modifier = modifier
                .fillMaxSize()
                .background(palette.canvas)
        ) {
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 92.dp)
            ) {
                DonutSummaryCard(
                    currentTitle = currentTitle,
                    canNavigateUp = canNavigateUp,
                    analysis = analysis,
                    onSliceClick = onSliceClick,
                    onNavigateUp = onNavigateUp,
                    onForceRefresh = onForceRefresh,
                    onCloseChartMode = onCloseChartMode
                )
            }
            VerticalDivider(thickness = 0.5.dp, color = palette.hairline)
            LazyColumn(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 92.dp)
            ) {
                item(key = "__breakdown_header__") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "按空间占用排序",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${analysis.rankedItems.size} 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
                if (analysis.rankedItems.isEmpty() && !analysis.isScanning) {
                    item(key = "__empty_usage__") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = palette.textMuted.copy(alpha = 0.6f),
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "当前目录为空",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textMuted
                            )
                        }
                    }
                } else {
                    items(
                        items = analysis.rankedItems,
                        key = { it.path },
                        contentType = { if (it.isDirectory) "usage_dir" else "usage_file" }
                    ) { item ->
                        StorageUsageBreakdownRow(
                            item = item,
                            onClick = { onItemClick(item) },
                            onLongClick = { item.node?.let(onItemLongClick) }
                        )
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas),
        contentPadding = PaddingValues(top = 12.dp, bottom = 92.dp)
    ) {
        item(key = "__donut_card__") {
            DonutSummaryCard(
                currentTitle = currentTitle,
                canNavigateUp = canNavigateUp,
                analysis = analysis,
                onSliceClick = onSliceClick,
                onNavigateUp = onNavigateUp,
                onForceRefresh = onForceRefresh,
                onCloseChartMode = onCloseChartMode,
                modifier = Modifier.padding(horizontal = 14.dp)
            )
        }

        item(key = "__breakdown_header__") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "按空间占用排序",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${analysis.rankedItems.size} 项",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
        }

        if (analysis.rankedItems.isEmpty() && !analysis.isScanning) {
            item(key = "__empty_usage__") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = palette.textMuted.copy(alpha = 0.6f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "当前目录为空",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textMuted
                    )
                }
            }
        } else {
            items(
                items = analysis.rankedItems,
                key = { it.path },
                contentType = { if (it.isDirectory) "usage_dir" else "usage_file" }
            ) { item ->
                StorageUsageBreakdownRow(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongClick = { item.node?.let(onItemLongClick) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DonutSummaryCard(
    currentTitle: String,
    canNavigateUp: Boolean,
    analysis: StorageAnalysisState,
    onSliceClick: (DonutSlice) -> Unit,
    onNavigateUp: () -> Unit,
    onForceRefresh: () -> Unit,
    onCloseChartMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val sweepAnim = remember(analysis.path) { Animatable(0f) }

    LaunchedEffect(analysis.path) {
        sweepAnim.snapTo(0f)
        sweepAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing)
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.surfaceElevated)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        // Header strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "空间占用圆环",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (analysis.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.6.dp,
                            color = palette.accent
                        )
                        Text(
                            text = "正在扫描统计...",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent
                        )
                    } else if (analysis.includesRestrictedAndroidDirs) {
                        Text(
                            text = "已含 Android/data 与 obb · 点击扇区或目录可下钻",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.success
                        )
                    } else if (analysis.skippedRestrictedAndroidDirs) {
                        Text(
                            text = "未含 Android/data 与 obb（连接 Shizuku 可补全统计）",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.warning
                        )
                    } else {
                        Text(
                            text = "点击扇区或下方目录即可下钻查看",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }
            }
            IconButton(
                onClick = onForceRefresh,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "重新扫描",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = onCloseChartMode,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "退出圆环模式",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Interactive Donut Ring
        val ringDiameter = 216.dp
        val strokeWidthDp = 30.dp
        val density = LocalDensity.current

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ringDiameter),
            contentAlignment = Alignment.Center
        ) {
            val strokePx = with(density) { strokeWidthDp.toPx() }
            val touchSlopPx = with(density) { 16.dp.toPx() }
            val trackColor = palette.surfaceSubtle

            Canvas(
                modifier = Modifier
                    .size(ringDiameter)
                    .pointerInput(analysis.slices, canNavigateUp) {
                        detectTapGestures { tapOffset ->
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val outerR = minOf(size.width, size.height) / 2f
                            val innerR = (outerR - strokePx).coerceAtLeast(0f)
                            val hit = DonutChartMath.hitTest(
                                tapX = tapOffset.x,
                                tapY = tapOffset.y,
                                centerX = cx,
                                centerY = cy,
                                innerRadiusPx = innerR,
                                outerRadiusPx = outerR,
                                slices = analysis.slices,
                                touchSlopPx = touchSlopPx
                            )
                            when (hit.zone) {
                                DonutChartMath.HitZoneType.CENTER_HOLE -> {
                                    if (canNavigateUp) onNavigateUp()
                                }
                                DonutChartMath.HitZoneType.SLICE -> {
                                    hit.slice?.let(onSliceClick)
                                }
                                DonutChartMath.HitZoneType.NONE -> Unit
                            }
                        }
                    }
            ) {
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                val topLeft = Offset(inset, inset)
                val strokeStyle = Stroke(width = strokePx, cap = StrokeCap.Butt)

                // Base background track ring
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = strokeStyle
                )

                val progress = sweepAnim.value
                val sliceCount = analysis.slices.size
                val gapDeg = if (sliceCount > 1) 1.8f else 0f

                for (slice in analysis.slices) {
                    val animatedSweep = (slice.sweepAngleDeg * progress - gapDeg).coerceAtLeast(0.8f)
                    if (slice.sweepAngleDeg * progress <= 0.1f) continue
                    val start = -90f + (slice.startAngleDeg + 90f) * progress + gapDeg / 2f
                    drawArc(
                        color = donutColorForIndex(slice.colorIndex),
                        startAngle = start,
                        sweepAngle = animatedSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = strokeStyle
                    )
                }
            }

            // Center hole readout (tapping center navigates up to parent ring)
            Column(
                modifier = Modifier
                    .size(ringDiameter - strokeWidthDp * 2 - 14.dp)
                    .clip(CircleShape)
                    .then(if (canNavigateUp) Modifier.clickable(onClick = onNavigateUp) else Modifier)
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = currentTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = FileFormatters.formatSize(analysis.totalBytes),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                if (canNavigateUp) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accentSoft.copy(alpha = 0.7f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "返回上级",
                            tint = palette.accent,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = "返回上级",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent
                        )
                    }
                } else if (analysis.volumeTotalBytes > 0L && analysis.systemAndAppsBytes > 0L) {
                    Text(
                        text = "共 ${FileFormatters.formatSize(analysis.volumeTotalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                } else if (analysis.totalFileCount > 0) {
                    Text(
                        text = "${analysis.totalFileCount} 个文件",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }
        }

        // Volume reconciliation strip when showing disk-total vs user files
        if (!analysis.isScanning && analysis.systemAndAppsBytes > 0L) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surfaceSubtle.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "存储文件 ${FileFormatters.formatSize(analysis.scannedUserBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                Text(
                    text = "应用与系统 ${FileFormatters.formatSize(analysis.systemAndAppsBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
        }

        // Interactive Legend Chips
        if (analysis.slices.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                analysis.slices.forEach { slice ->
                    val pctText = formatPercent(slice.fraction)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.surfaceSubtle.copy(alpha = 0.85f))
                            .clickable { onSliceClick(slice) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(donutColorForIndex(slice.colorIndex))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = slice.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = pctText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageUsageBreakdownRow(
    item: StorageUsageItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val sliceColor = donutColorForIndex(item.colorIndex)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceElevated)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(sliceColor)
            )
            Spacer(Modifier.width(10.dp))

            if (item.node != null) {
                FileIconBadge(
                    node = item.node,
                    isSelected = false,
                    size = 36.dp
                )
                Spacer(Modifier.width(11.dp))
            } else if (item.isSystemVirtual) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(sliceColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = sliceColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(11.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (item.isDirectory) FontWeight.Medium else FontWeight.Normal,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.node?.appLabel != null) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.accentSoft)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = item.node.appLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (item.subtitleOverride != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.subtitleOverride,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                // Proportional bar matching slice color
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceSubtle)
                ) {
                    val fillFraction = item.fraction.coerceIn(0.015f, 1f)
                    if (item.bytes > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fillFraction)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(sliceColor)
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = FileFormatters.formatSize(item.bytes),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = formatPercent(item.fraction),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }

            if (item.isDirectory) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "进入文件夹",
                    tint = palette.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 33.dp),
            thickness = 0.5.dp,
            color = palette.hairline
        )
    }
}

private fun formatPercent(fraction: Float): String {
    val pct = (fraction * 100f).coerceIn(0f, 100f)
    return when {
        pct <= 0f -> "0%"
        pct < 0.1f -> "<0.1%"
        pct >= 10f -> String.format(Locale.US, "%.0f%%", pct)
        else -> String.format(Locale.US, "%.1f%%", pct)
    }
}
