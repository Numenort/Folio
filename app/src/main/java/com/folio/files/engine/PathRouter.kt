package com.folio.files.engine

import com.folio.files.model.BreadcrumbSegment
import com.folio.files.model.StorageVolumeInfo

/**
 * Pure, deterministic path routing & scope guard.
 * Strictly scopes navigation to Internal Storage, removable SD Cards, and their
 * /Android/data and /Android/obb subtrees (never exposing Android system root '/').
 */
object PathRouter {

    const val DEFAULT_PRIMARY_ROOT = "/storage/emulated/0"

    fun normalize(rawPath: String): String {
        if (rawPath.isBlank()) return DEFAULT_PRIMARY_ROOT
        val trimmed = rawPath.trim().replace('\\', '/')
        val parts = ArrayDeque<String>()
        for (segment in trimmed.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return if (parts.isEmpty()) "/" else "/" + parts.joinToString("/")
    }

    fun resolveChild(parentPath: String, childName: String): String {
        val base = normalize(parentPath).trimEnd('/')
        val cleanChild = childName.trim('/')
        return "$base/$cleanChild"
    }

    fun parentOf(path: String, allowedRoots: List<String>): String? {
        val normalized = normalize(path)
        val matchedRoot = findVolumeRoot(normalized, allowedRoots) ?: return null
        if (normalized == matchedRoot) return null
        val lastSlash = normalized.lastIndexOf('/')
        if (lastSlash <= 0) return null
        val parent = normalized.substring(0, lastSlash)
        return if (parent.length < matchedRoot.length) matchedRoot else parent
    }

    fun findVolumeRoot(path: String, allowedRoots: List<String>): String? {
        val normalized = normalize(path)
        return allowedRoots
            .map { normalize(it) }
            .sortedByDescending { it.length }
            .firstOrNull { root ->
                normalized == root || normalized.startsWith("$root/")
            }
    }

    fun isWithinAllowedScope(path: String, allowedRoots: List<String>): Boolean {
        return findVolumeRoot(path, allowedRoots) != null
    }

    /**
     * Returns true if path is /Android/data, /Android/obb, or any descendant inside them
     * on either internal storage or an SD card volume.
     */
    fun isRestrictedAndroidPath(path: String, allowedRoots: List<String>): Boolean {
        val normalized = normalize(path)
        val root = findVolumeRoot(normalized, allowedRoots) ?: return false
        val dataRoot = "$root/Android/data"
        val obbRoot = "$root/Android/obb"
        return normalized == dataRoot ||
            normalized.startsWith("$dataRoot/") ||
            normalized == obbRoot ||
            normalized.startsWith("$obbRoot/")
    }

    fun isAndroidDataOrObbRoot(path: String, allowedRoots: List<String>): Boolean {
        val normalized = normalize(path)
        val root = findVolumeRoot(normalized, allowedRoots) ?: return false
        return normalized == "$root/Android/data" || normalized == "$root/Android/obb"
    }

    fun isAndroidRoot(path: String, allowedRoots: List<String>): Boolean {
        val normalized = normalize(path)
        val root = findVolumeRoot(normalized, allowedRoots) ?: return false
        return normalized == "$root/Android"
    }

    /**
     * If path is `<root>/Android/data/<pkg>...` or `<root>/Android/obb/<pkg>...`, returns `<pkg>`.
     */
    fun extractAppPackageName(path: String, allowedRoots: List<String>): String? {
        val normalized = normalize(path)
        val root = findVolumeRoot(normalized, allowedRoots) ?: return null
        val prefixes = listOf("$root/Android/data/", "$root/Android/obb/")
        for (prefix in prefixes) {
            if (normalized.startsWith(prefix)) {
                val remainder = normalized.removePrefix(prefix)
                val pkg = remainder.substringBefore('/')
                if (pkg.isNotBlank()) return pkg
            }
        }
        return null
    }

    /**
     * Returns the SAF document ID for a path under primary or external volume, e.g.:
     * `/storage/emulated/0/Android/data/com.tencent.mm` -> `primary:Android/data/com.tencent.mm`
     * `/storage/ABCD-1234/Photos` -> `ABCD-1234:Photos`
     */
    fun toExternalStorageDocumentId(path: String, primaryRoot: String = DEFAULT_PRIMARY_ROOT): String? {
        val normalized = normalize(path)
        val normalizedPrimary = normalize(primaryRoot)
        if (normalized == normalizedPrimary) return "primary:"
        if (normalized.startsWith("$normalizedPrimary/")) {
            val rel = normalized.removePrefix("$normalizedPrimary/")
            return "primary:$rel"
        }
        if (normalized.startsWith("/storage/")) {
            val rest = normalized.removePrefix("/storage/")
            val volumeId = rest.substringBefore('/')
            if (volumeId.isBlank() || volumeId == "emulated" || volumeId == "self") return null
            val rel = rest.substringAfter('/', missingDelimiterValue = "")
            return "$volumeId:$rel"
        }
        return null
    }

    fun fromExternalStorageDocumentId(
        docId: String,
        primaryRoot: String = DEFAULT_PRIMARY_ROOT
    ): String? {
        val colonIdx = docId.indexOf(':')
        if (colonIdx <= 0) return null
        val volumeId = docId.substring(0, colonIdx)
        val rel = docId.substring(colonIdx + 1).trim('/')
        val root = if (volumeId.equals("primary", ignoreCase = true)) {
            normalize(primaryRoot)
        } else {
            "/storage/$volumeId"
        }
        return if (rel.isEmpty()) root else "$root/$rel"
    }

    fun buildBreadcrumbs(path: String, volumes: List<StorageVolumeInfo>): List<BreadcrumbSegment> {
        val normalized = normalize(path)
        val matchedVolume = volumes
            .sortedByDescending { it.rootPath.length }
            .firstOrNull { vol ->
                val r = normalize(vol.rootPath)
                normalized == r || normalized.startsWith("$r/")
            }
        if (matchedVolume == null) {
            return listOf(BreadcrumbSegment(label = displayNameOf(normalized), path = normalized))
        }
        val rootNorm = normalize(matchedVolume.rootPath)
        val segments = ArrayList<BreadcrumbSegment>()
        segments.add(BreadcrumbSegment(label = matchedVolume.name, path = rootNorm))
        if (normalized == rootNorm) return segments

        val relative = normalized.removePrefix("$rootNorm/")
        var runningPath = rootNorm
        for (part in relative.split('/')) {
            if (part.isEmpty()) continue
            runningPath = "$runningPath/$part"
            segments.add(BreadcrumbSegment(label = part, path = runningPath))
        }
        return segments
    }

    fun displayNameOf(path: String, volumes: List<StorageVolumeInfo> = emptyList()): String {
        val normalized = normalize(path)
        volumes.firstOrNull { normalize(it.rootPath) == normalized }?.let { return it.name }
        val name = normalized.substringAfterLast('/')
        return name.ifBlank { normalized }
    }

    fun extensionOf(name: String, isDirectory: Boolean): String {
        if (isDirectory) return ""
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.lastIndex) return ""
        return name.substring(dot + 1).lowercase()
    }

    fun generateNonConflictingName(existingNames: Set<String>, desiredName: String, isDirectory: Boolean): String {
        if (desiredName !in existingNames) return desiredName
        val dot = if (isDirectory) -1 else desiredName.lastIndexOf('.')
        val stem = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        var counter = 1
        while (true) {
            val candidate = "$stem ($counter)$ext"
            if (candidate !in existingNames) return candidate
            counter++
        }
    }
}
