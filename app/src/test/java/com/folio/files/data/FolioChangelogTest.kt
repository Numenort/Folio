package com.folio.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolioChangelogTest {

    @Test
    fun allReleasesAreStrictlyDescendingAndNonEmpty() {
        val releases = FolioChangelog.allReleases
        assertTrue(releases.isNotEmpty())
        for (i in 0 until releases.size - 1) {
            assertTrue(
                "Version codes must be strictly descending",
                releases[i].versionCode > releases[i + 1].versionCode
            )
        }
        releases.forEach { note ->
            assertTrue(note.versionName.isNotBlank())
            assertTrue(note.title.isNotBlank())
            assertTrue(note.highlights.isNotEmpty())
        }
    }

    @Test
    fun notesToShowOnLaunchTriggersOncePerUpdateAndIncludesSkippedVersions() {
        val latest = FolioChangelog.allReleases.first()

        // Already seen current version -> show nothing
        assertTrue(FolioChangelog.notesToShowOnLaunch(latest.versionCode, latest.versionCode).isEmpty())
        assertTrue(FolioChangelog.notesToShowOnLaunch(latest.versionCode + 1, latest.versionCode).isEmpty())

        // Upgrading from an older build before changelog tracking (0) -> shows latest release
        val fromZero = FolioChangelog.notesToShowOnLaunch(0, latest.versionCode)
        assertEquals(1, fromZero.size)
        assertEquals(latest.versionCode, fromZero.first().versionCode)

        // Skipping multiple versions (e.g. from v1.6.2 (11) -> v1.12.3 (31)) -> shows all missed versions newest-first
        val multiJump = FolioChangelog.notesToShowOnLaunch(11, 31)
        assertEquals(listOf(31, 30, 29, 28, 27, 26, 25, 24, 23, 22, 21, 20, 19, 18, 17, 16, 15, 14, 13, 12), multiJump.map { it.versionCode })
    }
}
