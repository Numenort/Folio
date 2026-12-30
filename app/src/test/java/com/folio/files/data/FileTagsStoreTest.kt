package com.folio.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileTagsStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun togglePersistReloadAndRemapOnFolderRename() {
        val file = File(tempFolder.root, "tags.json")
        val store = FileTagsStore(file)

        val p1 = "/storage/emulated/0/Work/spec.md"
        val p2 = "/storage/emulated/0/Work/sub/design.pdf"

        assertTrue(store.toggleTagForPaths(listOf(p1, p2), FinderTagColor.RED))
        assertTrue(store.toggleTagForPaths(listOf(p1), FinderTagColor.BLUE))

        assertEquals(setOf(FinderTagColor.RED, FinderTagColor.BLUE), store.getTags(p1))
        assertEquals(2, store.countByColor()[FinderTagColor.RED])

        // Reload fresh instance from disk to verify persistence
        val reloaded = FileTagsStore(file)
        assertEquals(setOf(FinderTagColor.RED, FinderTagColor.BLUE), reloaded.getTags(p1))
        assertEquals(setOf(FinderTagColor.RED), reloaded.getTags(p2))

        // Rename parent folder -> child tagged paths must remap automatically
        reloaded.onPathMoved("/storage/emulated/0/Work", "/storage/emulated/0/Projects")
        assertTrue(reloaded.getTags(p1).isEmpty())
        assertEquals(setOf(FinderTagColor.RED, FinderTagColor.BLUE), reloaded.getTags("/storage/emulated/0/Projects/spec.md"))
        assertEquals(setOf(FinderTagColor.RED), reloaded.getTags("/storage/emulated/0/Projects/sub/design.pdf"))

        // Delete removes tagged descendants
        reloaded.onPathDeleted("/storage/emulated/0/Projects")
        assertEquals(0, reloaded.countByColor()[FinderTagColor.RED])
    }
}
