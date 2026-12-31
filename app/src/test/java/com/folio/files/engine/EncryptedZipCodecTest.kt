package com.folio.files.engine

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class EncryptedZipCodecTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun aes256ZipRoundTripBrowseExtractAndWrongPasswordRejection() = runTest {
        val srcDir = tempFolder.newFolder("src_aes")
        val sub = File(srcDir, "中文目录").apply { mkdirs() }
        val textFile = File(sub, "机密笔记.txt").apply {
            writeText("Folio AES-256 加密压缩包测试内容\nLine 2: 1234567890", StandardCharsets.UTF_8)
        }
        val binBytes = ByteArray(150_000) { i -> ((i * 37 + 13) and 0xFF).toByte() }
        val binFile = File(srcDir, "payload.bin").apply { writeBytes(binBytes) }
        val emptyFile = File(srcDir, "empty.txt").apply { writeBytes(ByteArray(0)) }

        val zipFile = File(tempFolder.root, "secret_aes.zip")
        val password = "Folio#2026!密码"

        val packed = EncryptedZipCodec.createEncryptedZipFromFiles(
            sourceFiles = listOf(sub, binFile, emptyFile),
            outputZipFile = zipFile,
            password = password,
            mode = ZipEncryptionMode.AES_256
        )
        assertTrue("AES-256 packing failed: ${packed.exceptionOrNull()}", packed.isSuccess)
        assertTrue(zipFile.length() > 0L)

        // Index should detect encryption without requiring password to view Central Directory
        val index = EncryptedZipCodec.indexZip(zipFile).getOrThrow()
        assertTrue(index.isEncrypted)
        assertEquals(3, index.totalFileCount)
        assertTrue(index.allEntries.any { it.entryPath == "中文目录/机密笔记.txt" && it.isEncrypted })

        // Missing password must throw ArchivePasswordRequiredException(wrongPassword = false)
        val noPwd = EncryptedZipCodec.readEntryBytesInMemory(zipFile, "中文目录/机密笔记.txt", password = null)
        assertTrue(noPwd.isFailure)
        val noPwdEx = noPwd.exceptionOrNull() as ArchivePasswordRequiredException
        assertFalse(noPwdEx.wrongPassword)

        // Wrong password must throw ArchivePasswordRequiredException(wrongPassword = true)
        val wrongPwd = EncryptedZipCodec.readEntryBytesInMemory(zipFile, "中文目录/机密笔记.txt", password = "wrong_password")
        assertTrue(wrongPwd.isFailure)
        val wrongPwdEx = wrongPwd.exceptionOrNull() as ArchivePasswordRequiredException
        assertTrue(wrongPwdEx.wrongPassword)

        // Correct password reads directly in memory (zero disk extraction)
        val memBytes = EncryptedZipCodec.readEntryBytesInMemory(zipFile, "中文目录/机密笔记.txt", password = password).getOrThrow()
        assertEquals(textFile.readText(StandardCharsets.UTF_8), String(memBytes, StandardCharsets.UTF_8))

        // Full extraction verifies binary integrity across multi-chunk AES-CTR blocks + HMAC-SHA1
        val outDir = tempFolder.newFolder("out_aes")
        val extracted = EncryptedZipCodec.extractZip(zipFile, outDir, password = password).getOrThrow()
        assertEquals(3, extracted)
        assertEquals(textFile.readText(StandardCharsets.UTF_8), File(outDir, "中文目录/机密笔记.txt").readText(StandardCharsets.UTF_8))
        assertArrayEquals(binBytes, File(outDir, "payload.bin").readBytes())
        assertEquals(0L, File(outDir, "empty.txt").length())
    }

    @Test
    fun zipCryptoRoundTripBrowseExtractAndWrongPasswordRejection() = runTest {
        val srcFile = File(tempFolder.root, "legacy_doc.txt").apply {
            writeText("PKWARE ZipCrypto compatibility verification ".repeat(500), StandardCharsets.UTF_8)
        }
        val zipFile = File(tempFolder.root, "secret_legacy.zip")
        val password = "legacy_pass_123"

        val packed = EncryptedZipCodec.createEncryptedZipFromFiles(
            sourceFiles = listOf(srcFile),
            outputZipFile = zipFile,
            password = password,
            mode = ZipEncryptionMode.ZIP_CRYPTO
        )
        assertTrue("ZipCrypto packing failed: ${packed.exceptionOrNull()}", packed.isSuccess)

        val index = UniversalArchiveEngine.indexArchive(zipFile).getOrThrow()
        assertTrue(index.isEncrypted)

        val wrong = UniversalArchiveEngine.extractArchive(
            file = zipFile,
            destDir = tempFolder.newFolder("out_wrong"),
            password = "bad_password"
        )
        assertTrue(wrong.isFailure)
        assertTrue(wrong.exceptionOrNull() is ArchivePasswordRequiredException)

        val outDir = tempFolder.newFolder("out_legacy")
        val count = UniversalArchiveEngine.extractArchive(
            file = zipFile,
            destDir = outDir,
            password = password
        ).getOrThrow()
        assertEquals(1, count)
        assertEquals(srcFile.readText(StandardCharsets.UTF_8), File(outDir, "legacy_doc.txt").readText(StandardCharsets.UTF_8))
    }
}
