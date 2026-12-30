package com.folio.files.engine

import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

class UniversalArchiveEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sevenZIndexInMemoryReadAndExtract() = runTest {
        val workDir = tempFolder.newFolder("sevenz_work")
        val archiveFile = File(workDir, "docs.7z")
        val content = "Folio 7z LZMA2 中文内容验证!"

        SevenZOutputFile(archiveFile).use { szOut ->
            val e1 = SevenZArchiveEntry().apply {
                name = "项目/中文说明.txt"
                size = content.toByteArray(StandardCharsets.UTF_8).size.toLong()
            }
            szOut.putArchiveEntry(e1)
            szOut.write(content.toByteArray(StandardCharsets.UTF_8))
            szOut.closeArchiveEntry()
        }

        assertEquals(ArchiveFormat.SEVEN_Z, UniversalArchiveEngine.detectFormat(archiveFile.name, archiveFile))
        assertEquals("docs", UniversalArchiveEngine.stripArchiveExtension(archiveFile.name))

        val index = UniversalArchiveEngine.indexArchive(archiveFile).getOrThrow()
        assertEquals("7Z", index.formatLabel)
        assertEquals(1, index.totalFileCount)
        assertEquals(listOf("项目"), UniversalArchiveEngine.listVirtualDirectory(index, "").map { it.name })

        val preview = UniversalArchiveEngine.readEntryTextInMemory(archiveFile, index.charsetName, "项目/中文说明.txt").getOrThrow()
        assertEquals(content, preview.text)
        // Verify ZERO extra disk files written during in-memory browsing
        assertEquals(listOf("docs.7z"), workDir.list()?.toList())

        val outDir = tempFolder.newFolder("sevenz_out")
        val extracted = UniversalArchiveEngine.extractArchive(archiveFile, outDir).getOrThrow()
        assertEquals(1, extracted)
        assertEquals(content, File(outDir, "项目/中文说明.txt").readText(StandardCharsets.UTF_8))
    }

    @Test
    fun tarGzIndexExtractAndRejectZipSlip() = runTest {
        val tgz = tempFolder.newFile("release.tar.gz")
        val payload = "line1\nline2 tar.gz 中文"
        val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8)

        TarArchiveOutputStream(GzipCompressorOutputStream(FileOutputStream(tgz)), StandardCharsets.UTF_8.name()).use { tos ->
            tos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            val entry = TarArchiveEntry("src/readme.md").apply { size = payloadBytes.size.toLong() }
            tos.putArchiveEntry(entry)
            tos.write(payloadBytes)
            tos.closeArchiveEntry()
        }

        assertEquals(ArchiveFormat.TAR_GZ, UniversalArchiveEngine.detectFormat(tgz.name, tgz))
        assertEquals("release", UniversalArchiveEngine.stripArchiveExtension(tgz.name))

        val idx = UniversalArchiveEngine.indexArchive(tgz).getOrThrow()
        assertEquals("TAR.GZ", idx.formatLabel)
        assertEquals(payload, UniversalArchiveEngine.readEntryTextInMemory(tgz, idx.charsetName, "src/readme.md").getOrThrow().text)

        val outDir = tempFolder.newFolder("tgz_out")
        assertEquals(1, UniversalArchiveEngine.extractArchive(tgz, outDir).getOrThrow())
        assertEquals(payload, File(outDir, "src/readme.md").readText(StandardCharsets.UTF_8))

        // Zip-Slip check on TAR.GZ
        val evilTgz = tempFolder.newFile("evil.tar.gz")
        TarArchiveOutputStream(GzipCompressorOutputStream(FileOutputStream(evilTgz))).use { tos ->
            val e = TarArchiveEntry("../escape.txt").apply { size = 4L }
            tos.putArchiveEntry(e)
            tos.write("evil".toByteArray())
            tos.closeArchiveEntry()
        }
        val parentSafe = tempFolder.newFolder("tgz_safe_parent")
        val targetSafe = File(parentSafe, "inner").apply { mkdirs() }
        val res = UniversalArchiveEngine.extractArchive(evilTgz, targetSafe)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is SecurityException)
        assertFalse(File(parentSafe, "escape.txt").exists())
    }

    @Test
    fun singleGzipAndRar5StoredHeaderParsing() = runTest {
        // Single .gz
        val gzFile = tempFolder.newFile("server.log.gz")
        val logText = "2026-12-30 INFO ok\n"
        GzipCompressorOutputStream(FileOutputStream(gzFile)).use { it.write(logText.toByteArray()) }

        val gzIdx = UniversalArchiveEngine.indexArchive(gzFile).getOrThrow()
        assertEquals("GZ", gzIdx.formatLabel)
        assertEquals("server.log", gzIdx.allEntries.first().name)
        assertEquals(logText, UniversalArchiveEngine.readEntryTextInMemory(gzFile, "UTF-8", "server.log").getOrThrow().text)

        // Synthetic minimal RAR5 stored archive verifying pure-Kotlin RAR5 block parser
        val rar5File = tempFolder.newFile("sample.rar")
        val rarPayload = "RAR5 存储模式中文测试".toByteArray(StandardCharsets.UTF_8)
        rar5File.writeBytes(buildMinimalRar5StoredArchive("文档/测试.txt", rarPayload))

        assertEquals(ArchiveFormat.RAR5, UniversalArchiveEngine.detectFormat(rar5File.name, rar5File))
        val rarIdx = UniversalArchiveEngine.indexArchive(rar5File).getOrThrow()
        assertEquals("RAR5", rarIdx.formatLabel)
        assertEquals(1, rarIdx.totalFileCount)
        assertEquals(listOf("文档"), UniversalArchiveEngine.listVirtualDirectory(rarIdx, "").map { it.name })
        assertEquals(
            "RAR5 存储模式中文测试",
            UniversalArchiveEngine.readEntryTextInMemory(rar5File, "UTF-8", "文档/测试.txt").getOrThrow().text
        )
    }

    private fun buildMinimalRar5StoredArchive(entryName: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        // 8-byte RAR5 signature
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00))

        // Build File Header (type 2, flags = 0x02 HAS_DATA_AREA)
        val nameBytes = entryName.toByteArray(StandardCharsets.UTF_8)
        val body = ByteArrayOutputStream().apply {
            writeVint(2L) // headerType = File
            writeVint(0x02L) // headerFlags = HAS_DATA_AREA
            writeVint(payload.size.toLong()) // dataSize
            writeVint(0L) // fileFlags = regular file
            writeVint(payload.size.toLong()) // unpackedSize
            writeVint(0L) // attributes
            writeVint(0L) // compressionInfo -> method 0 (stored)
            writeVint(0L) // hostOS
            writeVint(nameBytes.size.toLong())
            write(nameBytes)
        }.toByteArray()

        out.write(ByteArray(4)) // CRC placeholder
        out.writeVint(body.size.toLong())
        out.write(body)
        out.write(payload)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeVint(value: Long) {
        var v = value
        while (true) {
            var b = (v and 0x7FL).toInt()
            v = v ushr 7
            if (v != 0L) b = b or 0x80
            write(b)
            if (v == 0L) break
        }
    }
}
