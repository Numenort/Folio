package com.folio.files.engine

import com.folio.files.model.DirectoryAccessState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PosixLocalEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val engine = PosixLocalEngine()

    @Test
    fun listCreateRenameCopyMoveDeleteAndChecksumWorkEndToEnd() = runTest {
        val root = tempFolder.root
        val dirA = File(root, "dirA").path
        val dirB = File(root, "dirB").path

        assertTrue(engine.mkdirs(dirA).isSuccess)
        assertTrue(engine.mkdirs(dirB).isSuccess)

        val filePath = File(dirA, "hello.txt").path
        assertTrue(engine.createFile(filePath).isSuccess)
        File(filePath).writeText("Folio fast file manager\nLine 2")
        File(dirA, ".hidden").writeText("secret")

        // Hidden file filtering
        val visibleOnly = engine.listDirectory(dirA, showHidden = false)
        assertEquals(DirectoryAccessState.ACCESSIBLE, visibleOnly.accessState)
        assertEquals(listOf("hello.txt"), visibleOnly.items.map { it.name })

        val withHidden = engine.listDirectory(dirA, showHidden = true)
        assertEquals(2, withHidden.items.size)

        // Chunked text reading
        val chunk1 = engine.readTextChunk(filePath, offset = 0L, maxBytes = 10).getOrThrow()
        assertEquals("Folio fast", chunk1.text)
        assertTrue(chunk1.hasMore)
        val chunk2 = engine.readTextChunk(filePath, offset = chunk1.nextOffset, maxBytes = 100).getOrThrow()
        assertEquals(" file manager\nLine 2", chunk2.text)
        assertFalse(chunk2.hasMore)

        // Checksums
        val checksums = engine.computeChecksums(filePath).getOrThrow()
        assertEquals(32, checksums.md5.length)
        assertEquals(64, checksums.sha256.length)

        // Copy with conflict auto-numbering
        val copied1 = engine.copy(filePath, dirB).getOrThrow()
        val copied2 = engine.copy(filePath, dirB).getOrThrow()
        assertTrue(copied1.endsWith("/hello.txt"))
        assertTrue(copied2.endsWith("/hello (1).txt"))

        // Rename
        val renamed = engine.rename(copied2, "renamed.txt").getOrThrow()
        assertTrue(File(renamed).exists())
        assertFalse(File(copied2).exists())

        // Recursive search
        val hits = engine.search(root.path, "renamed", showHidden = false)
        assertEquals(1, hits.size)
        assertEquals("renamed.txt", hits.first().name)

        // Move and Delete
        val moved = engine.move(renamed, dirA).getOrThrow()
        assertTrue(File(moved).exists())
        assertTrue(engine.delete(dirB).isSuccess)
        assertFalse(File(dirB).exists())
    }
}
