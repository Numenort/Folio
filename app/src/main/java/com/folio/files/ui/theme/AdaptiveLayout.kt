package com.folio.files.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

enum class FolioLayoutClass {
    /** Phones in portrait (< 600dp width). */
    COMPACT,
    /** Foldables unfolded, small tablets in portrait, or split-screen panes (600dp–839dp). */
    MEDIUM,
    /** Android tablets in landscape or large screens (>= 840dp). */
    EXPANDED
}

/**
 * Pure-JVM testable responsive layout metrics driving Folio's Phone / Foldable / Android Tablet UI.
 */
@Immutable
data class FolioAdaptiveMetrics(
    val widthDp: Int = 412,
    val heightDp: Int = 915,
    val layoutClass: FolioLayoutClass = FolioLayoutClass.COMPACT,
    val isLandscape: Boolean = false,
    val usePermanentSidebar: Boolean = false,
    val useSideBySideSplitPane: Boolean = false,
    val useSideBySideAnalytics: Boolean = false,
    val useWideListColumns: Boolean = false,
    val gridColumns: Int = 3,
    val tabSwitcherColumns: Int = 2,
    val centeredSheetMaxWidthDp: Int = 0
) {
    val isTabletOrWide: Boolean get() = layoutClass != FolioLayoutClass.COMPACT

    companion object {
        fun compute(widthDp: Int, heightDp: Int): FolioAdaptiveMetrics {
            val w = widthDp.coerceAtLeast(320)
            val h = heightDp.coerceAtLeast(320)
            val layoutClass = when {
                w >= 840 -> FolioLayoutClass.EXPANDED
                w >= 600 -> FolioLayoutClass.MEDIUM
                else -> FolioLayoutClass.COMPACT
            }
            val gridCols = when {
                w >= 1150 -> 7
                w >= 900 -> 6
                w >= 700 -> 5
                w >= 520 -> 4
                else -> 3
            }
            val tabCols = when {
                w >= 900 -> 4
                w >= 600 -> 3
                else -> 2
            }
            return FolioAdaptiveMetrics(
                widthDp = w,
                heightDp = h,
                layoutClass = layoutClass,
                isLandscape = w > h,
                usePermanentSidebar = w >= 840,
                useSideBySideSplitPane = w >= 680,
                useSideBySideAnalytics = w >= 780,
                useWideListColumns = w >= 680,
                gridColumns = gridCols,
                tabSwitcherColumns = tabCols,
                centeredSheetMaxWidthDp = if (w >= 840) 820 else 0
            )
        }
    }
}

val LocalFolioAdaptiveMetrics = compositionLocalOf { FolioAdaptiveMetrics() }
