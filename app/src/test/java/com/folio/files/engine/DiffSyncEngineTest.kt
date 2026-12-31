package com.folio.files.engine

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DiffSyncEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun folderDiffDetectsOnlyTopOnlyBottomNewerAndIdenticalAndSkipsTrash() = runTest {
        val top = tempFolder.newFolder("top")
        val bot = tempFolder.newFolder("bot")

        val baseTime = 1_700_000_000_000L

        File(top, "same.txt").apply { writeText("same"); setLastModified(baseTime) }
        File(bot, "same.txt").apply { writeText("same"); setLastModified(baseTime + 500L) }

        File(top, "only_top.md").apply { writeText("top only"); setLastModified(baseTime) }
        File(bot, "only_bot.md").apply { writeText("bot only"); setLastModified(baseTime) }

        File(top, "updated.txt").apply { writeText("newer version on top"); setLastModified(baseTime + 20_000L) }
        File(bot, "updated.txt").apply { writeText("old version"); setLastModified(baseTime) }

        File(top, "older.txt").apply { writeText("old"); setLastModified(baseTime) }
        File(bot, "older.txt").apply { writeText("newer version on bottom"); setLastModified(baseTime + 30_000L) }

        // Trash folder must always be ignored even with showHidden = true
        File(top, TrashManager.TRASH_DIR_NAME).apply { mkdirs() }.let {
            File(it, "deleted.txt").writeText("ignored")
        }

        // Nested subfolder file for recursive mode
        File(top, "sub").apply { mkdirs() }.let { File(it, "nested.kt").writeText("val x = 1") }

        val flat = DiffSyncEngine.compareLocalDirectories(top, bot, recursive = false, showHidden = true)
        assertEquals(2, flat.onlyTopCount) // only_top.md + sub dir
        assertEquals(1, flat.onlyBottomCount) // only_bot.md
        assertEquals(2, flat.modifiedCount) // updated.txt + older.txt
        assertEquals(1, flat.identicalCount) // same.txt

        val byPath = flat.entries.associateBy { it.relativePath }
        assertEquals(FolderDiffStatus.IDENTICAL, byPath["same.txt"]?.status)
        assertEquals(FolderDiffStatus.ONLY_TOP, byPath["only_top.md"]?.status)
        assertEquals(FolderDiffStatus.ONLY_BOTTOM, byPath["only_bot.md"]?.status)
        assertEquals(FolderDiffStatus.TOP_NEWER, byPath["updated.txt"]?.status)
        assertEquals(FolderDiffStatus.BOTTOM_NEWER, byPath["older.txt"]?.status)
        assertFalse(byPath.containsKey(TrashManager.TRASH_DIR_NAME))

        val deep = DiffSyncEngine.compareLocalDirectories(top, bot, recursive = true, showHidden = false)
        assertTrue(deep.entries.any { it.relativePath == "sub/nested.kt" && it.status == FolderDiffStatus.ONLY_TOP })
    }

    @Test
    fun textLineDiffComputesMinimalEditScriptAndCollapsesContext() {
        val left = (1..20).joinToString("\n") { "line $it" }
        val rightLines = (1..20).map {
            when (it) {
                5 -> "line 5 modified"
                16 -> "line 16 changed"
                else -> "line $it"
            }
        } + "line 21 appended"
        val right = rightLines.joinToString("\n")

        val diff = DiffSyncEngine.computeLineDiff("a.txt", "b.txt", left, right)
        assertFalse(diff.isIdentical)
        assertEquals(3, diff.addedCount)
        assertEquals(2, diff.removedCount)
        assertEquals(18, diff.unchangedCount)

        val compact = DiffSyncEngine.filterChangedWithContext(diff.lines, contextLines = 2)
        assertTrue(compact.any { it.kind == TextDiffLineKind.COLLAPSED })
        assertTrue(compact.any { it.kind == TextDiffLineKind.ADDED && it.text == "line 21 appended" })
        assertTrue(compact.any { it.kind == TextDiffLineKind.REMOVED && it.text == "line 5" })

        val identical = DiffSyncEngine.computeLineDiff("a.txt", "a.txt", left, left)
        assertTrue(identical.isIdentical)
        assertEquals(20, identical.unchangedCount)
    }
}
