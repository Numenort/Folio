package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters
import com.folio.files.util.PhotoExifInfo
import kotlin.math.roundToInt

@Immutable
data class PhotoExifSheetState(
    val node: FileNode,
    val isLoading: Boolean = true,
    val isScrubbing: Boolean = false,
    val info: PhotoExifInfo? = null,
    val error: String? = null
)

@Composable
fun PhotoExifBottomSheet(
    state: PhotoExifSheetState,
    onExportCleanCopy: (FileNode) -> Unit,
    onStripInPlace: (FileNode) -> Unit,
    onShareCleanCopy: (FileNode) -> Unit,
    onCopiedToast: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    val clipboard = LocalClipboardManager.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            Text(
                text = "照片 EXIF 与隐私信息",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            Text(
                text = state.node.name,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(12.dp))

            when {
                state.isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    }
                }
                state.error != null -> {
                    Text(state.error, style = MaterialTheme.typography.bodySmall, color = palette.danger)
                }
                state.info != null -> {
                    val info = state.info
                    val bannerColor = when {
                        info.hasGps -> palette.danger
                        info.hasSensitivePrivacyData -> palette.warning
                        else -> palette.success
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(bannerColor.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when {
                                info.hasGps -> Icons.Rounded.LocationOn
                                info.hasSensitivePrivacyData -> Icons.Rounded.GppMaybe
                                else -> Icons.Rounded.CheckCircle
                            },
                            contentDescription = null,
                            tint = bannerColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    info.hasGps -> "包含 GPS 精确地理位置坐标"
                                    info.hasSensitivePrivacyData -> "含拍摄设备与时间信息（无 GPS 定位）"
                                    else -> "未检测到定位或机型隐私信息"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = bannerColor
                            )
                            if (info.gpsFormatted != null) {
                                val altPart = info.altitudeMeters?.let { " · 海拔 ${it.roundToInt()}m" }.orEmpty()
                                Text(
                                    text = "${info.gpsFormatted}$altPart（点此复制坐标）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    modifier = Modifier.clickable {
                                        clipboard.setText(AnnotatedString("${info.gpsLatitude}, ${info.gpsLongitude}"))
                                        onCopiedToast("已复制经纬度坐标")
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                    Spacer(Modifier.height(8.dp))

                    ExifRow("大小与分辨率", listOfNotNull(FileFormatters.formatSize(info.fileSizeBytes), info.dimensions).joinToString(" · "))
                    info.dateTimeOriginal?.let { ExifRow("拍摄时间", it) }
                    info.cameraModel?.let { ExifRow("相机机型", it) }
                    info.lensModel?.let { ExifRow("镜头信息", it) }
                    info.exposureSummary?.let { ExifRow("曝光参数", it) }
                    info.software?.let { ExifRow("处理软件", it) }
                    info.authorOrComment?.let { ExifRow("作者 / 备注", it) }

                    Spacer(Modifier.height(14.dp))
                    Button(
                        enabled = !state.isScrubbing,
                        onClick = { onExportCleanCopy(state.node) },
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        if (state.isScrubbing) {
                            CircularProgressIndicator(modifier = Modifier.size(17.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("一键生成无隐私副本（无损）", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = !state.isScrubbing,
                            onClick = { onShareCleanCopy(state.node) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("去隐私分享")
                        }
                        OutlinedButton(
                            enabled = !state.isScrubbing && info.hasSensitivePrivacyData,
                            onClick = { onStripInPlace(state.node) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "原地抹除原图",
                                color = if (info.hasSensitivePrivacyData) palette.danger else palette.textMuted
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun ExifRow(label: String, value: String) {
    val palette = FolioThemeTokens.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = palette.textMuted,
            modifier = Modifier.width(96.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
    }
}
