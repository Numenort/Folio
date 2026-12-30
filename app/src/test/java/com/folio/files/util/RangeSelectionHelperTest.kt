package com.folio.files.util

import org.junit.Assert.assertEquals
import org.junit.Test

class RangeSelectionHelperTest {

    private val ordered = listOf("a", "b", "c", "d", "e", "f")

    @Test
    fun selectRangeForwardAndBackward() {
        val forward = RangeSelectionHelper.selectRangeTo(
            orderedPaths = ordered,
            existingSelection = setOf("b"),
            anchorPath = "b",
            targetPath = "e"
        )
        assertEquals(setOf("b", "c", "d", "e"), forward)

        val backward = RangeSelectionHelper.selectRangeTo(
            orderedPaths = ordered,
            existingSelection = setOf("e"),
            anchorPath = "e",
            targetPath = "b"
        )
        assertEquals(setOf("b", "c", "d", "e"), backward)
    }

    @Test
    fun fillBoundingRangeSelectsEverythingBetweenMinAndMax() {
        val filled = RangeSelectionHelper.fillBoundingRange(
            orderedPaths = ordered,
            existingSelection = setOf("b", "f")
        )
        assertEquals(setOf("b", "c", "d", "e", "f"), filled)
    }
}
