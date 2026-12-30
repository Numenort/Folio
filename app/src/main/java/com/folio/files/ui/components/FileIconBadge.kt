package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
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
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import com.folio.files.ui.theme.FolioThemeTokens
import java.io.File

@Composable
fun FileIconBadge(
    node: FileNode,
    isSelected: Boolean,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    val shape = RoundedCornerShape(11.dp)

    if (isSelected) {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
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
        val thumbPx = remember(size) { (size.value * 2.5f).toInt().coerceAtLeast(96) }
        val request = remember(node.path, node.lastModified, thumbPx) {
            ImageRequest.Builder(context)
                .data(File(node.path))
                .size(thumbPx)
                .memoryCacheKey("${node.path}_${node.lastModified}_$thumbPx")
                .build()
        }
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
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

    val (icon, tint) = categoryVisual(node.category)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(tint.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = node.category.name,
            tint = tint,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

fun categoryVisual(category: FileCategory): Pair<ImageVector, Color> = when (category) {
    FileCategory.FOLDER -> Icons.Rounded.Folder to Color(0xFF3B82F6)
    FileCategory.IMAGE -> Icons.Rounded.Image to Color(0xFF8B5CF6)
    FileCategory.VIDEO -> Icons.Rounded.VideoFile to Color(0xFFF59E0B)
    FileCategory.AUDIO -> Icons.Rounded.AudioFile to Color(0xFF10B981)
    FileCategory.PDF -> Icons.Rounded.PictureAsPdf to Color(0xFFF43F5E)
    FileCategory.DOCUMENT -> Icons.Rounded.Description to Color(0xFF0EA5E9)
    FileCategory.CODE -> Icons.Rounded.Code to Color(0xFF06B6D4)
    FileCategory.ARCHIVE -> Icons.Rounded.FolderZip to Color(0xFF64748B)
    FileCategory.APK -> Icons.Rounded.Android to Color(0xFF22C55E)
    FileCategory.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile to Color(0xFF94A3B8)
}
