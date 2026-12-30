package com.folio.files.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Allocation-lean formatters optimized for 120Hz scrolling over large directories.
 * Caches day/year epoch boundaries per minute so formatting thousands of rows never
 * allocates GregorianCalendar instances per item.
 */
object FileFormatters {

    private val timeFormat = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    private val monthDayFormat = ThreadLocal.withInitial { SimpleDateFormat("M月d日", Locale.getDefault()) }
    private val fullDateFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy/M/d", Locale.getDefault()) }
    private val fullDateTimeFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    private data class DayBoundaries(
        val computedAtMs: Long,
        val todayStartMs: Long,
        val yesterdayStartMs: Long,
        val yearStartMs: Long,
        val nextDayStartMs: Long
    )

    @Volatile
    private var cachedBoundaries: DayBoundaries? = null

    private fun getBoundaries(nowMs: Long): DayBoundaries {
        val current = cachedBoundaries
        if (current != null && nowMs >= current.todayStartMs && nowMs < current.nextDayStartMs) {
            return current
        }
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = cal.timeInMillis
        val nextDayStart = todayStart + 86_400_000L
        val yesterdayStart = todayStart - 86_400_000L
        cal.set(Calendar.DAY_OF_YEAR, 1)
        val yearStart = cal.timeInMillis
        return DayBoundaries(
            computedAtMs = nowMs,
            todayStartMs = todayStart,
            yesterdayStartMs = yesterdayStart,
            yearStartMs = yearStart,
            nextDayStartMs = nextDayStart
        ).also { cachedBoundaries = it }
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0L) return ""
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatRelativeDate(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0L) return ""
        val b = getBoundaries(nowMs)
        val date = Date(epochMs)
        return when {
            epochMs >= b.todayStartMs && epochMs < b.nextDayStartMs ->
                "今天 ${timeFormat.get()?.format(date).orEmpty()}"
            epochMs >= b.yesterdayStartMs && epochMs < b.todayStartMs ->
                "昨天 ${timeFormat.get()?.format(date).orEmpty()}"
            epochMs >= b.yearStartMs && epochMs < b.nextDayStartMs ->
                monthDayFormat.get()?.format(date).orEmpty()
            else ->
                fullDateFormat.get()?.format(date).orEmpty()
        }
    }

    fun formatExactDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return "-"
        return fullDateTimeFormat.get()?.format(Date(epochMs)).orEmpty()
    }
}
