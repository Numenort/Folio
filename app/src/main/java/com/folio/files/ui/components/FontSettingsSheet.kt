package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.folio.files.data.AppFontConfig
import com.folio.files.data.AppFontPreset
import com.folio.files.data.AppFontScale
import com.folio.files.data.CustomFontItem
import com.folio.files.data.CustomFontManager
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters

/**
 * Interactive Typography Studio Bottom Sheet:
 * - Live real-time preview card rendered in the active font + scale
 * - 5 curated built-in typography styles (each rendered in its own real font family!)
 * - Unlimited local `.ttf` / `.otf` / `.ttc` font import library with 1-tap switching & removal
 * - 4-step global font scale selector (92% / 100% / 108% / 116%)
 */
@Composable
fun FontStudioBottomSheet(
    fontConfig: AppFontConfig,
    installedCustomFonts: List<CustomFontItem>,
    onSelectPreset: (AppFontPreset) -> Unit,
    onSelectCustomFont: (CustomFontItem) -> Unit,
    onDeleteCustomFont: (CustomFontItem) -> Unit,
    onSelectFontScale: (AppFontScale) -> Unit,
    onImportFontFile: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val builtInPresets = remember {
        listOf(
            AppFontPreset.SYSTEM,
            AppFontPreset.HUMANIST_SANS,
            AppFontPreset.EDITORIAL_SERIF,
            AppFontPreset.CODE_MONO,
            AppFontPreset.AIRY_LIGHT
        )
    }

    FolioElegantBottomSheet(onDismissRequest = onDismiss) {
        FolioSheetHeader(
            title = "字体与排版风格",
            subtitle = "内置 5 款风格 · 支持导入任意 .ttf / .otf 字体",
            icon = Icons.Rounded.TextFields
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Live Editorial Preview Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                palette.accentSoft.copy(alpha = 0.42f),
                                palette.surfaceSubtle.copy(alpha = 0.72f)
                            )
                        )
                    )
                    .border(0.8.dp, palette.accent.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "实时排版预览",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    val activeName = if (fontConfig.preset == AppFontPreset.CUSTOM) {
                        installedCustomFonts.firstOrNull { it.filePath == fontConfig.customFontPath }?.displayName
                            ?: "自定义字体"
                    } else {
                        fontConfig.preset.label
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.surfaceElevated.copy(alpha = 0.85f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$activeName · ${fontConfig.fontScale.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }

                Text(
                    text = "Folio 本地文件系统 · 优雅排版",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceElevated.copy(alpha = 0.9f))
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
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
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "年度设计作品集_2027.pdf",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "128.4 MB · 刚刚 · /Download/Design",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Font Scale Segmented Selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "字号比例",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(palette.surfaceSubtle)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    AppFontScale.entries.forEach { scale ->
                        val selected = fontConfig.fontScale == scale
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) palette.surfaceElevated else Color.Transparent)
                                .border(
                                    width = if (selected) 0.5.dp else 0.dp,
                                    color = if (selected) palette.hairline else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectFontScale(scale) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${scale.label} ${(scale.scale * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) palette.accent else palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Built-in Curated Typography Cards (2-column grid)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "内置精选风格",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary
                )
                builtInPresets.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { preset ->
                            val selected = fontConfig.preset == preset
                            val cardFamily = CustomFontManager.resolveBuiltInFamily(preset)
                            val cardWeight = CustomFontManager.resolveBodyWeight(preset)
                            FontStyleCard(
                                title = preset.label,
                                subtitle = preset.subtitle,
                                previewText = preset.samplePreview,
                                previewFamily = cardFamily,
                                previewWeight = cardWeight,
                                selected = selected,
                                onClick = { onSelectPreset(preset) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            // Custom Imported Fonts Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "我的本地字体库",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary
                        )
                        Text(
                            text = "支持导入霞鹜文楷、苹方、思源宋体等 .ttf / .otf 字体",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onImportFontFile,
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("从手机导入字体文件（.ttf / .otf）", fontWeight = FontWeight.SemiBold)
                }

                if (installedCustomFonts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(palette.surfaceSubtle.copy(alpha = 0.55f))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = "小技巧：在 Folio 任意文件夹里长按 .ttf / .otf 字体文件，也可直接点击「设为 Folio 应用字体」。",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                } else {
                    installedCustomFonts.forEach { fontItem ->
                        val selected = fontConfig.preset == AppFontPreset.CUSTOM &&
                            fontConfig.customFontPath == fontItem.filePath
                        val loadedFamily = remember(fontItem.filePath) {
                            CustomFontManager.loadFontFamily(fontItem.filePath) ?: FontFamily.Default
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) palette.accentSoft.copy(alpha = 0.45f)
                                    else palette.surfaceSubtle.copy(alpha = 0.65f)
                                )
                                .border(
                                    width = if (selected) 1.2.dp else 0.5.dp,
                                    color = if (selected) palette.accent else palette.hairline,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectCustomFont(fontItem) }
                                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) palette.accent else palette.surfaceElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Aa",
                                    fontFamily = loadedFamily,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else palette.textPrimary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fontItem.displayName,
                                    fontFamily = loadedFamily,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "优雅中文 123 · ${FileFormatters.formatSize(fontItem.sizeBytes)}",
                                    fontFamily = loadedFamily,
                                    fontSize = 11.5.sp,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "使用中",
                                    tint = palette.accent,
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { onDeleteCustomFont(fontItem) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "移除字体",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun FontStyleCard(
    title: String,
    subtitle: String,
    previewText: String,
    previewFamily: FontFamily,
    previewWeight: FontWeight,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(
                if (selected) palette.accentSoft.copy(alpha = 0.45f)
                else palette.surfaceSubtle.copy(alpha = 0.65f)
            )
            .border(
                width = if (selected) 1.3.dp else 0.5.dp,
                color = if (selected) palette.accent else palette.hairline,
                shape = RoundedCornerShape(15.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Aa",
                fontFamily = previewFamily,
                fontWeight = if (previewWeight == FontWeight.Light) FontWeight.Normal else FontWeight.Bold,
                fontSize = 18.sp,
                color = if (selected) palette.accent else palette.textPrimary
            )
            Spacer(Modifier.weight(1f))
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
            }
        }
        Text(
            text = title,
            fontFamily = previewFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.5.sp,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = previewText,
            fontFamily = previewFamily,
            fontWeight = previewWeight,
            fontSize = 11.5.sp,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
