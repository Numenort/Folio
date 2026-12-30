package com.folio.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.engine.BatchRenameMode
import com.folio.files.engine.BatchRenamePlanItem
import com.folio.files.engine.BatchRenameSpec
import com.folio.files.engine.BatchRenamer
import com.folio.files.engine.CaseMode
import com.folio.files.engine.DateRenamePattern
import com.folio.files.model.FileNode
import com.folio.files.ui.theme.FolioThemeTokens

@Composable
fun BatchRenameSheet(
    targets: List<FileNode>,
    existingSiblingNames: Set<String>,
    onConfirm: (List<BatchRenamePlanItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var spec by remember(targets) { mutableStateOf(BatchRenameSpec()) }

    val (plan, specError) = remember(targets, existingSiblingNames, spec) {
        BatchRenamer.previewRenames(targets, existingSiblingNames, spec)
    }
    val changedCount = remember(plan) { plan.count { it.hasChanged && it.conflictError == null } }
    val conflictCount = remember(plan) { plan.count { it.conflictError != null } }
    val canApply = specError == null && conflictCount == 0 && changedCount > 0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "批量重命名（已选 ${targets.size} 项）",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "实时预览改名结果，自动检测重名冲突",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }

            Spacer(Modifier.height(10.dp))

            // Mode switcher pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BatchRenameMode.entries.forEach { mode ->
                    val active = spec.mode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) palette.accent else palette.surfaceSubtle)
                            .clickable { spec = spec.copy(mode = mode) }
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) Color.White else palette.textSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Mode-specific configuration controls
            when (spec.mode) {
                BatchRenameMode.FIND_REPLACE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = spec.findText,
                            onValueChange = { spec = spec.copy(findText = it) },
                            singleLine = true,
                            label = { Text(if (spec.useRegex) "正则表达式" else "查找内容") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = spec.replaceText,
                            onValueChange = { spec = spec.copy(replaceText = it) },
                            singleLine = true,
                            label = { Text("替换为") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RenameToggleChip("正则", spec.useRegex) { spec = spec.copy(useRegex = !spec.useRegex) }
                        RenameToggleChip("区分大小写", spec.caseSensitive) { spec = spec.copy(caseSensitive = !spec.caseSensitive) }
                        RenameToggleChip("包含扩展名", spec.includeExtension) { spec = spec.copy(includeExtension = !spec.includeExtension) }
                    }
                }
                BatchRenameMode.ADD_AFFIX -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = spec.prefix,
                            onValueChange = { spec = spec.copy(prefix = it) },
                            singleLine = true,
                            label = { Text("添加前缀") },
                            placeholder = { Text("如 2026_") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = spec.suffix,
                            onValueChange = { spec = spec.copy(suffix = it) },
                            singleLine = true,
                            label = { Text("添加后缀（扩展名前）") },
                            placeholder = { Text("如 _备份") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                BatchRenameMode.SEQUENCE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = spec.sequenceBase,
                            onValueChange = { spec = spec.copy(sequenceBase = it) },
                            enabled = !spec.sequenceKeepOriginal,
                            singleLine = true,
                            label = { Text("名称前缀") },
                            placeholder = { Text("如 旅行") },
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = spec.sequenceStart.toString(),
                            onValueChange = { txt ->
                                val num = txt.filter { it.isDigit() }.toIntOrNull() ?: 0
                                spec = spec.copy(sequenceStart = num)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            label = { Text("起始号") },
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RenameToggleChip("保留原名+序号", spec.sequenceKeepOriginal) {
                            spec = spec.copy(sequenceKeepOriginal = !spec.sequenceKeepOriginal)
                        }
                        listOf(2 to "2位(01)", 3 to "3位(001)", 4 to "4位(0001)").forEach { (digits, lbl) ->
                            RenameToggleChip(lbl, spec.sequencePadDigits == digits) {
                                spec = spec.copy(sequencePadDigits = digits)
                            }
                        }
                    }
                }
                BatchRenameMode.DATE_FORMAT -> {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DateRenamePattern.entries.forEach { p ->
                            RenameToggleChip(p.label, spec.datePattern == p) {
                                spec = spec.copy(datePattern = p)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RenameToggleChip("日期 + 原文件名", spec.dateKeepOriginal) {
                            spec = spec.copy(dateKeepOriginal = true)
                        }
                        RenameToggleChip("仅日期命名（自动防重名）", !spec.dateKeepOriginal) {
                            spec = spec.copy(dateKeepOriginal = false)
                        }
                    }
                }
                BatchRenameMode.CASE_CONVERT -> {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CaseMode.entries.forEach { cm ->
                            RenameToggleChip(cm.label, spec.caseMode == cm) {
                                spec = spec.copy(caseMode = cm)
                            }
                        }
                        RenameToggleChip("同时改扩展名", spec.includeExtension) {
                            spec = spec.copy(includeExtension = !spec.includeExtension)
                        }
                    }
                }
            }

            if (specError != null) {
                Spacer(Modifier.height(8.dp))
                Text(specError, style = MaterialTheme.typography.bodySmall, color = palette.danger)
            }

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "实时预览（将更改 $changedCount / ${targets.size} 项）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f)
                )
                if (conflictCount > 0) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.danger, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("$conflictCount 处冲突", style = MaterialTheme.typography.labelSmall, color = palette.danger)
                }
            }
            Spacer(Modifier.height(6.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceSubtle.copy(alpha = 0.65f))
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
            ) {
                items(plan, key = { it.node.path }) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = item.oldName,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = if (item.conflictError != null) palette.danger else if (item.hasChanged) palette.success else palette.textMuted,
                                modifier = Modifier
                                    .padding(horizontal = 6.dp)
                                    .size(14.dp)
                            )
                            Text(
                                text = item.newName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (item.hasChanged) FontWeight.SemiBold else FontWeight.Normal,
                                color = when {
                                    item.conflictError != null -> palette.danger
                                    item.hasChanged -> palette.accent
                                    else -> palette.textMuted
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (item.conflictError != null) {
                            Text(
                                text = item.conflictError,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.danger
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                enabled = canApply,
                onClick = {
                    onConfirm(plan)
                    onDismiss()
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Text(
                    text = if (canApply) "执行批量重命名（$changedCount 项）" else "无可应用更改或存在冲突",
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun RenameToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) palette.accentSoft else palette.surfaceSubtle)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) palette.accent else palette.textSecondary
        )
    }
}
