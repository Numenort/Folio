package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.folio.files.data.FolioChangelog
import com.folio.files.data.FolioReleaseNote
import com.folio.files.ui.theme.FolioThemeTokens

/**
 * Refined What's New dialog displayed automatically once after each app update,
 * and openable anytime from the sidebar drawer to browse full release history.
 */
@Composable
fun ChangelogDialog(
    highlightedNotes: List<FolioReleaseNote>,
    showFullHistoryInitially: Boolean = false,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var showAll by remember(showFullHistoryInitially) { mutableStateOf(showFullHistoryInitially) }
    val displayedNotes = if (showAll) FolioChangelog.allReleases else highlightedNotes
    val latestVersion = displayedNotes.firstOrNull()?.versionName ?: ""

    FolioElegantDialog(
        onDismissRequest = onDismiss,
        title = if (showFullHistoryInitially) "Folio 更新日志" else "Folio v$latestVersion 更新日志",
        subtitle = if (showFullHistoryInitially) "完整版本演进记录" else "新版本亮点一览",
        icon = Icons.Rounded.AutoAwesome,
        maxWidthDp = 480,
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                displayedNotes.forEachIndexed { idx, note ->
                    if (idx > 0) {
                        HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(if (idx == 0) palette.surfaceSubtle.copy(alpha = 0.72f) else palette.canvas.copy(alpha = 0.55f))
                            .border(0.6.dp, if (idx == 0) palette.accent.copy(alpha = 0.25f) else palette.hairline, RoundedCornerShape(15.dp))
                            .padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (idx == 0) palette.accent else palette.surfaceElevated)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "v${note.versionName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (idx == 0) palette.surfaceElevated else palette.textSecondary
                                )
                            }
                            Text(
                                text = note.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                        }
                        note.highlights.forEach { bullet ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(if (idx == 0) palette.accent else palette.textMuted)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = bullet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }

                if (!showAll && displayedNotes.size < FolioChangelog.allReleases.size) {
                    TextButton(
                        onClick = { showAll = true },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text("查看更早历史版本", color = palette.accent)
                    }
                }
            }
        },
        actions = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .height(45.dp)
                ) {
                    Text(
                        text = if (showFullHistoryInitially) "关闭" else "知道了，开始体验",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    )
}
