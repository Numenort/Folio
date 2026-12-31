package com.folio.files.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DonutChartMathTest {

    @Test
    fun emptyOrZeroSizeDirectoryReturnsNoSlicesAndNoNaN() {
        val (slicesEmpty, itemsEmpty) = DonutChartMath.buildChartData(emptyList())
        assertTrue(slicesEmpty.isEmpty())
        assertTrue(itemsEmpty.isEmpty())

        val (slicesZero, itemsZero) = DonutChartMath.buildChartData(
            listOf(
                DonutChartMath.RawEntry("/a", "EmptyDir", true, 0L),
                DonutChartMath.RawEntry("/b", "empty.txt", false, 0L)
            )
        )
        assertTrue(slicesZero.isEmpty())
        assertEquals(2, itemsZero.size)
        assertEquals(0f, itemsZero[0].fraction, 0.0001f)
    }

    @Test
    fun slicesAlwaysSumTo360DegreesAndRankLargestFirst() {
        val entries = listOf(
            DonutChartMath.RawEntry("/root/Small", "Small", true, 100L),
            DonutChartMath.RawEntry("/root/Huge", "Huge", true, 600L),
            DonutChartMath.RawEntry("/root/Medium", "Medium", true, 300L)
        )
        val (slices, ranked) = DonutChartMath.buildChartData(entries)
        assertEquals(3, slices.size)
        assertEquals(listOf("Huge", "Medium", "Small"), ranked.map { it.name })
        assertEquals(0.6f, slices[0].fraction, 0.001f)
        assertEquals(0.3f, slices[1].fraction, 0.001f)
        assertEquals(0.1f, slices[2].fraction, 0.001f)
        assertEquals(360f, slices.sumOf { it.sweepAngleDeg.toDouble() }.toFloat(), 0.01f)
    }

    @Test
    fun manyFoldersGroupTailIntoOthersSliceWhileKeepingFullRankedList() {
        val entries = (1..12).map { i ->
            DonutChartMath.RawEntry("/root/Dir$i", "Dir$i", true, (13 - i) * 1000L)
        }
        val (slices, ranked) = DonutChartMath.buildChartData(entries)
        assertEquals(12, ranked.size)
        assertEquals(DonutChartMath.MAX_PRIMARY_SLICES + 1, slices.size)
        assertTrue(slices.last().isOthersGroup)
        assertEquals(5, slices.last().othersCount)
        assertFalse(slices.first().isOthersGroup)
        assertEquals(360f, slices.sumOf { it.sweepAngleDeg.toDouble() }.toFloat(), 0.01f)
    }

    @Test
    fun hitTestDetectsCenterHoleAndCorrectClockwiseSlices() {
        // Larger slice (60% -> 0..216 deg clockwise from 12 o'clock) gets 3 o'clock,
        // Smaller slice (40% -> 216..360 deg) gets 9 o'clock.
        val (slices, _) = DonutChartMath.buildChartData(
            listOf(
                DonutChartMath.RawEntry("/root/FirstLargest", "FirstLargest", true, 600L),
                DonutChartMath.RawEntry("/root/SecondSmaller", "SecondSmaller", true, 400L)
            )
        )
        val cx = 100f
        val cy = 100f
        val innerR = 60f
        val outerR = 100f

        // Center hole tap -> CENTER_HOLE
        val centerHit = DonutChartMath.hitTest(100f, 100f, cx, cy, innerR, outerR, slices)
        assertEquals(DonutChartMath.HitZoneType.CENTER_HOLE, centerHit.zone)

        // 3 o'clock (x=180, y=100 -> 90 deg) -> first slice (FirstLargest)
        val rightHit = DonutChartMath.hitTest(180f, 100f, cx, cy, innerR, outerR, slices)
        assertEquals(DonutChartMath.HitZoneType.SLICE, rightHit.zone)
        assertNotNull(rightHit.slice)
        assertEquals("/root/FirstLargest", rightHit.slice?.path)

        // 9 o'clock (x=20, y=100 -> 270 deg) -> second slice (SecondSmaller)
        val leftHit = DonutChartMath.hitTest(20f, 100f, cx, cy, innerR, outerR, slices)
        assertEquals(DonutChartMath.HitZoneType.SLICE, leftHit.zone)
        assertEquals("/root/SecondSmaller", leftHit.slice?.path)

        // Far outside -> NONE
        val outHit = DonutChartMath.hitTest(250f, 250f, cx, cy, innerR, outerR, slices)
        assertEquals(DonutChartMath.HitZoneType.NONE, outHit.zone)
    }

    @Test
    fun systemVirtualSliceGetsDedicatedColorAndPreservesFull360Sweep() {
        val entries = listOf(
            DonutChartMath.RawEntry("/storage/emulated/0/DCIM", "DCIM", true, 40_000L),
            DonutChartMath.RawEntry("/storage/emulated/0/Android", "Android", true, 60_000L),
            DonutChartMath.RawEntry(
                path = DonutChartMath.SYSTEM_VIRTUAL_PATH,
                name = "应用与系统占用",
                isDirectory = false,
                bytes = 100_000L,
                isSystemVirtual = true
            )
        )
        val (slices, ranked) = DonutChartMath.buildChartData(entries)
        assertEquals(3, slices.size)
        val sysSlice = slices.first { it.isSystemVirtual }
        assertEquals(DonutChartMath.SYSTEM_COLOR_INDEX, sysSlice.colorIndex)
        assertEquals(0.5f, sysSlice.fraction, 0.001f)
        assertEquals(360f, slices.sumOf { it.sweepAngleDeg.toDouble() }.toFloat(), 0.01f)
        assertTrue(ranked.first().isSystemVirtual)
    }

    @Test
    fun androidDirectoryPreservesDataObbSubtitleOverrideInInternalStorageRing() {
        val androidHint = "含 data (72.0 GB) · obb (15.0 GB)"
        val entries = listOf(
            DonutChartMath.RawEntry("/storage/emulated/0/DCIM", "DCIM", true, 40_000_000_000L),
            DonutChartMath.RawEntry(
                path = "/storage/emulated/0/Android",
                name = "Android",
                isDirectory = true,
                bytes = 90_000_000_000L,
                subtitleOverride = androidHint
            ),
            DonutChartMath.RawEntry(
                path = DonutChartMath.SYSTEM_VIRTUAL_PATH,
                name = "应用与系统占用",
                isDirectory = false,
                bytes = 90_000_000_000L,
                isSystemVirtual = true,
                subtitleOverride = "已装应用本体、/data/data 私有数据及系统分区（无 Root 不可浏览）"
            )
        )
        val (slices, ranked) = DonutChartMath.buildChartData(entries)
        assertEquals(3, slices.size)
        assertEquals(360f, slices.sumOf { it.sweepAngleDeg.toDouble() }.toFloat(), 0.01f)

        val androidItem = ranked.first { it.path == "/storage/emulated/0/Android" }
        assertEquals(androidHint, androidItem.subtitleOverride)
        assertEquals(90.0 / 220.0, androidItem.fraction.toDouble(), 0.001)
        assertFalse(androidItem.isSystemVirtual)

        val androidSlice = slices.first { it.path == "/storage/emulated/0/Android" }
        assertTrue(androidSlice.isDirectory)
        assertFalse(androidSlice.isOthersGroup)
        assertEquals(90_000_000_000L, androidSlice.bytes)
    }
}
