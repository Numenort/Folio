package com.folio.files.engine

import com.folio.files.model.FileNode
import com.folio.files.model.SortConfig
import com.folio.files.model.SortDirection
import com.folio.files.model.SortField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalSortComparatorTest {

    private fun node(name: String, isDir: Boolean = false, size: Long = 100L, mtime: Long = 1000L): FileNode =
        FileNode(
            path = "/storage/emulated/0/$name",
            name = name,
            parentPath = "/storage/emulated/0",
            isDirectory = isDir,
            size = if (isDir) -1L else size,
            lastModified = mtime,
            extension = PathRouter.extensionOf(name, isDir),
            isHidden = name.startsWith(".")
        )

    @Test
    fun naturalSortOrdersNumericSuffixesHumanStyle() {
        val input = listOf(
            node("photo10.jpg"),
            node("photo2.jpg"),
            node("photo1.jpg"),
            node("photo20.jpg"),
            node("Photo3.jpg")
        )
        val sorted = NaturalSortComparator.sortNodes(input, SortConfig(SortField.NAME, SortDirection.ASC))
        assertEquals(
            listOf("photo1.jpg", "photo2.jpg", "Photo3.jpg", "photo10.jpg", "photo20.jpg"),
            sorted.map { it.name }
        )
    }

    @Test
    fun foldersFirstKeepsDirectoriesAboveFilesEvenInDescendingMode() {
        val input = listOf(
            node("z_file.txt", isDir = false),
            node("a_dir", isDir = true),
            node("b_dir", isDir = true),
            node("a_file.txt", isDir = false)
        )
        val sorted = NaturalSortComparator.sortNodes(
            input,
            SortConfig(SortField.NAME, SortDirection.DESC, foldersFirst = true)
        )
        assertEquals(listOf("b_dir", "a_dir", "z_file.txt", "a_file.txt"), sorted.map { it.name })
    }

    @Test
    fun leadingZerosCompareNumericallyThenByLength() {
        assertTrue(NaturalSortComparator.compareNatural("img_001.png", "img_2.png") < 0)
        assertTrue(NaturalSortComparator.compareNatural("img_2.png", "img_02.png") < 0)
    }

    @Test
    fun sortBySizeDescendingOrdersLargestFirst() {
        val input = listOf(
            node("small.bin", size = 10L),
            node("huge.bin", size = 5000L),
            node("mid.bin", size = 500L)
        )
        val sorted = NaturalSortComparator.sortNodes(
            input,
            SortConfig(SortField.SIZE, SortDirection.DESC, foldersFirst = true)
        )
        assertEquals(listOf("huge.bin", "mid.bin", "small.bin"), sorted.map { it.name })
    }
}
