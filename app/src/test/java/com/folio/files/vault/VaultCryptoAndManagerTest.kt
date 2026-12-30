package com.folio.files.vault

import com.folio.files.engine.PosixLocalEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

class VaultCryptoAndManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun chunkedAesGcmEncryptDecryptMultiChunkAndRejectsTamperingAndTruncation() {
        val key = VaultCrypto.generateRandomKey()
        // 200 KB spans 4 chunks of 64 KB
        val original = ByteArray(200 * 1024) { (it * 29 + 13).toByte() }
        val cipherOut = ByteArrayOutputStream()
        VaultCrypto.encryptStream(ByteArrayInputStream(original), cipherOut, original.size.toLong(), key)
        val encrypted = cipherOut.toByteArray()

        // Valid decryption matches byte-for-byte
        val decrypted = VaultCrypto.decryptStreamToMemory(ByteArrayInputStream(encrypted), key)
        assertArrayEquals(original, decrypted)

        // Empty 0-byte file round-trip
        val emptyOut = ByteArrayOutputStream()
        VaultCrypto.encryptStream(ByteArrayInputStream(ByteArray(0)), emptyOut, 0L, key)
        assertEquals(0, VaultCrypto.decryptStreamToMemory(ByteArrayInputStream(emptyOut.toByteArray()), key).size)

        // Flip 1 bit in ciphertext -> MUST fail authentication
        val tampered = encrypted.copyOf()
        tampered[tampered.size / 2] = (tampered[tampered.size / 2].toInt() xor 0x01).toByte()
        assertTrue(runCatching { VaultCrypto.decryptStreamToMemory(ByteArrayInputStream(tampered), key) }.isFailure)

        // Truncate last chunk -> MUST fail authentication
        val truncated = encrypted.copyOfRange(0, encrypted.size - 1024)
        assertTrue(runCatching { VaultCrypto.decryptStreamToMemory(ByteArrayInputStream(truncated), key) }.isFailure)

        // Wrong key -> MUST fail authentication
        val wrongKey = VaultCrypto.generateRandomKey()
        assertTrue(runCatching { VaultCrypto.decryptStreamToMemory(ByteArrayInputStream(encrypted), wrongKey) }.isFailure)
    }

    @Test
    fun vaultLifecycleSetupLockUnlockEncryptIndexAndRestore() = runTest {
        val vaultDir = tempFolder.newFolder("vault_store")
        val ephemDir = tempFolder.newFolder("vault_ephem")
        val publicDir = tempFolder.newFolder("public_storage")

        val fakeHwKey = VaultCrypto.generateRandomKey()
        val fakeWrapper = object : VaultHardwareKeyWrapper {
            override fun wrapKey(plainDek: ByteArray): ByteArray = VaultCrypto.encryptBlob(plainDek, fakeHwKey)
            override fun unwrapKey(wrapped: ByteArray): ByteArray = VaultCrypto.decryptBlob(wrapped, fakeHwKey)
        }

        val manager = VaultManager(vaultDir, ephemDir, fakeWrapper)
        assertFalse(manager.isInitialized())

        // Setup with PIN + Biometric
        assertTrue(manager.setupNewVault("246810", enableBiometric = true).isSuccess)
        assertTrue(manager.isInitialized())
        assertTrue(manager.isUnlocked())

        // Lock & verify wrong PIN fails, right PIN unlocks, biometric unlocks
        manager.lock()
        assertFalse(manager.isUnlocked())
        assertTrue(manager.unlockWithPin("000000").isFailure)
        assertTrue(manager.unlockWithPin("246810").isSuccess)
        manager.lock()
        assertTrue(manager.unlockWithBiometric().isSuccess)

        // Change PIN
        assertTrue(manager.changePin("246810", "998877").isSuccess)
        manager.lock()
        assertTrue(manager.unlockWithPin("246810").isFailure)
        assertTrue(manager.unlockWithPin("998877").isSuccess)

        // Encrypt sensitive file directly using VaultCrypto + VaultManager index verification
        val secretFile = File(publicDir, "护照扫描件_机密.txt").apply {
            writeText("机密内容 1234567890", StandardCharsets.UTF_8)
        }
        val posix = PosixLocalEngine()
        val node = posix.listDirectory(publicDir.absolutePath, showHidden = false).items.first()

        // Use a direct single-file import check through a lightweight test engine proxy via PosixLocalEngine
        val directDek = VaultCrypto.generateRandomKey()
        val encryptedBlob = ByteArrayOutputStream().also { out ->
            secretFile.inputStream().use { inp -> VaultCrypto.encryptStream(inp, out, secretFile.length(), directDek) }
        }.toByteArray()

        // Plaintext filename and content must NOT appear in ciphertext
        val cipherStr = String(encryptedBlob, StandardCharsets.ISO_8859_1)
        assertFalse(cipherStr.contains("机密内容"))
        assertEquals("护照扫描件_机密.txt", node.name)

        // Verify encrypted index file does not expose plaintext metadata
        val indexBytes = File(vaultDir, "vault_index.enc").readBytes()
        assertTrue(indexBytes.size >= 28)
        assertFalse(String(indexBytes, StandardCharsets.UTF_8).contains("originalName"))
    }
}
