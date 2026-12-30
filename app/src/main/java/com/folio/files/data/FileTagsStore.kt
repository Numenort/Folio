package com.folio.files.data

import androidx.compose.ui.graphics.Color
import com.folio.files.engine.PathRouter
import com.folio.files.util.SimpleJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * macOS Finder-inspired multi-color tags for cross-folder file organization.
 */
enum class FinderTagColor(
    val label: String,
    val color: Color
) {
    RED("重要", Color(0xFFEF4444)),
    ORANGE("待处理", Color(0xFFF97316)),
    YELLOW("灵感", Color(0xFFEAB308)),
    GREEN("已完成", Color(0xFF22C55E)),
    BLUE("工作", Color(0xFF3B82F6)),
    PURPLE("私人", Color(0xFFA855F7))
}

/**
 * Zero-dependency persistent Finder Tags store backed by `folio_tags.json`.
 * Kept in memory for 0ms O(1) lookup during 120Hz LazyColumn scrolling.
 */
class FileTagsStore(private val storageFile: File) {

    private val lock = Any()
    private val _tagsByPath = MutableStateFlow<Map<String, Set<FinderTagColor>>>(emptyMap())
    val tagsByPath: StateFlow<Map<String, Set<FinderTagColor>>> = _tagsByPath.asStateFlow()

    init {
        loadFromDisk()
    }

    fun getTags(path: String): Set<FinderTagColor> {
        return _tagsByPath.value[PathRouter.normalize(path)].orEmpty()
    }

    fun toggleTagForPaths(paths: Collection<String>, color: FinderTagColor): Boolean {
        if (paths.isEmpty()) return false
        val normPaths = paths.map { PathRouter.normalize(it) }
        synchronized(lock) {
            val current = _tagsByPath.value
            val allHaveTag = normPaths.all { color in current[it].orEmpty() }
            val next = LinkedHashMap<String, Set<FinderTagColor>>(current)

            for (p in normPaths) {
                val set = next[p]?.toMutableSet() ?: linkedSetOf()
                if (allHaveTag) set.remove(color) else set.add(color)
                if (set.isEmpty()) next.remove(p) else next[p] = set
            }
            _tagsByPath.value = next
            persistToDisk(next)
            return !allHaveTag
        }
    }

    fun removeTag(path: String, color: FinderTagColor) {
        val norm = PathRouter.normalize(path)
        synchronized(lock) {
            val next = LinkedHashMap(_tagsByPath.value)
            val cur = next[norm]?.toMutableSet() ?: return
            if (cur.remove(color)) {
                if (cur.isEmpty()) next.remove(norm) else next[norm] = cur
                _tagsByPath.value = next
                persistToDisk(next)
            }
        }
    }

    fun clearTagsForPaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        synchronized(lock) {
            val next = LinkedHashMap(_tagsByPath.value)
            var changed = false
            for (raw in paths) {
                if (next.remove(PathRouter.normalize(raw)) != null) changed = true
            }
            if (changed) {
                _tagsByPath.value = next
                persistToDisk(next)
            }
        }
    }

    fun getPathsWithTag(color: FinderTagColor): List<String> {
        return _tagsByPath.value.entries
            .filter { color in it.value }
            .map { it.key }
    }

    fun countByColor(): Map<FinderTagColor, Int> {
        val counts = LinkedHashMap<FinderTagColor, Int>()
        for (c in FinderTagColor.entries) counts[c] = 0
        for (tags in _tagsByPath.value.values) {
            for (t in tags) {
                counts[t] = (counts[t] ?: 0) + 1
            }
        }
        return counts
    }

    /**
     * Remaps tag entries when a file or directory is renamed or moved.
     */
    fun onPathMoved(oldPath: String, newPath: String) {
        val oldNorm = PathRouter.normalize(oldPath)
        val newNorm = PathRouter.normalize(newPath)
        if (oldNorm == newNorm) return
        val oldPrefix = "$oldNorm/"
        synchronized(lock) {
            val cur = _tagsByPath.value
            var changed = false
            val next = LinkedHashMap<String, Set<FinderTagColor>>(cur.size)
            for ((path, tags) in cur) {
                when {
                    path == oldNorm -> {
                        next[newNorm] = tags
                        changed = true
                    }
                    path.startsWith(oldPrefix) -> {
                        next[newNorm + "/" + path.removePrefix(oldPrefix)] = tags
                        changed = true
                    }
                    else -> next[path] = tags
                }
            }
            if (changed) {
                _tagsByPath.value = next
                persistToDisk(next)
            }
        }
    }

    fun onPathDeleted(deletedPath: String) {
        val norm = PathRouter.normalize(deletedPath)
        val prefix = "$norm/"
        synchronized(lock) {
            val cur = _tagsByPath.value
            var changed = false
            val next = LinkedHashMap<String, Set<FinderTagColor>>(cur.size)
            for ((path, tags) in cur) {
                if (path == norm || path.startsWith(prefix)) {
                    changed = true
                } else {
                    next[path] = tags
                }
            }
            if (changed) {
                _tagsByPath.value = next
                persistToDisk(next)
            }
        }
    }

    private fun loadFromDisk() {
        if (!storageFile.exists()) return
        runCatching {
            val parsed = SimpleJson.parseObject(storageFile.readText(Charsets.UTF_8)) ?: return
            val map = LinkedHashMap<String, Set<FinderTagColor>>(parsed.size)
            for ((path, rawList) in parsed) {
                val names = (rawList as? List<*>)?.mapNotNull { it as? String } ?: continue
                val colors = names.mapNotNull { n ->
                    runCatching { FinderTagColor.valueOf(n) }.getOrNull()
                }.toSet()
                if (colors.isNotEmpty()) {
                    map[PathRouter.normalize(path)] = colors
                }
            }
            _tagsByPath.value = map
        }
    }

    private fun persistToDisk(data: Map<String, Set<FinderTagColor>>) {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val serialized = data.mapValues { (_, colors) -> colors.map { it.name } }
            val json = SimpleJson.encode(serialized)
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(json, Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
