package com.folio.files.engine

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageInsightsEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun findLargestFilesReturnsExactTopNOrderedDescending() = runTest {
        val root = tempFolder.newFolder("large_root")
        val sub = File(root, "nested").apply { mkdirs() }

        val sizes = listOf(100, 5000, 250, 9000, 1200, 4500, 8000, 300, 7000, 6000)
        sizes.forEachIndexed { idx, sz ->
            val dir = if (idx % 2 == 0) root else sub
            File(dir, "file_$idx.bin").writeBytes(ByteArray(sz) { (idx + it).toByte() })
        }

        val top4 = StorageInsightsEngine.findLargestFiles(listOf(root.absolutePath), topN = 4)
        assertEquals(4, top4.size)
        assertEquals(listOf(9000L, 8000L, 7000L, 6000L), top4.map { it.size })
    }

    @Test
    fun findDuplicateFilesDetectsExactMatchesAndRejectsPartialCollisions() = runTest {
        val root = tempFolder.newFolder("dup_root")
        val folderA = File(root, "a").apply { mkdirs() }
        val folderB = File(root, "b").apply { mkdirs() }

        // Group 1: Two identical 80 KB files (exceeds 48 KB partial sample -> exercises all 3 stages)
        val payloadLarge = ByteArray(80 * 1024) { (it * 31).toByte() }
        val large1 = File(folderA, "video_copy_1.bin").apply { writeBytes(payloadLarge) }
        val large2 = File(folderB, "video_copy_2.bin").apply { writeBytes(payloadLarge) }
        large1.setLastModified(1_700_000_000_000L)
        large2.setLastModified(1_700_000_500_000L)

        // Near-collision pair: Same 80 KB size, IDENTICAL head 16KB + mid 16KB + tail 16KB,
        // differing only at byte offset 20,000 -> Stage 3 full SHA-256 MUST separate them!
        val nearBase = ByteArray(80 * 1024) { (it * 17 + 5).toByte() }
        val nearDiff = nearBase.copyOf().also { it[20_000] = (it[20_000].toInt() xor 0xFF).toByte() }
        File(folderA, "near_1.bin").writeBytes(nearBase)
        File(folderB, "near_2.bin").writeBytes(nearDiff)

        // Group 2: Two identical 20 KB files
        val payloadMed = ByteArray(20 * 1024) { (it + 7).toByte() }
        File(folderA, "doc_1.pdf").writeBytes(payloadMed)
        File(folderB, "doc_2.pdf").writeBytes(payloadMed)

        // Unique 15 KB file
        File(root, "unique.txt").writeBytes(ByteArray(15 * 1024) { 42 })

        val result = StorageInsightsEngine.findDuplicateFiles(
            rootPaths = listOf(root.absolutePath),
            minSizeBytes = 10L * 1024L
        )

        assertEquals(7, result.scannedFiles)
        assertEquals(2, result.groups.size)
        assertEquals(80L * 1024L + 20L * 1024L, result.totalReclaimableBytes)

        // First group sorted by highest reclaimable bytes (80 KB) and newest file placed first
        val biggestGroup = result.groups[0]
        assertEquals(80L * 1024L, biggestGroup.fileSize)
        assertEquals(2, biggestGroup.files.size)
        assertEquals("video_copy_2.bin", biggestGroup.files[0].name)

        // Verify near-collision files are NOT grouped as duplicates
        val allGroupedNames = result.groups.flatMap { g -> g.files.map { it.name } }.toSet()
        assertTrue("near_1.bin" !in allGroupedNames)
        assertTrue("near_2.bin" !in allGroupedNames)
    }
}
