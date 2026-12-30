package com.folio.files.engine

import androidx.compose.runtime.Immutable
import com.folio.files.model.FileNode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

enum class BatchRenameMode(val label: String) {
    FIND_REPLACE("查找替换"),
    ADD_AFFIX("前后缀"),
    SEQUENCE("序号命名"),
    DATE_FORMAT("日期命名"),
    CASE_CONVERT("大小写")
}

enum class CaseMode(val label: String) {
    LOWER("全小写"),
    UPPER("全大写"),
    TITLE("首字母大写")
}

enum class DateRenamePattern(val label: String, val pattern: String) {
    YYYYMMDD("20261230", "yyyyMMdd"),
    YYYY_MM_DD("2026-12-30", "yyyy-MM-dd"),
    YYYYMMDD_HHMMSS("20261230_143000", "yyyyMMdd_HHmmss")
}

@Immutable
data class BatchRenameSpec(
    val mode: BatchRenameMode = BatchRenameMode.FIND_REPLACE,
    // FIND_REPLACE
    val findText: String = "",
    val replaceText: String = "",
    val useRegex: Boolean = false,
    val caseSensitive: Boolean = false,
    val includeExtension: Boolean = false,
    // ADD_AFFIX
    val prefix: String = "",
    val suffix: String = "",
    // SEQUENCE
    val sequenceBase: String = "文件",
    val sequenceKeepOriginal: Boolean = false,
    val sequenceStart: Int = 1,
    val sequencePadDigits: Int = 3,
    val sequenceSeparator: String = "_",
    // DATE_FORMAT
    val datePattern: DateRenamePattern = DateRenamePattern.YYYY_MM_DD,
    val dateKeepOriginal: Boolean = true,
    val dateSeparator: String = "_",
    // CASE_CONVERT
    val caseMode: CaseMode = CaseMode.LOWER
)

@Immutable
data class BatchRenamePlanItem(
    val node: FileNode,
    val oldName: String,
    val newName: String,
    val hasChanged: Boolean,
    val conflictError: String? = null
)

data class BatchRenameExecutionResult(
    val renamedPairs: List<Pair<String, String>>, // oldPath -> newPath
    val failedCount: Int,
    val errorMessage: String? = null
)

/**
 * Pure deterministic Batch Renamer engine supporting Finder-style find/replace (plain & regex),
 * prefix/suffix, zero-padded sequential numbering, modified-date naming, case conversion,
 * live conflict detection, and cyclic-safe two-phase execution.
 */
object BatchRenamer {

    fun previewRenames(
        nodes: List<FileNode>,
        existingSiblingNames: Set<String>,
        spec: BatchRenameSpec,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<List<BatchRenamePlanItem>, String?> {
        if (nodes.isEmpty()) return emptyList<BatchRenamePlanItem>() to null

        var compiledRegex: Regex? = null
        if (spec.mode == BatchRenameMode.FIND_REPLACE && spec.useRegex && spec.findText.isNotEmpty()) {
            val regexRes = runCatching {
                val opts = if (spec.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                Regex(spec.findText, opts)
            }
            if (regexRes.isFailure) {
                val unchanged = nodes.map { BatchRenamePlanItem(it, it.name, it.name, false) }
                return unchanged to "正则表达式语法无效：${regexRes.exceptionOrNull()?.message}"
            }
            compiledRegex = regexRes.getOrNull()
        }

        val dateFormatter = if (spec.mode == BatchRenameMode.DATE_FORMAT) {
            DateTimeFormatter.ofPattern(spec.datePattern.pattern, Locale.ROOT)
        } else null

        val sourceNames = nodes.map { it.name }.toSet()
        val externalSiblings = existingSiblingNames - sourceNames

        // First pass: generate candidate names
        val rawProposed = ArrayList<String>(nodes.size)
        val dateCounter = HashMap<String, Int>()

        nodes.forEachIndexed { idx, node ->
            val (stem, dotExt) = splitStemAndExtension(node.name, node.isDirectory)
            val proposed = when (spec.mode) {
                BatchRenameMode.FIND_REPLACE -> {
                    if (spec.findText.isEmpty()) {
                        node.name
                    } else {
                        val target = if (spec.includeExtension || node.isDirectory) node.name else stem
                        val replaced = if (compiledRegex != null) {
                            runCatching { compiledRegex.replace(target, spec.replaceText) }.getOrDefault(target)
                        } else {
                            target.replace(spec.findText, spec.replaceText, ignoreCase = !spec.caseSensitive)
                        }
                        if (spec.includeExtension || node.isDirectory) replaced else replaced + dotExt
                    }
                }
                BatchRenameMode.ADD_AFFIX -> {
                    "${spec.prefix}$stem${spec.suffix}$dotExt"
                }
                BatchRenameMode.SEQUENCE -> {
                    val num = (spec.sequenceStart + idx).coerceAtLeast(0)
                    val padded = num.toString().padStart(spec.sequencePadDigits.coerceIn(1, 6), '0')
                    val base = if (spec.sequenceKeepOriginal) stem else spec.sequenceBase.trim()
                    val combined = if (base.isEmpty()) padded else "$base${spec.sequenceSeparator}$padded"
                    combined + dotExt
                }
                BatchRenameMode.DATE_FORMAT -> {
                    val instant = Instant.ofEpochMilli(node.lastModified.coerceAtLeast(0L))
                    val dateStr = dateFormatter!!.format(instant.atZone(zoneId))
                    if (spec.dateKeepOriginal) {
                        "$dateStr${spec.dateSeparator}$stem$dotExt"
                    } else {
                        val key = "$dateStr$dotExt"
                        val seen = dateCounter.getOrDefault(key, 0) + 1
                        dateCounter[key] = seen
                        if (seen == 1) {
                            "$dateStr$dotExt"
                        } else {
                            val seq = seen.toString().padStart(2, '0')
                            "$dateStr${spec.dateSeparator}$seq$dotExt"
                        }
                    }
                }
                BatchRenameMode.CASE_CONVERT -> {
                    val target = if (spec.includeExtension || node.isDirectory) node.name else stem
                    val converted = when (spec.caseMode) {
                        CaseMode.LOWER -> target.lowercase(Locale.getDefault())
                        CaseMode.UPPER -> target.uppercase(Locale.getDefault())
                        CaseMode.TITLE -> toTitleCase(target)
                    }
                    if (spec.includeExtension || node.isDirectory) converted else converted + dotExt
                }
            }
            rawProposed.add(proposed.trim())
        }

        // Second pass: conflict detection (case-insensitive on Android shared storage FUSE/FAT!)
        val batchNameCounts = HashMap<String, Int>(rawProposed.size)
        for (name in rawProposed) {
            val k = name.lowercase(Locale.ROOT)
            batchNameCounts[k] = batchNameCounts.getOrDefault(k, 0) + 1
        }
        val externalLower = externalSiblings.map { it.lowercase(Locale.ROOT) }.toSet()

        val plan = nodes.mapIndexed { idx, node ->
            val newName = rawProposed[idx]
            val changed = newName != node.name
            val lower = newName.lowercase(Locale.ROOT)
            val err = when {
                newName.isEmpty() || newName == "." || newName == ".." -> "新名称不能为空"
                newName.contains('/') || newName.contains('\\') || newName.any { it.code < 0x20 } -> "包含非法路径字符"
                (batchNameCounts[lower] ?: 0) > 1 -> "批次内目标重名"
                changed && lower in externalLower -> "与目录内现有文件重名"
                else -> null
            }
            BatchRenamePlanItem(
                node = node,
                oldName = node.name,
                newName = newName,
                hasChanged = changed,
                conflictError = err
            )
        }

        return plan to null
    }

    /**
     * Executes a validated rename plan safely using a two-phase temp-name pass whenever
     * target names overlap with existing source names in the same batch (e.g., 1->2, 2->3).
     */
    suspend fun executePlan(
        engine: UnifiedFileEngine,
        plan: List<BatchRenamePlanItem>
    ): BatchRenameExecutionResult {
        val actionable = plan.filter { it.hasChanged && it.conflictError == null }
        if (actionable.isEmpty()) {
            return BatchRenameExecutionResult(emptyList(), 0, null)
        }

        val sourceLowerSet = actionable.map { it.oldName.lowercase(Locale.ROOT) }.toSet()
        val needsTwoPhase = actionable.any { item ->
            val targetLower = item.newName.lowercase(Locale.ROOT)
            targetLower in sourceLowerSet && targetLower != item.oldName.lowercase(Locale.ROOT)
        } || actionable.any { item ->
            // Pure case-only rename on case-insensitive Android shared storage also needs 2-phase hop
            item.newName.equals(item.oldName, ignoreCase = true) && item.newName != item.oldName
        }

        val renamedPairs = ArrayList<Pair<String, String>>(actionable.size)
        var failed = 0
        var lastErr: String? = null

        if (!needsTwoPhase) {
            for (item in actionable) {
                val res = engine.rename(item.node.path, item.newName)
                if (res.isSuccess) {
                    val newPath = PathRouter.resolveChild(item.node.parentPath, item.newName)
                    renamedPairs.add(item.node.path to newPath)
                } else {
                    failed++
                    lastErr = res.exceptionOrNull()?.message
                }
            }
            return BatchRenameExecutionResult(renamedPairs, failed, lastErr)
        }

        // Phase 1: move each item to a collision-free temporary name in the same parent folder
        val token = UUID.randomUUID().toString().take(8)
        data class Staged(val original: BatchRenamePlanItem, val tempPath: String)
        val stagedList = ArrayList<Staged>(actionable.size)

        actionable.forEachIndexed { idx, item ->
            val tempName = ".folio_br_${token}_${idx}_${item.oldName.take(20)}"
            val res = engine.rename(item.node.path, tempName)
            if (res.isSuccess) {
                stagedList.add(Staged(item, PathRouter.resolveChild(item.node.parentPath, tempName)))
            } else {
                failed++
                lastErr = res.exceptionOrNull()?.message
            }
        }

        // Phase 2: move each staged temp item to its final target name
        for (st in stagedList) {
            val res = engine.rename(st.tempPath, st.original.newName)
            if (res.isSuccess) {
                val finalPath = PathRouter.resolveChild(st.original.node.parentPath, st.original.newName)
                renamedPairs.add(st.original.node.path to finalPath)
            } else {
                // Attempt rollback to original name on failure
                engine.rename(st.tempPath, st.original.oldName)
                failed++
                lastErr = res.exceptionOrNull()?.message
            }
        }

        return BatchRenameExecutionResult(renamedPairs, failed, lastErr)
    }

    internal fun splitStemAndExtension(name: String, isDirectory: Boolean): Pair<String, String> {
        if (isDirectory) return name to ""
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) {
            name.substring(0, dot) to name.substring(dot)
        } else {
            name to ""
        }
    }

    private fun toTitleCase(input: String): String {
        val sb = StringBuilder(input.length)
        var capNext = true
        for (ch in input) {
            if (ch.isWhitespace() || ch == '_' || ch == '-' || ch == '.') {
                sb.append(ch)
                capNext = true
            } else if (capNext) {
                sb.append(ch.uppercaseChar())
                capNext = false
            } else {
                sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString()
    }
}
