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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.os.CancellationSignal
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import com.folio.files.ui.theme.FolioThemeTokens
import com.folio.files.util.FileFormatters
import com.folio.files.vault.VaultBiometricHelper
import com.folio.files.vault.VaultEntry
import com.folio.files.vault.VaultUiState

@Composable
fun VaultScreen(
    state: VaultUiState,
    onSetupVault: (pin: String, enableBiometric: Boolean) -> Unit,
    onUnlockWithPin: (String) -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onLockVault: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onChangePin: (oldPin: String, newPin: String) -> Unit,
    onOpenEntry: (VaultEntry) -> Unit,
    onRestoreEntries: (List<VaultEntry>) -> Unit,
    onRequestDeleteEntries: (List<VaultEntry>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bioAvailable = remember { VaultBiometricHelper.isBiometricAvailable(context) }

    when {
        !state.isInitialized -> VaultSetupView(
            bioAvailable = bioAvailable,
            isBusy = state.isBusy,
            error = state.error,
            onSetup = onSetupVault,
            modifier = modifier
        )
        !state.isUnlocked -> VaultLockedView(
            bioEnabled = state.isBiometricEnabled && bioAvailable,
            isBusy = state.isBusy,
            error = state.error,
            onUnlockWithPin = onUnlockWithPin,
            onPromptBiometric = { onBioError ->
                VaultBiometricHelper.authenticate(
                    context = context,
                    onSuccess = onUnlockWithBiometric,
                    onError = onBioError
                )
            },
            modifier = modifier
        )
        else -> VaultUnlockedView(
            state = state,
            bioAvailable = bioAvailable,
            onLockVault = onLockVault,
            onToggleBiometric = onToggleBiometric,
            onChangePin = onChangePin,
            onOpenEntry = onOpenEntry,
            onRestoreEntries = onRestoreEntries,
            onRequestDeleteEntries = onRequestDeleteEntries,
            modifier = modifier
        )
    }
}

@Composable
private fun VaultSetupView(
    bioAvailable: Boolean,
    isBusy: Boolean,
    error: String?,
    onSetup: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var enableBio by remember { mutableStateOf(bioAvailable) }
    var localErr by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(palette.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = palette.accent, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("初始化本地隐私保险箱", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "AES-256-GCM 硬件级加密存储，与系统相册、其他应用及电脑 USB 彻底隔离；切后台自动锁定并防截屏。",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textMuted,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(22.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.take(16); localErr = null },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = { Text("设置保险箱密码（4–16 位）") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = confirmPin,
            onValueChange = { confirmPin = it.take(16); localErr = null },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = { Text("再次确认密码") },
            modifier = Modifier.fillMaxWidth()
        )

        if (bioAvailable) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceElevated)
                    .clickable { enableBio = !enableBio }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("启用指纹 / 面容一键解锁", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    Text("基于 Android Keystore 硬件密钥封装", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                }
                Switch(checked = enableBio, onCheckedChange = { enableBio = it })
            }
        }

        val errMsg = localErr ?: error
        if (errMsg != null) {
            Spacer(Modifier.height(10.dp))
            Text(errMsg, style = MaterialTheme.typography.bodySmall, color = palette.danger)
        }

        Spacer(Modifier.height(18.dp))
        Button(
            enabled = !isBusy,
            onClick = {
                when {
                    pin.length < 4 -> localErr = "密码至少需要 4 位"
                    pin != confirmPin -> localErr = "两次输入的密码不一致"
                    else -> onSetup(pin, enableBio)
                }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
        ) {
            if (isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
            } else {
                Text("创建并进入保险箱", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun VaultLockedView(
    bioEnabled: Boolean,
    isBusy: Boolean,
    error: String?,
    onUnlockWithPin: (String) -> Unit,
    onPromptBiometric: (onBioError: (String) -> Unit) -> CancellationSignal?,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    var pin by remember { mutableStateOf("") }
    var bioError by remember { mutableStateOf<String?>(null) }
    var activeSignal by remember { mutableStateOf<CancellationSignal?>(null) }

    fun triggerBiometric() {
        bioError = null
        activeSignal?.cancel()
        activeSignal = onPromptBiometric { msg -> bioError = msg }
    }

    LaunchedEffect(bioEnabled) {
        if (bioEnabled) triggerBiometric()
    }

    DisposableEffect(Unit) {
        onDispose {
            activeSignal?.cancel()
            activeSignal = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(palette.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = palette.accent, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("隐私保险箱已锁定", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text("所有文件名与内容均处于 AES-256-GCM 加密状态", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)

        Spacer(Modifier.height(22.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.take(16); bioError = null },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = { Text("输入保险箱密码") },
            modifier = Modifier.fillMaxWidth()
        )
        val displayError = error ?: bioError
        if (displayError != null) {
            Spacer(Modifier.height(8.dp))
            Text(displayError, style = MaterialTheme.typography.bodySmall, color = palette.danger)
        }
        Spacer(Modifier.height(14.dp))
        Button(
            enabled = pin.length >= 4 && !isBusy,
            onClick = { onUnlockWithPin(pin) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
        ) {
            if (isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
            } else {
                Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("密码解锁", fontWeight = FontWeight.SemiBold)
            }
        }

        if (bioEnabled) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { triggerBiometric() },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("指纹 / 面容解锁", color = palette.accent)
            }
        }
    }
}

@Composable
private fun VaultUnlockedView(
    state: VaultUiState,
    bioAvailable: Boolean,
    onLockVault: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onChangePin: (String, String) -> Unit,
    onOpenEntry: (VaultEntry) -> Unit,
    onRestoreEntries: (List<VaultEntry>) -> Unit,
    onRequestDeleteEntries: (List<VaultEntry>) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = FolioThemeTokens.palette
    var selectedIds by remember(state.entries) { mutableStateOf<Set<String>>(emptySet()) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    val selectedEntries = remember(state.entries, selectedIds) {
        state.entries.filter { it.id in selectedIds }
    }
    val totalBytes = remember(state.entries) { state.entries.sumOf { it.sizeBytes.coerceAtLeast(0L) } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        Column(Modifier.fillMaxSize()) {
            // Security status bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = palette.success, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已解锁 · ${state.entries.size} 个加密文件 · ${FileFormatters.formatSize(totalBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "防截屏保护已生效 · 图片与文本纯内存解密预览",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                    }
                    IconButton(onClick = { showChangePinDialog = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Key, contentDescription = "修改密码", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    TextButton(onClick = onLockVault) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = palette.danger, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("锁定", color = palette.danger, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (bioAvailable) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("指纹 / 面容解锁", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.isBiometricEnabled,
                            onCheckedChange = onToggleBiometric
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

            if (state.isBusy && state.entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            } else if (state.entries.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = palette.textMuted.copy(alpha = 0.5f), modifier = Modifier.size(50.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("保险箱暂无文件", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "在文件列表长按多选或点右侧菜单「移入隐私保险箱」即可 AES-256 加密收纳",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = if (selectedEntries.isNotEmpty()) 112.dp else 84.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.entries, key = { it.id }) { entry ->
                        val selected = entry.id in selectedIds
                        val pseudoNode = remember(entry) {
                            FileNode(
                                path = entry.originalPath,
                                name = entry.originalName,
                                parentPath = "",
                                isDirectory = false,
                                size = entry.sizeBytes,
                                lastModified = entry.addedAtMs,
                                extension = entry.extension,
                                isHidden = false,
                                backend = StorageBackend.LOCAL_POSIX
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) palette.accentSoft.copy(alpha = 0.45f) else palette.surfaceElevated)
                                .clickable {
                                    if (selectedIds.isNotEmpty()) {
                                        selectedIds = if (selected) selectedIds - entry.id else selectedIds + entry.id
                                    } else {
                                        onOpenEntry(entry)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            selectedIds = if (selected) selectedIds - entry.id else selectedIds + entry.id
                                        }
                                ) {
                                    FileIconBadge(node = pseudoNode, isSelected = selected, size = 38.dp)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.originalName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FileFormatters.formatSize(entry.sizeBytes)} · AES-256 加密 · ${FileFormatters.formatRelativeDate(entry.addedAtMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textMuted
                                    )
                                }
                                IconButton(onClick = { onRestoreEntries(listOf(entry)) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Rounded.Output, contentDescription = "解密移出", tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onRequestDeleteEntries(listOf(entry)) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Rounded.DeleteForever, contentDescription = "彻底销毁", tint = palette.danger, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(start = 64.dp), thickness = 0.5.dp, color = palette.hairline)
                        }
                    }
                }
            }
        }

        if (selectedEntries.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(palette.surfaceElevated)
                    .border(0.5.dp, palette.hairline)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "已选 ${selectedEntries.size} 项",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            onRestoreEntries(selectedEntries)
                            selectedIds = emptySet()
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Output, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("移出还原")
                    }
                    Button(
                        onClick = {
                            onRequestDeleteEntries(selectedEntries)
                            selectedIds = emptySet()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger)
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("销毁")
                    }
                }
            }
        }
    }

    if (showChangePinDialog) {
        ChangeVaultPinDialog(
            onConfirm = { oldPin, newPin ->
                onChangePin(oldPin, newPin)
                showChangePinDialog = false
            },
            onDismiss = { showChangePinDialog = false }
        )
    }
}

@Composable
private fun ChangeVaultPinDialog(
    onConfirm: (oldPin: String, newPin: String) -> Unit,
    onDismiss: () -> Unit
) {
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    FolioElegantDialog(
        onDismissRequest = onDismiss,
        title = "修改保险箱密码",
        subtitle = "重新加密 AES-256 保险箱主密钥",
        icon = Icons.Rounded.Key,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = oldPin,
                    onValueChange = { oldPin = it.take(16); err = null },
                    singleLine = true,
                    shape = RoundedCornerShape(13.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("原密码") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it.take(16); err = null },
                    singleLine = true,
                    shape = RoundedCornerShape(13.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("新密码（4–16 位）") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (err != null) {
                    Text(err!!, style = MaterialTheme.typography.labelSmall, color = FolioThemeTokens.palette.danger)
                }
            }
        },
        actions = {
            FolioDialogActionBar(
                dismissLabel = "取消",
                confirmLabel = "确认修改",
                confirmEnabled = oldPin.isNotEmpty() && newPin.length >= 4,
                onDismiss = onDismiss,
                onConfirm = {
                    if (newPin.length < 4) err = "新密码至少 4 位"
                    else onConfirm(oldPin, newPin)
                }
            )
        }
    )
}
