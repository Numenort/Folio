package com.folio.files.engine

import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TrashManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun moveToTrashCreatesNoMediaAndRestoresCleanly() = runTest {
        val volRoot = tempFolder.newFolder("vol_primary")
        val docsDir = File(volRoot, "Docs").apply { mkdirs() }
        val file = File(docsDir, "报告_2026.txt").apply { writeText("机密报告内容") }

        val node = FileNode(
            path = file.absolutePath,
            name = file.name,
            parentPath = docsDir.absolutePath,
            isDirectory = false,
            size = file.length(),
            lastModified = file.lastModified(),
            extension = "txt",
            isHidden = false,
            backend = StorageBackend.LOCAL_POSIX
        )
        val roots = listOf(volRoot.absolutePath)

        assertTrue(TrashManager.canMoveToTrash(node, roots))

        val moveRes = TrashManager.moveToTrash(listOf(node), roots, nowMs = 1_000_000L)
        assertEquals(1, moveRes.trashedCount)
        assertEquals(0, moveRes.failedCount)
        assertFalse(file.exists())
        assertTrue(File(File(volRoot, TrashManager.TRASH_DIR_NAME), ".nomedia").exists())

        val trashed = TrashManager.listTrashedItems(roots, nowMs = 1_000_000L)
        assertEquals(1, trashed.size)
        assertEquals("报告_2026.txt", trashed[0].originalName)

        // Delete original parent dir to confirm restore recreates missing parent folders automatically
        docsDir.deleteRecursively()
        assertFalse(docsDir.exists())

        val restoreRes = TrashManager.restoreItems(trashed)
        assertEquals(1, restoreRes.restoredCount)
        assertTrue(file.exists())
        assertEquals("机密报告内容", file.readText())
        assertTrue(TrashManager.listTrashedItems(roots, nowMs = 1_000_000L).isEmpty())
    }

    @Test
    fun restoreGeneratesNonConflictingNameIfOriginalPathOccupied() = runTest {
        val volRoot = tempFolder.newFolder("vol_conflict")
        val original = File(volRoot, "note.md").apply { writeText("old version") }
        val roots = listOf(volRoot.absolutePath)

        val node = FileNode(
            path = original.absolutePath,
            name = original.name,
            parentPath = volRoot.absolutePath,
            isDirectory = false,
            size = original.length(),
            lastModified = original.lastModified(),
            extension = "md",
            isHidden = false,
            backend = StorageBackend.LOCAL_POSIX
        )
        TrashManager.moveToTrash(listOf(node), roots)

        // User creates a brand-new file with the same name before restoring the trashed one
        original.writeText("new version")

        val trashed = TrashManager.listTrashedItems(roots)
        val restoreRes = TrashManager.restoreItems(trashed)
        assertEquals(1, restoreRes.restoredCount)
        assertEquals("new version", original.readText())
        val renamed = File(volRoot, "note (1).md")
        assertTrue(renamed.exists())
        assertEquals("old version", renamed.readText())
    }

    @Test
    fun autoPurgesItemsOlderThanRetentionDays() = runTest {
        val volRoot = tempFolder.newFolder("vol_expiry")
        val oldFile = File(volRoot, "expired.log").apply { writeText("old") }
        val freshFile = File(volRoot, "fresh.log").apply { writeText("fresh") }
        val roots = listOf(volRoot.absolutePath)

        val dayMs = 86_400_000L
        val t0 = 100L * dayMs

        fun toNode(f: File) = FileNode(
            path = f.absolutePath,
            name = f.name,
            parentPath = volRoot.absolutePath,
            isDirectory = false,
            size = f.length(),
            lastModified = f.lastModified(),
            extension = "log",
            isHidden = false,
            backend = StorageBackend.LOCAL_POSIX
        )

        TrashManager.moveToTrash(listOf(toNode(oldFile)), roots, nowMs = t0)
        TrashManager.moveToTrash(listOf(toNode(freshFile)), roots, nowMs = t0 + 25L * dayMs)

        // At t0 + 35 days, oldFile is 35 days old (> 30) and purged; freshFile is 10 days old (kept)
        val remaining = TrashManager.listTrashedItems(roots, nowMs = t0 + 35L * dayMs, retentionDays = 30)
        assertEquals(1, remaining.size)
        assertEquals("fresh.log", remaining[0].originalName)
    }
}
