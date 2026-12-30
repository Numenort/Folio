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
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipArchiveEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun utf8ZipIndexVirtualDirsAndZeroDiskInMemoryRead() = runTest {
        val workDir = tempFolder.newFolder("utf8_work")
        val zipFile = File(workDir, "sample.zip")
        val payloadText = "Hello Folio!\n第二行中文 UTF-8 内容"
        val binaryBytes = ByteArray(1024) { (it % 251).toByte() }

        ZipOutputStream(FileOutputStream(zipFile), StandardCharsets.UTF_8).use { zos ->
            // Intentionally omit explicit directory entry to verify implicit directory synthesis
            zos.putNextEntry(ZipEntry("docs/sub/readme.txt"))
            zos.write(payloadText.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("images/icon.bin"))
            zos.write(binaryBytes)
            zos.closeEntry()
        }

        assertEquals(StandardCharsets.UTF_8, ZipArchiveEngine.detectZipCharset(zipFile))

        val index = ZipArchiveEngine.indexArchive(zipFile).getOrThrow()
        assertEquals(2, index.totalFileCount)

        val rootItems = ZipArchiveEngine.listVirtualDirectory(index, "")
        assertEquals(listOf("docs", "images"), rootItems.map { it.name })
        assertTrue(rootItems.all { it.isDirectory })

        val subItems = ZipArchiveEngine.listVirtualDirectory(index, "docs/sub")
        assertEquals(1, subItems.size)
        assertEquals("readme.txt", subItems[0].name)

        val textChunk = ZipArchiveEngine.readEntryTextInMemory(zipFile, index.charsetName, "docs/sub/readme.txt").getOrThrow()
        assertEquals(payloadText, textChunk.text)

        val readBytes = ZipArchiveEngine.readEntryBytesInMemory(zipFile, index.charsetName, "images/icon.bin").getOrThrow()
        assertArrayEquals(binaryBytes, readBytes)

        // Verify ZERO extra files created on disk during in-memory browsing & preview
        assertEquals(listOf("sample.zip"), workDir.list()?.toList())
    }

    @Test
    fun gbkChineseFilenameZipDetectedWithoutGarbling() = runTest {
        val gbk = Charset.forName("GBK")
        val workDir = tempFolder.newFolder("gbk_work")
        val zipFile = File(workDir, "windows_gbk.zip")
        val chineseContent = "这是 Windows 压缩包里的中文内容，测试 GBK 自动识别不乱码。"

        ZipOutputStream(FileOutputStream(zipFile), gbk).use { zos ->
            zos.putNextEntry(ZipEntry("测试目录/中文说明.txt"))
            zos.write(chineseContent.toByteArray(gbk))
            zos.closeEntry()
        }

        val detected = ZipArchiveEngine.detectZipCharset(zipFile)
        assertEquals(gbk, detected)

        val index = ZipArchiveEngine.indexArchive(zipFile).getOrThrow()
        val rootItems = ZipArchiveEngine.listVirtualDirectory(index, "")
        assertEquals(listOf("测试目录"), rootItems.map { it.name })

        val inner = ZipArchiveEngine.listVirtualDirectory(index, "测试目录")
        assertEquals(listOf("中文说明.txt"), inner.map { it.name })

        // Verify GBK text file inside ZIP previews cleanly without garbling
        val text = ZipArchiveEngine.readEntryTextInMemory(zipFile, index.charsetName, "测试目录/中文说明.txt").getOrThrow()
        assertEquals(chineseContent, text.text)

        // Verify extraction preserves Chinese folder & filename cleanly
        val extractDir = tempFolder.newFolder("gbk_extracted")
        val count = ZipArchiveEngine.extractArchive(zipFile, extractDir).getOrThrow()
        assertEquals(1, count)
        val extractedFile = File(extractDir, "测试目录/中文说明.txt")
        assertTrue(extractedFile.exists())
        assertEquals(chineseContent, extractedFile.readText(gbk))
    }

    @Test
    fun extractArchiveRejectsZipSlipTraversal() = runTest {
        val zipFile = tempFolder.newFile("malicious.zip")
        ZipOutputStream(FileOutputStream(zipFile), StandardCharsets.UTF_8).use { zos ->
            zos.putNextEntry(ZipEntry("../evil.txt"))
            zos.write("pwned".toByteArray())
            zos.closeEntry()
        }

        val parentDir = tempFolder.newFolder("safe_parent")
        val extractDir = File(parentDir, "target").apply { mkdirs() }
        val result = ZipArchiveEngine.extractArchive(zipFile, extractDir)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
        assertFalse(File(parentDir, "evil.txt").exists())
    }

    @Test
    fun extractArchiveSupportsSelectedSubsetOnly() = runTest {
        val zipFile = tempFolder.newFile("subset.zip")
        ZipOutputStream(FileOutputStream(zipFile), StandardCharsets.UTF_8).use { zos ->
            zos.putNextEntry(ZipEntry("docs/a.txt"))
            zos.write("A".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("media/b.txt"))
            zos.write("B".toByteArray())
            zos.closeEntry()
        }

        val extractDir = tempFolder.newFolder("subset_out")
        val count = ZipArchiveEngine.extractArchive(
            zipFile = zipFile,
            destDir = extractDir,
            onlyEntryPrefixes = setOf("docs")
        ).getOrThrow()

        assertEquals(1, count)
        assertTrue(File(extractDir, "docs/a.txt").exists())
        assertFalse(File(extractDir, "media/b.txt").exists())
    }
}
