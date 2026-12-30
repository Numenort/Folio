package com.folio.files.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.folio.files.engine.UnifiedFileEngine
import com.folio.files.model.FileNode
import com.folio.files.model.StorageBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ExternalFileOpener {

    fun guessMimeType(node: FileNode): String {
        if (node.extension.isEmpty()) return "*/*"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(node.extension.lowercase()) ?: "*/*"
    }

    suspend fun openFileExternally(
        context: Context,
        engine: UnifiedFileEngine,
        node: FileNode
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = resolveShareableUri(context, engine, node)
            val mime = guessMimeType(node)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "打开方式").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    suspend fun shareFiles(
        context: Context,
        engine: UnifiedFileEngine,
        nodes: List<FileNode>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val filesOnly = nodes.filterNot { it.isDirectory }
            require(filesOnly.isNotEmpty()) { "请选择至少一个文件进行分享" }
            val uris = ArrayList<Uri>(filesOnly.size)
            for (node in filesOnly) {
                uris.add(resolveShareableUri(context, engine, node))
            }
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = guessMimeType(filesOnly.first())
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }.apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "分享文件").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    fun shareLocalFile(
        context: Context,
        file: File,
        mimeType: String = "image/*"
    ): Result<Unit> = runCatching {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "分享无隐私照片").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    suspend fun materializeToTempFile(
        context: Context,
        engine: UnifiedFileEngine,
        node: FileNode
    ): File = withContext(Dispatchers.IO) {
        if (node.backend == StorageBackend.LOCAL_POSIX || node.backend == StorageBackend.SD_CARD) {
            val direct = File(node.path)
            if (direct.canRead()) return@withContext direct
        }
        val cacheDir = File(context.cacheDir, "folio_preview").apply { mkdirs() }
        pruneOldCache(cacheDir)
        val safeName = "${node.path.hashCode().toUInt()}_${node.name}"
        val target = File(cacheDir, safeName)
        if (!target.exists() || target.length() != node.size) {
            engine.openInputStream(node.path).getOrThrow().use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, bufferSize = 128 * 1024)
                }
            }
        }
        target
    }

    private suspend fun resolveShareableUri(
        context: Context,
        engine: UnifiedFileEngine,
        node: FileNode
    ): Uri {
        val authority = "${context.packageName}.fileprovider"
        val direct = File(node.path)
        val fileToShare = if (
            (node.backend == StorageBackend.LOCAL_POSIX) &&
            direct.canRead() &&
            runCatching { FileProvider.getUriForFile(context, authority, direct) }.isSuccess
        ) {
            direct
        } else {
            materializeToTempFile(context, engine, node)
        }
        return FileProvider.getUriForFile(context, authority, fileToShare)
    }

    private fun pruneOldCache(dir: File) {
        val cutoff = System.currentTimeMillis() - 12L * 60L * 60L * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) file.delete()
        }
    }
}
