package com.folio.files.util

/**
 * Pure deterministic range-selection helper for desktop-like Shift-Click / long-press range selection.
 */
object RangeSelectionHelper {

    /**
     * Selects every item in [orderedPaths] inclusively between [anchorPath] and [targetPath],
     * preserving [existingSelection]. Falls back to the nearest selected index if [anchorPath] is absent.
     */
    fun selectRangeTo(
        orderedPaths: List<String>,
        existingSelection: Set<String>,
        anchorPath: String?,
        targetPath: String
    ): Set<String> {
        val targetIdx = orderedPaths.indexOf(targetPath)
        if (targetIdx < 0) return existingSelection

        var anchorIdx = anchorPath?.let { orderedPaths.indexOf(it) } ?: -1
        if (anchorIdx < 0) {
            anchorIdx = orderedPaths.indices
                .filter { orderedPaths[it] in existingSelection }
                .minByOrNull { kotlin.math.abs(it - targetIdx) }
                ?: targetIdx
        }

        val start = minOf(anchorIdx, targetIdx)
        val end = maxOf(anchorIdx, targetIdx)
        val result = LinkedHashSet<String>(existingSelection.size + (end - start + 1))
        result.addAll(existingSelection)
        for (i in start..end) {
            result.add(orderedPaths[i])
        }
        return result
    }

    /**
     * Fills the entire contiguous range from the first selected item to the last selected item
     * in [orderedPaths].
     */
    fun fillBoundingRange(
        orderedPaths: List<String>,
        existingSelection: Set<String>
    ): Set<String> {
        if (existingSelection.size < 2 || orderedPaths.isEmpty()) return existingSelection
        var minIdx = Int.MAX_VALUE
        var maxIdx = -1
        for (i in orderedPaths.indices) {
            if (orderedPaths[i] in existingSelection) {
                if (i < minIdx) minIdx = i
                if (i > maxIdx) maxIdx = i
            }
        }
        if (minIdx > maxIdx || maxIdx < 0) return existingSelection
        val result = LinkedHashSet<String>(existingSelection.size + (maxIdx - minIdx + 1))
        result.addAll(existingSelection)
        for (i in minIdx..maxIdx) {
            result.add(orderedPaths[i])
        }
        return result
    }
}
