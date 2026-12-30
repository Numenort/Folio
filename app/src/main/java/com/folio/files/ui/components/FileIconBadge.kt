package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import com.folio.files.ui.theme.FolioThemeTokens
import java.io.File

private val IconBadgeShape = RoundedCornerShape(11.dp)

private data class CategoryStyle(
    val icon: ImageVector,
    val tint: Color,
    val softBg: Color
)

private val CategoryStyleMap: Map<FileCategory, CategoryStyle> = mapOf(
    FileCategory.FOLDER to CategoryStyle(Icons.Rounded.Folder, Color(0xFF3B82F6), Color(0x213B82F6)),
    FileCategory.IMAGE to CategoryStyle(Icons.Rounded.Image, Color(0xFF8B5CF6), Color(0x218B5CF6)),
    FileCategory.VIDEO to CategoryStyle(Icons.Rounded.VideoFile, Color(0xFFF59E0B), Color(0x21F59E0B)),
    FileCategory.AUDIO to CategoryStyle(Icons.Rounded.AudioFile, Color(0xFF10B981), Color(0x2110B981)),
    FileCategory.PDF to CategoryStyle(Icons.Rounded.PictureAsPdf, Color(0xFFF43F5E), Color(0x21F43F5E)),
    FileCategory.DOCUMENT to CategoryStyle(Icons.Rounded.Description, Color(0xFF0EA5E9), Color(0x210EA5E9)),
    FileCategory.CODE to CategoryStyle(Icons.Rounded.Code, Color(0xFF06B6D4), Color(0x2106B6D4)),
    FileCategory.ARCHIVE to CategoryStyle(Icons.Rounded.FolderZip, Color(0xFF64748B), Color(0x2164748B)),
    FileCategory.APK to CategoryStyle(Icons.Rounded.Android, Color(0xFF22C55E), Color(0x2122C55E)),
    FileCategory.OTHER to CategoryStyle(Icons.AutoMirrored.Rounded.InsertDriveFile, Color(0xFF94A3B8), Color(0x2194A3B8))
)

@Composable
fun FileIconBadge(
    node: FileNode,
    isSelected: Boolean,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette

    if (isSelected) {
        Box(
            modifier = modifier
                .size(size)
                .clip(IconBadgeShape)
                .background(palette.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = Color.White,
                modifier = Modifier.size(size * 0.55f)
            )
        }
        return
    }

    val showMediaThumb = (node.isImage || node.isVideo) &&
        (node.backend == StorageBackend.LOCAL_POSIX || node.backend == StorageBackend.SD_CARD)

    if (showMediaThumb) {
        val context = LocalContext.current
        val thumbPx = remember(size) { (size.value * 2.2f).toInt().coerceAtLeast(88) }
        val request = remember(node.path, node.lastModified, thumbPx) {
            ImageRequest.Builder(context)
                .data(File(node.path))
                .size(thumbPx)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .crossfade(false)
                .memoryCacheKey("${node.path}_${node.lastModified}_$thumbPx")
                .build()
        }
        Box(
            modifier = modifier
                .size(size)
                .clip(IconBadgeShape)
                .background(palette.surfaceSubtle),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = request,
                contentDescription = node.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    val style = CategoryStyleMap[node.category] ?: CategoryStyleMap.getValue(FileCategory.OTHER)
    Box(
        modifier = modifier
            .size(size)
            .clip(IconBadgeShape)
            .background(style.softBg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = style.icon,
            contentDescription = node.category.name,
            tint = style.tint,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}
