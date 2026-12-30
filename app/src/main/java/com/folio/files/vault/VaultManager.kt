package com.folio.files.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.Immutable
import com.folio.files.engine.PathRouter
import com.folio.files.engine.UnifiedFileEngine
import com.folio.files.model.FileCategory
import com.folio.files.model.FileNode
import com.folio.files.util.SimpleJson
import com.folio.files.util.SimpleJson.bool
import com.folio.files.util.SimpleJson.longVal
import com.folio.files.util.SimpleJson.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Arrays
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Immutable
data class VaultEntry(
    val id: String,
    val originalName: String,
    val originalPath: String,
    val sizeBytes: Long,
    val addedAtMs: Long,
    val extension: String = PathRouter.extensionOf(originalName, false),
    val category: FileCategory = FileCategory.from(extension, false)
) {
    val isImage: Boolean get() = category == FileCategory.IMAGE
    val isPdf: Boolean get() = category == FileCategory.PDF
    val isTextPreviewable: Boolean get() = FileCategory.isTextPreviewable(extension)
}

@Immutable
data class VaultUiState(
    val isInitialized: Boolean = false,
    val isUnlocked: Boolean = false,
    val isBiometricEnabled: Boolean = false,
    val isBusy: Boolean = false,
    val entries: List<VaultEntry> = emptyList(),
    val error: String? = null
)

/**
 * Hardware-backed Android Keystore wrapper for biometric-unlocked DEK storage.
 * Injectable so unit tests can verify VaultManager cleanly on pure JVM.
 */
interface VaultHardwareKeyWrapper {
    fun wrapKey(plainDek: ByteArray): ByteArray
    fun unwrapKey(wrapped: ByteArray): ByteArray
}

object AndroidKeystoreVaultWrapper : VaultHardwareKeyWrapper {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "folio_vault_bio_kek_v1"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        kg.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    override fun wrapKey(plainDek: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plainDek)
        return ByteArray(1 + iv.size + ct.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ct, 0, this, 1 + iv.size, ct.size)
        }
    }

    override fun unwrapKey(wrapped: ByteArray): ByteArray {
        if (wrapped.size < 14) throw SecurityException("生物识别密钥封装损坏")
        val ivLen = wrapped[0].toInt() and 0xFF
        val iv = wrapped.copyOfRange(1, 1 + ivLen)
        val ct = wrapped.copyOfRange(1 + ivLen, wrapped.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }
}

/**
 * Local AES-256-GCM Privacy Vault stored inside app-private storage (`filesDir/vault/`).
 *
 * Properties:
 * - Invisible to system Gallery, MediaStore, other apps, and USB MTP transfer.
 * - Both file blobs AND the filename/path metadata index (`vault_index.enc`) are AES-256-GCM encrypted.
 * - Images & text decrypt straight into RAM for zero-disk-residue viewing; locking wipes DEK bytes immediately.
 */
class VaultManager(
    private val vaultDir: File,
    private val ephemeralDir: File,
    private val hardwareWrapper: VaultHardwareKeyWrapper = AndroidKeystoreVaultWrapper
) {
    private val mutex = Mutex()
    private val configFile: File get() = File(vaultDir, "vault_config.json")
    private val indexFile: File get() = File(vaultDir, "vault_index.enc")
    private val blobsDir: File get() = File(vaultDir, "blobs")

    @Volatile
    private var activeDek: ByteArray? = null

    private val _state = MutableStateFlow(loadInitialLockedState())
    val state: StateFlow<VaultUiState> = _state.asStateFlow()

    private fun loadInitialLockedState(): VaultUiState {
        val cfg = readConfig()
        return VaultUiState(
            isInitialized = cfg != null,
            isUnlocked = false,
            isBiometricEnabled = cfg?.biometricEnabled == true
        )
    }

    fun isInitialized(): Boolean = configFile.exists()

    fun isUnlocked(): Boolean = activeDek != null

    suspend fun setupNewVault(pin: String, enableBiometric: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                require(pin.length in 4..16) { "保险箱密码长度需为 4–16 位" }
                vaultDir.mkdirs()
                blobsDir.mkdirs()
                val dek = VaultCrypto.generateRandomKey()
                val salt = VaultCrypto.generateSalt()
                val pinKek = VaultCrypto.deriveKeyFromPin(pin, salt)
                val pinWrapped = try {
                    VaultCrypto.encryptBlob(dek, pinKek)
                } finally {
                    Arrays.fill(pinKek, 0)
                }

                val bioWrapped = if (enableBiometric) {
                    runCatching { hardwareWrapper.wrapKey(dek) }.getOrNull()
                } else null

                writeConfig(
                    VaultConfig(
                        saltB64 = VaultCrypto.toBase64(salt),
                        pinWrappedDekB64 = VaultCrypto.toBase64(pinWrapped),
                        biometricEnabled = bioWrapped != null,
                        bioWrappedDekB64 = bioWrapped?.let { VaultCrypto.toBase64(it) }
                    )
                )
                writeEncryptedIndex(dek, emptyList())
                replaceActiveDek(dek)
                _state.value = VaultUiState(
                    isInitialized = true,
                    isUnlocked = true,
                    isBiometricEnabled = bioWrapped != null,
                    entries = emptyList()
                )
            }
        }
    }

    suspend fun unlockWithPin(pin: String): Result<List<VaultEntry>> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val cfg = readConfig() ?: throw IllegalStateException("保险箱尚未初始化")
                val salt = VaultCrypto.fromBase64(cfg.saltB64)
                val wrapped = VaultCrypto.fromBase64(cfg.pinWrappedDekB64)
                val pinKek = VaultCrypto.deriveKeyFromPin(pin, salt)
                val dek = try {
                    VaultCrypto.decryptBlob(wrapped, pinKek)
                } catch (_: Exception) {
                    throw SecurityException("密码错误")
                } finally {
                    Arrays.fill(pinKek, 0)
                }
                val entries = readEncryptedIndex(dek)
                replaceActiveDek(dek)
                _state.value = VaultUiState(
                    isInitialized = true,
                    isUnlocked = true,
                    isBiometricEnabled = cfg.biometricEnabled,
                    entries = entries
                )
                entries
            }
        }
    }

    suspend fun unlockWithBiometric(): Result<List<VaultEntry>> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val cfg = readConfig() ?: throw IllegalStateException("保险箱尚未初始化")
                val bioB64 = cfg.bioWrappedDekB64
                if (!cfg.biometricEnabled || bioB64.isNullOrBlank()) {
                    throw IllegalStateException("尚未开启生物识别解锁，请先输入密码解锁")
                }
                val dek = hardwareWrapper.unwrapKey(VaultCrypto.fromBase64(bioB64))
                val entries = readEncryptedIndex(dek)
                replaceActiveDek(dek)
                _state.value = VaultUiState(
                    isInitialized = true,
                    isUnlocked = true,
                    isBiometricEnabled = true,
                    entries = entries
                )
                entries
            }
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val dek = activeDek ?: throw IllegalStateException("请先解锁保险箱")
                val cfg = readConfig() ?: throw IllegalStateException("配置缺失")
                val bioWrapped = if (enabled) hardwareWrapper.wrapKey(dek) else null
                writeConfig(
                    cfg.copy(
                        biometricEnabled = enabled,
                        bioWrappedDekB64 = bioWrapped?.let { VaultCrypto.toBase64(it) }
                    )
                )
                _state.value = _state.value.copy(isBiometricEnabled = enabled)
            }
        }
    }

    suspend fun changePin(oldPin: String, newPin: String): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                require(newPin.length in 4..16) { "新密码长度需为 4–16 位" }
                val cfg = readConfig() ?: throw IllegalStateException("保险箱尚未初始化")
                val oldSalt = VaultCrypto.fromBase64(cfg.saltB64)
                val oldKek = VaultCrypto.deriveKeyFromPin(oldPin, oldSalt)
                val dek = try {
                    VaultCrypto.decryptBlob(VaultCrypto.fromBase64(cfg.pinWrappedDekB64), oldKek)
                } catch (_: Exception) {
                    throw SecurityException("原密码错误")
                } finally {
                    Arrays.fill(oldKek, 0)
                }
                val newSalt = VaultCrypto.generateSalt()
                val newKek = VaultCrypto.deriveKeyFromPin(newPin, newSalt)
                val newWrapped = try {
                    VaultCrypto.encryptBlob(dek, newKek)
                } finally {
                    Arrays.fill(newKek, 0)
                    Arrays.fill(dek, 0)
                }
                writeConfig(
                    cfg.copy(
                        saltB64 = VaultCrypto.toBase64(newSalt),
                        pinWrappedDekB64 = VaultCrypto.toBase64(newWrapped)
                    )
                )
            }
        }
    }

    fun lock() {
        val prev = activeDek
        activeDek = null
        if (prev != null) Arrays.fill(prev, 0)
        wipeEphemeralCache()
        val cfg = readConfig()
        _state.value = VaultUiState(
            isInitialized = cfg != null,
            isUnlocked = false,
            isBiometricEnabled = cfg?.biometricEnabled == true,
            entries = emptyList()
        )
    }

    fun wipeEphemeralCache() {
        runCatching {
            if (ephemeralDir.exists()) ephemeralDir.deleteRecursively()
        }
    }

    suspend fun importFiles(
        engine: UnifiedFileEngine,
        nodes: List<FileNode>,
        deleteOriginals: Boolean = true
    ): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val dek = activeDek ?: throw IllegalStateException("请先解锁保险箱")
                blobsDir.mkdirs()
                val current = readEncryptedIndex(dek).toMutableList()
                var imported = 0

                for (node in nodes) {
                    currentCoroutineContext().ensureActive()
                    if (node.isDirectory) continue
                    val id = UUID.randomUUID().toString()
                    val blobFile = File(blobsDir, "$id.fv")
                    val tempFile = File(blobsDir, "$id.fv.tmp")
                    val rawSize = if (node.size >= 0L) node.size else File(node.path).length().coerceAtLeast(0L)

                    try {
                        engine.openInputStream(node.path).getOrThrow().use { rawIn ->
                            BufferedInputStream(rawIn, 128 * 1024).use { bis ->
                                BufferedOutputStream(FileOutputStream(tempFile), 128 * 1024).use { bos ->
                                    VaultCrypto.encryptStream(bis, bos, rawSize, dek)
                                }
                            }
                        }
                        if (!tempFile.renameTo(blobFile)) {
                            tempFile.copyTo(blobFile, overwrite = true)
                            tempFile.delete()
                        }
                    } catch (e: Exception) {
                        tempFile.delete()
                        blobFile.delete()
                        throw e
                    }

                    current.add(
                        0,
                        VaultEntry(
                            id = id,
                            originalName = node.name,
                            originalPath = PathRouter.normalize(node.path),
                            sizeBytes = rawSize,
                            addedAtMs = System.currentTimeMillis()
                        )
                    )
                    imported++
                    if (deleteOriginals) {
                        runCatching { engine.delete(node.path) }
                    }
                }

                writeEncryptedIndex(dek, current)
                _state.value = _state.value.copy(entries = current)
                imported
            }
        }
    }

    /**
     * Pure-RAM decryption for zero-disk-residue image & text preview inside the Vault.
     */
    suspend fun decryptToMemory(entry: VaultEntry, maxBytes: Int = 16 * 1024 * 1024): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dek = activeDek ?: throw IllegalStateException("保险箱已锁定")
                val blob = File(blobsDir, "${entry.id}.fv")
                if (!blob.exists()) throw IOException("加密文件已丢失")
                BufferedInputStream(FileInputStream(blob), 128 * 1024).use { bis ->
                    VaultCrypto.decryptStreamToMemory(bis, dek, maxBytes)
                }
            }
        }

    /**
     * Decrypts a single PDF into `ephemeralDir` for PdfRenderer; wiped immediately on close or lock!
     */
    suspend fun decryptToEphemeralFile(entry: VaultEntry): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dek = activeDek ?: throw IllegalStateException("保险箱已锁定")
            val blob = File(blobsDir, "${entry.id}.fv")
            if (!blob.exists()) throw IOException("加密文件已丢失")
            ephemeralDir.mkdirs()
            val outFile = File(ephemeralDir, "v_${entry.id}_${entry.originalName}")
            BufferedInputStream(FileInputStream(blob), 128 * 1024).use { bis ->
                BufferedOutputStream(FileOutputStream(outFile), 128 * 1024).use { bos ->
                    VaultCrypto.decryptStream(bis, bos, dek)
                }
            }
            outFile
        }
    }

    /**
     * Decrypts and restores selected Vault entries back to their original folder (or [fallbackDir]),
     * removing the encrypted blobs from the Vault once verified written.
     */
    suspend fun exportAndRestore(
        entries: List<VaultEntry>,
        fallbackDir: File
    ): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val dek = activeDek ?: throw IllegalStateException("保险箱已锁定")
                val remaining = readEncryptedIndex(dek).toMutableList()
                var restored = 0

                for (entry in entries) {
                    currentCoroutineContext().ensureActive()
                    val blob = File(blobsDir, "${entry.id}.fv")
                    if (!blob.exists()) {
                        remaining.removeAll { it.id == entry.id }
                        continue
                    }
                    val origParent = File(entry.originalPath).parentFile
                    val targetDir = if (origParent != null && (origParent.exists() || origParent.mkdirs()) && origParent.canWrite()) {
                        origParent
                    } else {
                        fallbackDir.apply { mkdirs() }
                    }
                    val existingNames = targetDir.list()?.toSet().orEmpty()
                    val finalName = if (entry.originalName in existingNames) {
                        PathRouter.generateNonConflictingName(existingNames, entry.originalName, isDirectory = false)
                    } else {
                        entry.originalName
                    }
                    val destFile = File(targetDir, finalName)
                    BufferedInputStream(FileInputStream(blob), 128 * 1024).use { bis ->
                        BufferedOutputStream(FileOutputStream(destFile), 128 * 1024).use { bos ->
                            VaultCrypto.decryptStream(bis, bos, dek)
                        }
                    }
                    blob.delete()
                    remaining.removeAll { it.id == entry.id }
                    restored++
                }

                writeEncryptedIndex(dek, remaining)
                _state.value = _state.value.copy(entries = remaining)
                restored
            }
        }
    }

    suspend fun permanentlyDelete(entries: List<VaultEntry>): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val dek = activeDek ?: throw IllegalStateException("保险箱已锁定")
                val ids = entries.map { it.id }.toSet()
                var count = 0
                for (entry in entries) {
                    val blob = File(blobsDir, "${entry.id}.fv")
                    if (!blob.exists() || blob.delete()) count++
                }
                val remaining = readEncryptedIndex(dek).filterNot { it.id in ids }
                writeEncryptedIndex(dek, remaining)
                _state.value = _state.value.copy(entries = remaining)
                count
            }
        }
    }

    private fun replaceActiveDek(newDek: ByteArray) {
        val old = activeDek
        activeDek = newDek
        if (old != null && old !== newDek) Arrays.fill(old, 0)
    }

    private data class VaultConfig(
        val saltB64: String,
        val pinWrappedDekB64: String,
        val biometricEnabled: Boolean,
        val bioWrappedDekB64: String?
    )

    private fun readConfig(): VaultConfig? {
        if (!configFile.exists()) return null
        return runCatching {
            val map = SimpleJson.parseObject(configFile.readText(Charsets.UTF_8)) ?: return null
            val salt = map.str("salt")
            val pinWrapped = map.str("pinWrappedDek")
            if (salt.isBlank() || pinWrapped.isBlank()) return null
            VaultConfig(
                saltB64 = salt,
                pinWrappedDekB64 = pinWrapped,
                biometricEnabled = map.bool("biometricEnabled", false),
                bioWrappedDekB64 = map.str("bioWrappedDek").ifBlank { null }
            )
        }.getOrNull()
    }

    private fun writeConfig(cfg: VaultConfig) {
        vaultDir.mkdirs()
        val payload = LinkedHashMap<String, Any?>().apply {
            put("version", 1)
            put("salt", cfg.saltB64)
            put("pinWrappedDek", cfg.pinWrappedDekB64)
            put("biometricEnabled", cfg.biometricEnabled)
            if (cfg.bioWrappedDekB64 != null) put("bioWrappedDek", cfg.bioWrappedDekB64)
        }
        val tmp = File(vaultDir, "vault_config.json.tmp")
        tmp.writeText(SimpleJson.encode(payload), Charsets.UTF_8)
        if (!tmp.renameTo(configFile)) {
            configFile.writeText(SimpleJson.encode(payload), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun readEncryptedIndex(dek: ByteArray): List<VaultEntry> {
        if (!indexFile.exists()) return emptyList()
        val plainBytes = VaultCrypto.decryptBlob(indexFile.readBytes(), dek)
        val arr = SimpleJson.parseArray(String(plainBytes, StandardCharsets.UTF_8)) ?: return emptyList()
        val list = ArrayList<VaultEntry>(arr.size)
        for (raw in arr) {
            @Suppress("UNCHECKED_CAST")
            val obj = raw as? Map<String, Any?> ?: continue
            val id = obj.str("id")
            val name = obj.str("originalName")
            if (id.isBlank() || name.isBlank()) continue
            list.add(
                VaultEntry(
                    id = id,
                    originalName = name,
                    originalPath = obj.str("originalPath"),
                    sizeBytes = obj.longVal("sizeBytes", 0L),
                    addedAtMs = obj.longVal("addedAtMs", 0L)
                )
            )
        }
        return list.sortedByDescending { it.addedAtMs }
    }

    private fun writeEncryptedIndex(dek: ByteArray, entries: List<VaultEntry>) {
        vaultDir.mkdirs()
        val json = SimpleJson.encode(
            entries.map { e ->
                mapOf(
                    "id" to e.id,
                    "originalName" to e.originalName,
                    "originalPath" to e.originalPath,
                    "sizeBytes" to e.sizeBytes,
                    "addedAtMs" to e.addedAtMs
                )
            }
        )
        val encrypted = VaultCrypto.encryptBlob(json.toByteArray(StandardCharsets.UTF_8), dek)
        val tmp = File(vaultDir, "vault_index.enc.tmp")
        tmp.writeBytes(encrypted)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeBytes(encrypted)
            tmp.delete()
        }
    }
}
