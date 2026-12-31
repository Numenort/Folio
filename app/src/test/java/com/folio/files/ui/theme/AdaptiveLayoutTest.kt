package com.folio.files.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {

    @Test
    fun phonePortraitKeepsCompactMobileMetrics() {
        val m = FolioAdaptiveMetrics.compute(widthDp = 412, heightDp = 915)
        assertEquals(FolioLayoutClass.COMPACT, m.layoutClass)
        assertFalse(m.isTabletOrWide)
        assertFalse(m.isLandscape)
        assertFalse(m.usePermanentSidebar)
        assertFalse(m.useSideBySideSplitPane)
        assertFalse(m.useSideBySideAnalytics)
        assertFalse(m.useWideListColumns)
        assertEquals(3, m.gridColumns)
        assertEquals(2, m.tabSwitcherColumns)
        assertEquals(0, m.centeredSheetMaxWidthDp)
    }

    @Test
    fun foldableAndTabletLandscapeEnableDesktopGradeMultiPaneLayouts() {
        // Foldable / portrait tablet (768 x 1024)
        val medium = FolioAdaptiveMetrics.compute(widthDp = 768, heightDp = 1024)
        assertEquals(FolioLayoutClass.MEDIUM, medium.layoutClass)
        assertTrue(medium.isTabletOrWide)
        assertFalse(medium.usePermanentSidebar)
        assertTrue(medium.useSideBySideSplitPane)
        assertTrue(medium.useWideListColumns)
        assertEquals(5, medium.gridColumns)
        assertEquals(3, medium.tabSwitcherColumns)

        // 11-inch Android Tablet landscape (1180 x 760)
        val tablet = FolioAdaptiveMetrics.compute(widthDp = 1180, heightDp = 760)
        assertEquals(FolioLayoutClass.EXPANDED, tablet.layoutClass)
        assertTrue(tablet.isTabletOrWide)
        assertTrue(tablet.isLandscape)
        assertTrue(tablet.usePermanentSidebar)
        assertTrue(tablet.useSideBySideSplitPane)
        assertTrue(tablet.useSideBySideAnalytics)
        assertTrue(tablet.useWideListColumns)
        assertEquals(7, tablet.gridColumns)
        assertEquals(4, tablet.tabSwitcherColumns)
        assertEquals(820, tablet.centeredSheetMaxWidthDp)
    }
}
