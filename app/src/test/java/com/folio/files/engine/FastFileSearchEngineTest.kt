package com.folio.files.engine

import com.folio.files.data.FinderTagColor
import com.folio.files.model.CategoryFilterPreset
import com.folio.files.model.FileNode
import com.folio.files.model.FileSearchFilter
import com.folio.files.model.SizeFilterPreset
import com.folio.files.model.SortConfig
import com.folio.files.model.SortDirection
import com.folio.files.model.SortField
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FastFileSearchEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun escapeSqlLikeEscapesWildcardsAndBackslash() {
        assertEquals("report\\_2026\\%final\\\\v1", FastFileSearchEngine.escapeSqlLike("report_2026%final\\v1"))
        assertEquals("简历pdf", FastFileSearchEngine.escapeSqlLike("简历pdf"))
    }

    @Test
    fun leafExtensionHeuristicSkipsMediaFilesButNeverPackageOrVersionDirs() {
        assertTrue(FastFileSearchEngine.isLikelyLeafFileByExtension("IMG_001.JPG"))
        assertTrue(FastFileSearchEngine.isLikelyLeafFileByExtension("movie.mp4"))
        assertTrue(FastFileSearchEngine.isLikelyLeafFileByExtension("song.flac"))
        assertTrue(FastFileSearchEngine.isLikelyLeafFileByExtension("manual.pdf"))
        assertTrue(FastFileSearchEngine.isLikelyLeafFileByExtension("backup.zip"))

        // Android app package folders, version folders, and dotfiles MUST NOT be skipped
        assertFalse(FastFileSearchEngine.isLikelyLeafFileByExtension("com.tencent.mm"))
        assertFalse(FastFileSearchEngine.isLikelyLeafFileByExtension("com.eg.android.AlipayGphone"))
        assertFalse(FastFileSearchEngine.isLikelyLeafFileByExtension("v1.8.2"))
        assertFalse(FastFileSearchEngine.isLikelyLeafFileByExtension("2026.12.31"))
        assertFalse(FastFileSearchEngine.isLikelyLeafFileByExtension(".nomedia"))
        assertFalse(FastFileSearchEngine.isLikelyLeafFileByExtension("Downloads"))
    }

    @Test
    fun parallelWalkExcludesTrashVaultAndRespectsShowHidden() = runTest {
        val root = tempFolder.root
        val docs = File(root, "Documents").apply { mkdirs() }
        val nested = File(docs, "Work/2026").apply { mkdirs() }
        val trash = File(root, TrashManager.TRASH_DIR_NAME).apply { mkdirs() }
        val vault = File(root, ".folio_vault").apply { mkdirs() }
        val hiddenDir = File(root, ".secret_notes").apply { mkdirs() }

        File(docs, "report_summary.pdf").writeBytes(ByteArray(128))
        File(nested, "Report_Q4.txt").writeText("quarterly report")
        File(trash, "report_deleted.pdf").writeBytes(ByteArray(64))
        File(vault, "report_secret.enc").writeBytes(ByteArray(64))
        File(hiddenDir, "report_hidden.txt").writeText("hidden")

        val visibleHits = FastFileSearchEngine.walkPosixParallel(
            rootPath = root.path,
            query = "report",
            showHidden = false
        )
        assertEquals(
            setOf("report_summary.pdf", "Report_Q4.txt"),
            visibleHits.map { it.name }.toSet()
        )

        // Even with showHidden = true, .FolioTrash and .folio_vault must NEVER leak into search!
        val hiddenHits = FastFileSearchEngine.walkPosixParallel(
            rootPath = root.path,
            query = "report",
            showHidden = true
        )
        assertEquals(
            setOf("report_summary.pdf", "Report_Q4.txt", "report_hidden.txt"),
            hiddenHits.map { it.name }.toSet()
        )
    }

    @Test
    fun parallelWalkSupportsFilterOnlyEmptyQueryAndTags() = runTest {
        val root = tempFolder.root
        val media = File(root, "Movies").apply { mkdirs() }
        val bigClip = File(media, "vacation.mp4").apply { writeBytes(ByteArray(2 * 1024 * 1024)) }
        File(media, "tiny.txt").writeText("hello")
        val taggedDoc = File(root, "contract.pdf").apply { writeBytes(ByteArray(2048)) }

        val videoFilter = FileSearchFilter(
            category = CategoryFilterPreset.VIDEO,
            sizePreset = SizeFilterPreset.MB_1_TO_50
        )
        val videoHits = FastFileSearchEngine.walkPosixParallel(
            rootPath = root.path,
            query = "",
            showHidden = false,
            filter = videoFilter
        )
        assertEquals(listOf("vacation.mp4"), videoHits.map { it.name })

        val normTagged = PathRouter.normalize(taggedDoc.path)
        val tagFilter = FileSearchFilter(tagColor = FinderTagColor.RED)
        val tagHits = FastFileSearchEngine.walkPosixParallel(
            rootPath = root.path,
            query = "",
            showHidden = false,
            filter = tagFilter,
            tagsByPath = mapOf(normTagged to setOf(FinderTagColor.RED))
        )
        assertEquals(listOf("contract.pdf"), tagHits.map { it.name })
        assertTrue(bigClip.exists())
    }

    @Test
    fun rankSearchResultsPrioritizesExactThenPrefixThenSubstring() {
        val items = listOf(
            fakeNode("my_budget_backup.xlsx", size = 500),
            fakeNode("budget_2026.xlsx", size = 100),
            fakeNode("budget.xlsx", size = 200),
            fakeNode("Budget", isDir = true)
        )

        val rankedByName = FastFileSearchEngine.rankSearchResults(
            items = items,
            query = "budget",
            sortConfig = SortConfig(field = SortField.NAME, direction = SortDirection.ASC, foldersFirst = true)
        )
        // Exact matches ("Budget" dir & "budget.xlsx" stem exact) come first, then prefix, then substring
        assertEquals(
            listOf("Budget", "budget.xlsx", "budget_2026.xlsx", "my_budget_backup.xlsx"),
            rankedByName.map { it.name }
        )

        // When user explicitly sorts by SIZE DESC, honor Size sort instead of Name relevance tiers
        val rankedBySize = FastFileSearchEngine.rankSearchResults(
            items = items,
            query = "budget",
            sortConfig = SortConfig(field = SortField.SIZE, direction = SortDirection.DESC, foldersFirst = true)
        )
        assertEquals(
            listOf("Budget", "my_budget_backup.xlsx", "budget.xlsx", "budget_2026.xlsx"),
            rankedBySize.map { it.name }
        )
    }

    @Test
    fun formatRelativeParentPathCompactsDeepPathsCleanly() {
        val root = "/storage/emulated/0"
        assertEquals("当前目录", FastFileSearchEngine.formatRelativeParentPath(root, root))
        assertEquals("Download", FastFileSearchEngine.formatRelativeParentPath("$root/Download", root))
        assertEquals("Download/2026", FastFileSearchEngine.formatRelativeParentPath("$root/Download/2026", root))
        assertEquals(
            "Documents/…/Final",
            FastFileSearchEngine.formatRelativeParentPath("$root/Documents/Work/2026/Final", root)
        )
    }

    @Test
    fun restrictedSubRootsAndPriorityOrderWorkCorrectly() {
        val roots = listOf("/storage/emulated/0")
        assertEquals(
            listOf("/storage/emulated/0/Android/data", "/storage/emulated/0/Android/obb"),
            FastFileSearchEngine.restrictedSubRootsUnder("/storage/emulated/0", roots)
        )
        assertEquals(
            listOf("/storage/emulated/0/Android/data", "/storage/emulated/0/Android/obb"),
            FastFileSearchEngine.restrictedSubRootsUnder("/storage/emulated/0/Android", roots)
        )
        assertTrue(FastFileSearchEngine.restrictedSubRootsUnder("/storage/emulated/0/Download", roots).isEmpty())
        assertTrue(FastFileSearchEngine.restrictedSubRootsUnder("/storage/emulated/0/Android/data", roots).isEmpty())

        assertTrue(
            FastFileSearchEngine.priorityOrderForTopLevelDir("Download") <
                FastFileSearchEngine.priorityOrderForTopLevelDir("CustomFolder")
        )
        assertTrue(
            FastFileSearchEngine.priorityOrderForTopLevelDir("CustomFolder") <
                FastFileSearchEngine.priorityOrderForTopLevelDir("Android")
        )
    }

    private fun fakeNode(name: String, isDir: Boolean = false, size: Long = 100L): FileNode {
        return FileNode(
            path = "/storage/emulated/0/$name",
            name = name,
            parentPath = "/storage/emulated/0",
            isDirectory = isDir,
            size = if (isDir) -1L else size,
            lastModified = 1_700_000_000_000L,
            extension = PathRouter.extensionOf(name, isDir),
            isHidden = name.startsWith("."),
            backend = StorageBackend.LOCAL_POSIX
        )
    }
}
