package com.folio.files.engine

import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class BatchRenamerTest {

    private fun fakeFile(name: String, mtime: Long = 1_767_052_800_000L): FileNode = FileNode(
        path = "/storage/emulated/0/Docs/$name",
        name = name,
        parentPath = "/storage/emulated/0/Docs",
        isDirectory = false,
        size = 1024L,
        lastModified = mtime,
        extension = PathRouter.extensionOf(name, false),
        isHidden = false,
        backend = StorageBackend.LOCAL_POSIX
    )

    @Test
    fun findReplaceRegexPreservesExtensionAndDetectsConflicts() {
        val nodes = listOf(fakeFile("IMG_001.jpg"), fakeFile("IMG_002.jpg"))
        val (plan, err) = BatchRenamer.previewRenames(
            nodes = nodes,
            existingSiblingNames = setOf("IMG_001.jpg", "IMG_002.jpg", "Photo_002.jpg"),
            spec = BatchRenameSpec(
                mode = BatchRenameMode.FIND_REPLACE,
                findText = "^IMG_",
                replaceText = "Photo_",
                useRegex = true
            )
        )
        assertNull(err)
        assertEquals("Photo_001.jpg", plan[0].newName)
        assertNull(plan[0].conflictError)
        assertEquals("Photo_002.jpg", plan[1].newName)
        assertNotNull("Must flag collision with existing external sibling", plan[1].conflictError)
    }

    @Test
    fun sequenceAndAffixAndDateRename() {
        val nodes = listOf(fakeFile("a.png"), fakeFile("b.png"), fakeFile("c.png"))
        val (seqPlan, seqErr) = BatchRenamer.previewRenames(
            nodes = nodes,
            existingSiblingNames = nodes.map { it.name }.toSet(),
            spec = BatchRenameSpec(
                mode = BatchRenameMode.SEQUENCE,
                sequenceBase = "旅行",
                sequenceStart = 1,
                sequencePadDigits = 3
            )
        )
        assertNull(seqErr)
        assertEquals(listOf("旅行_001.png", "旅行_002.png", "旅行_003.png"), seqPlan.map { it.newName })
        assertTrue(seqPlan.all { it.conflictError == null })

        // Same-date disambiguation when dateKeepOriginal = false
        val (datePlan, dateErr) = BatchRenamer.previewRenames(
            nodes = nodes,
            existingSiblingNames = nodes.map { it.name }.toSet(),
            spec = BatchRenameSpec(
                mode = BatchRenameMode.DATE_FORMAT,
                datePattern = DateRenamePattern.YYYY_MM_DD,
                dateKeepOriginal = false
            ),
            zoneId = ZoneOffset.UTC
        )
        assertNull(dateErr)
        assertEquals(listOf("2025-12-30.png", "2025-12-30_02.png", "2025-12-30_03.png"), datePlan.map { it.newName })
        assertTrue(datePlan.all { it.conflictError == null })
    }

    @Test
    fun invalidRegexReturnsHelpfulErrorWithoutCrashing() {
        val nodes = listOf(fakeFile("a.txt"))
        val (_, err) = BatchRenamer.previewRenames(
            nodes = nodes,
            existingSiblingNames = setOf("a.txt"),
            spec = BatchRenameSpec(
                mode = BatchRenameMode.FIND_REPLACE,
                findText = "[unclosed",
                replaceText = "x",
                useRegex = true
            )
        )
        assertNotNull(err)
    }
}
