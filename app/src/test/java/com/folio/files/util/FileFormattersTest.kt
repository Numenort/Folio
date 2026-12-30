package com.folio.files.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class FileFormattersTest {

    @Test
    fun formatSizeFormatsAllUnitsCleanly() {
        assertEquals("", FileFormatters.formatSize(-1L))
        assertEquals("0 B", FileFormatters.formatSize(0L))
        assertEquals("512 B", FileFormatters.formatSize(512L))
        assertEquals("1.5 KB", FileFormatters.formatSize(1536L))
        assertEquals("2.50 MB", FileFormatters.formatSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.00 GB", FileFormatters.formatSize(1024L * 1024L * 1024L))
    }

    @Test
    fun formatRelativeDateHandlesTodayYesterdaySameYearAndPastYear() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 30, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = nowCal.timeInMillis

        val todayEarlier = (nowCal.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 15) }.timeInMillis
        val yesterday = nowMs - 86_400_000L
        val earlierThisYear = (nowCal.clone() as Calendar).apply { set(Calendar.MONTH, Calendar.MAY); set(Calendar.DAY_OF_MONTH, 8) }.timeInMillis
        val lastYear = (nowCal.clone() as Calendar).apply { set(Calendar.YEAR, 2025); set(Calendar.MONTH, Calendar.NOVEMBER); set(Calendar.DAY_OF_MONTH, 3) }.timeInMillis

        assertEquals("今天 09:15", FileFormatters.formatRelativeDate(todayEarlier, nowMs))
        assertTrue(FileFormatters.formatRelativeDate(yesterday, nowMs).startsWith("昨天 "))
        assertEquals("5月8日", FileFormatters.formatRelativeDate(earlierThisYear, nowMs))
        assertEquals("2025/11/3", FileFormatters.formatRelativeDate(lastYear, nowMs))
    }
}
