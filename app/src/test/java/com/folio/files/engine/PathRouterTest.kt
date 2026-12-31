package com.folio.files.engine

import com.folio.files.model.StorageVolumeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PathRouterTest {

    private val volumes = listOf(
        StorageVolumeInfo(
            id = "primary",
            name = "内部存储",
            rootPath = "/storage/emulated/0",
            totalBytes = 256_000_000_000L,
            freeBytes = 100_000_000_000L,
            isPrimary = true,
            isRemovable = false
        ),
        StorageVolumeInfo(
            id = "ABCD-1234",
            name = "SD 卡",
            rootPath = "/storage/ABCD-1234",
            totalBytes = 128_000_000_000L,
            freeBytes = 64_000_000_000L,
            isPrimary = false,
            isRemovable = true
        )
    )
    private val roots = volumes.map { it.rootPath }

    @Test
    fun normalizeCollapsesDotsAndSlashes() {
        assertEquals("/storage/emulated/0/Download", PathRouter.normalize("/storage/emulated/0//Download/"))
        assertEquals("/storage/emulated/0/DCIM", PathRouter.normalize("/storage/emulated/0/Download/../DCIM"))
    }

    @Test
    fun scopeBlocksSystemRootAndAllowsStorageAndAndroidData() {
        assertFalse(PathRouter.isWithinAllowedScope("/", roots))
        assertFalse(PathRouter.isWithinAllowedScope("/system/bin", roots))
        assertFalse(PathRouter.isWithinAllowedScope("/data/local/tmp", roots))
        assertFalse(PathRouter.isWithinAllowedScope("/storage", roots))

        assertTrue(PathRouter.isWithinAllowedScope("/storage/emulated/0", roots))
        assertTrue(PathRouter.isWithinAllowedScope("/storage/emulated/0/Download/a.pdf", roots))
        assertTrue(PathRouter.isWithinAllowedScope("/storage/emulated/0/Android/data/com.tencent.mm", roots))
        assertTrue(PathRouter.isWithinAllowedScope("/storage/ABCD-1234/Android/obb/com.game", roots))
    }

    @Test
    fun parentOfStopsAtVolumeRoot() {
        assertNull(PathRouter.parentOf("/storage/emulated/0", roots))
        assertNull(PathRouter.parentOf("/storage/ABCD-1234", roots))
        assertEquals("/storage/emulated/0", PathRouter.parentOf("/storage/emulated/0/Download", roots))
        assertEquals("/storage/emulated/0/Android", PathRouter.parentOf("/storage/emulated/0/Android/data", roots))
    }

    @Test
    fun restrictedAndroidPathDetectionWorksForBothVolumes() {
        assertFalse(PathRouter.isRestrictedAndroidPath("/storage/emulated/0/Android", roots))
        assertFalse(PathRouter.isRestrictedAndroidPath("/storage/emulated/0/Android/media", roots))
        assertTrue(PathRouter.isRestrictedAndroidPath("/storage/emulated/0/Android/data", roots))
        assertTrue(PathRouter.isRestrictedAndroidPath("/storage/emulated/0/Android/data/com.tencent.mm/files", roots))
        assertTrue(PathRouter.isRestrictedAndroidPath("/storage/emulated/0/Android/obb", roots))
        assertTrue(PathRouter.isRestrictedAndroidPath("/storage/ABCD-1234/Android/data/com.app", roots))

        assertEquals("com.tencent.mm", PathRouter.extractAppPackageName("/storage/emulated/0/Android/data/com.tencent.mm/MicroMsg", roots))
        assertNull(PathRouter.extractAppPackageName("/storage/emulated/0/Android/data", roots))
    }

    @Test
    fun androidRootAndDataObbRootDetectionMatchesExactTargets() {
        assertTrue(PathRouter.isAndroidRoot("/storage/emulated/0/Android", roots))
        assertTrue(PathRouter.isAndroidRoot("/storage/emulated/0/Android/", roots))
        assertTrue(PathRouter.isAndroidRoot("/storage/ABCD-1234/Android", roots))
        assertFalse(PathRouter.isAndroidRoot("/storage/emulated/0", roots))
        assertFalse(PathRouter.isAndroidRoot("/storage/emulated/0/Android/data", roots))
        assertFalse(PathRouter.isAndroidRoot("/storage/emulated/0/Android/obb", roots))
        assertFalse(PathRouter.isAndroidRoot("/storage/emulated/0/Download/Android", roots))

        assertTrue(PathRouter.isAndroidDataOrObbRoot("/storage/emulated/0/Android/data", roots))
        assertTrue(PathRouter.isAndroidDataOrObbRoot("/storage/emulated/0/Android/obb", roots))
        assertTrue(PathRouter.isAndroidDataOrObbRoot("/storage/ABCD-1234/Android/data", roots))
        assertTrue(PathRouter.isAndroidDataOrObbRoot("/storage/ABCD-1234/Android/obb", roots))
        assertFalse(PathRouter.isAndroidDataOrObbRoot("/storage/emulated/0/Android/data/com.tencent.mm", roots))
        assertFalse(PathRouter.isAndroidDataOrObbRoot("/storage/emulated/0/Android/media", roots))
    }

    @Test
    fun safDocumentIdRoundTripWorks() {
        assertEquals(
            "primary:Android/data/com.tencent.mm",
            PathRouter.toExternalStorageDocumentId("/storage/emulated/0/Android/data/com.tencent.mm")
        )
        assertEquals(
            "/storage/emulated/0/Android/data/com.tencent.mm",
            PathRouter.fromExternalStorageDocumentId("primary:Android/data/com.tencent.mm")
        )
        assertEquals(
            "ABCD-1234:Photos/2026",
            PathRouter.toExternalStorageDocumentId("/storage/ABCD-1234/Photos/2026")
        )
        assertEquals(
            "/storage/ABCD-1234/Photos/2026",
            PathRouter.fromExternalStorageDocumentId("ABCD-1234:Photos/2026")
        )
    }

    @Test
    fun breadcrumbsUseFriendlyVolumeName() {
        val crumbs = PathRouter.buildBreadcrumbs("/storage/emulated/0/Download/PDF", volumes)
        assertEquals(3, crumbs.size)
        assertEquals("内部存储", crumbs[0].label)
        assertEquals("/storage/emulated/0", crumbs[0].path)
        assertEquals("Download", crumbs[1].label)
        assertEquals("PDF", crumbs[2].label)
        assertEquals("/storage/emulated/0/Download/PDF", crumbs[2].path)
    }

    @Test
    fun nonConflictingNameAppendsCounterBeforeExtension() {
        val existing = setOf("report.pdf", "report (1).pdf", "docs")
        assertEquals("report (2).pdf", PathRouter.generateNonConflictingName(existing, "report.pdf", false))
        assertEquals("docs (1)", PathRouter.generateNonConflictingName(existing, "docs", true))
    }
}
