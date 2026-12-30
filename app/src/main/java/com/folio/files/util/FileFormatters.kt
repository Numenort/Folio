package com.folio.files.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object FileFormatters {

    private val timeFormat = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    private val monthDayFormat = ThreadLocal.withInitial { SimpleDateFormat("M月d日", Locale.getDefault()) }
    private val fullDateFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy/M/d", Locale.getDefault()) }
    private val fullDateTimeFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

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
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val targetCal = Calendar.getInstance().apply { timeInMillis = epochMs }
        val date = Date(epochMs)

        val sameYear = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)
        val dayDiff = nowCal.get(Calendar.DAY_OF_YEAR) - targetCal.get(Calendar.DAY_OF_YEAR)

        return when {
            sameYear && dayDiff == 0 -> "今天 ${timeFormat.get()?.format(date).orEmpty()}"
            sameYear && dayDiff == 1 -> "昨天 ${timeFormat.get()?.format(date).orEmpty()}"
            sameYear -> monthDayFormat.get()?.format(date).orEmpty()
            else -> fullDateFormat.get()?.format(date).orEmpty()
        }
    }

    fun formatExactDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return "-"
        return fullDateTimeFormat.get()?.format(Date(epochMs)).orEmpty()
    }
}
