package com.folio.files.engine

import com.folio.files.model.FileNode
import com.folio.files.model.SortConfig
import com.folio.files.model.SortDirection
import com.folio.files.model.SortField

/**
 * Allocation-free natural comparator matching macOS Finder & Windows Explorer ordering:
 * e.g. "file2.txt" < "file10.txt", "IMG_001.jpg" < "IMG_2.jpg".
 */
object NaturalSortComparator {

    fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length

        while (i < lenA && j < lenB) {
            val ca = a[i]
            val cb = b[j]
            val da = ca in '0'..'9'
            val db = cb in '0'..'9'

            if (da && db) {
                val startA = i
                val startB = j
                while (i < lenA && a[i] == '0') i++
                while (j < lenB && b[j] == '0') j++
                val nzStartA = i
                val nzStartB = j
                while (i < lenA && a[i] in '0'..'9') i++
                while (j < lenB && b[j] in '0'..'9') j++

                val sigLenA = i - nzStartA
                val sigLenB = j - nzStartB
                if (sigLenA != sigLenB) {
                    return sigLenA.compareTo(sigLenB)
                }
                for (k in 0 until sigLenA) {
                    val diff = a[nzStartA + k].compareTo(b[nzStartB + k])
                    if (diff != 0) return diff
                }
                // Same numeric value; tie-break by fewer leading zeros (or original length)
                val rawLenA = i - startA
                val rawLenB = j - startB
                if (rawLenA != rawLenB) {
                    return rawLenA.compareTo(rawLenB)
                }
            } else {
                val la = ca.lowercaseChar()
                val lb = cb.lowercaseChar()
                if (la != lb) return la.compareTo(lb)
                i++
                j++
            }
        }
        val lenCmp = (lenA - i).compareTo(lenB - j)
        return if (lenCmp != 0) lenCmp else a.compareTo(b)
    }

    fun sortNodes(nodes: List<FileNode>, config: SortConfig): List<FileNode> {
        if (nodes.size <= 1) return nodes
        val sign = if (config.direction == SortDirection.ASC) 1 else -1
        return nodes.sortedWith { a, b ->
            if (config.foldersFirst && a.isDirectory != b.isDirectory) {
                return@sortedWith if (a.isDirectory) -1 else 1
            }
            val primary = when (config.field) {
                SortField.NAME -> compareNatural(a.name, b.name)
                SortField.DATE -> a.lastModified.compareTo(b.lastModified)
                SortField.SIZE -> a.size.compareTo(b.size)
                SortField.TYPE -> {
                    val extCmp = a.extension.compareTo(b.extension)
                    if (extCmp != 0) extCmp else compareNatural(a.name, b.name)
                }
            }
            val directed = primary * sign
            if (directed != 0) directed else compareNatural(a.name, b.name)
        }
    }
}
