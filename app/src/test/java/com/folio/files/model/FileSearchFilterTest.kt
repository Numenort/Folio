package com.folio.files.model

import com.folio.files.data.FinderTagColor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileSearchFilterTest {

    @Test
    fun multiCriteriaCategorySizeTimeAndTagFiltering() {
        val now = 1_800_000_000_000L
        val dayMs = 86_400_000L

        val bigRecentVideo = FileNode(
            path = "/storage/emulated/0/DCIM/trip.mp4",
            name = "trip.mp4",
            parentPath = "/storage/emulated/0/DCIM",
            isDirectory = false,
            size = 120L * 1024L * 1024L,
            lastModified = now - 2L * dayMs,
            extension = "mp4",
            isHidden = false,
            backend = StorageBackend.LOCAL_POSIX
        )
        val tinyOldTxt = FileNode(
            path = "/storage/emulated/0/Docs/old.txt",
            name = "old.txt",
            parentPath = "/storage/emulated/0/Docs",
            isDirectory = false,
            size = 4096L,
            lastModified = now - 400L * dayMs,
            extension = "txt",
            isHidden = false,
            backend = StorageBackend.LOCAL_POSIX
        )

        val videoFilter = FileSearchFilter(
            category = CategoryFilterPreset.VIDEO,
            sizePreset = SizeFilterPreset.OVER_50MB,
            timePreset = TimeFilterPreset.LAST_7D,
            tagColor = FinderTagColor.RED
        )
        assertTrue(videoFilter.matches(bigRecentVideo, setOf(FinderTagColor.RED), now))
        assertFalse(videoFilter.matches(bigRecentVideo, emptySet(), now))
        assertFalse(videoFilter.matches(tinyOldTxt, setOf(FinderTagColor.RED), now))

        val oldSmallFilter = FileSearchFilter(
            category = CategoryFilterPreset.CODE_TEXT,
            sizePreset = SizeFilterPreset.UNDER_1MB,
            timePreset = TimeFilterPreset.OLDER_1Y
        )
        assertTrue(oldSmallFilter.matches(tinyOldTxt, emptySet(), now))
        assertFalse(oldSmallFilter.matches(bigRecentVideo, emptySet(), now))
    }
}
