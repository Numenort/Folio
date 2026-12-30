package com.folio.files.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.folio.files.FolioApplication
import com.folio.files.engine.UnifiedFileEngine
import com.folio.files.model.FileNode
import com.folio.files.model.TransferOpType
import com.folio.files.model.TransferTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Coordinates background copy / move / delete batches with throttled UI updates
 * so large file operations never freeze scrolling or drop frames.
 */
class FileTransferManager(
    private val context: Context,
    private val engine: UnifiedFileEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeTask = MutableStateFlow<TransferTask?>(null)
    val activeTask: StateFlow<TransferTask?> = _activeTask.asStateFlow()

    @Volatile
    private var currentJob: Job? = null

    fun executeTransfer(
        type: TransferOpType,
        items: List<FileNode>,
        destinationDir: String = "",
        onComplete: (succeeded: Int, failed: Int, errorMessage: String?) -> Unit
    ) {
        if (items.isEmpty()) return
        currentJob?.cancel()

        val taskId = UUID.randomUUID().toString()
        val totalBytes = items.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }
        _activeTask.value = TransferTask(
            id = taskId,
            type = type,
            currentItemName = items.first().name,
            completedItems = 0,
            totalItems = items.size,
            bytesProcessed = 0L,
            totalBytes = totalBytes,
            destinationPath = destinationDir
        )

        // Start foreground service for large transfers so OS doesn't kill the copy
        if (totalBytes > 20L * 1024L * 1024L || items.size > 15) {
            runCatching {
                val svcIntent = Intent(context, FileTransferService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svcIntent)
                } else {
                    context.startService(svcIntent)
                }
            }
        }

        currentJob = scope.launch {
            var succeeded = 0
            var failed = 0
            var lastError: String? = null
            var bytesDone = 0L
            var lastUiEmitMs = 0L

            try {
                for ((index, item) in items.withIndex()) {
                    _activeTask.value = _activeTask.value?.copy(
                        currentItemName = item.name,
                        completedItems = index
                    )

                    val progressCb: (Long, String) -> Unit = { delta, currentName ->
                        bytesDone += delta
                        val now = System.currentTimeMillis()
                        if (now - lastUiEmitMs >= 100L) {
                            lastUiEmitMs = now
                            _activeTask.value = _activeTask.value?.copy(
                                currentItemName = currentName,
                                bytesProcessed = bytesDone
                            )
                        }
                    }

                    val res = when (type) {
                        TransferOpType.COPY -> engine.copy(item.path, destinationDir, null, progressCb)
                        TransferOpType.MOVE -> engine.move(item.path, destinationDir, null, progressCb)
                        TransferOpType.DELETE -> engine.delete(item.path)
                    }
                    if (res.isSuccess) {
                        succeeded++
                    } else {
                        failed++
                        lastError = res.exceptionOrNull()?.message
                    }
                    _activeTask.value = _activeTask.value?.copy(
                        completedItems = index + 1,
                        bytesProcessed = bytesDone
                    )
                }
                _activeTask.value = null
                stopForegroundHelper()
                onComplete(succeeded, failed, lastError)
            } catch (_: CancellationException) {
                _activeTask.value = null
                stopForegroundHelper()
                onComplete(succeeded, failed, "已取消操作")
            } catch (e: Exception) {
                _activeTask.value = null
                stopForegroundHelper()
                onComplete(succeeded, failed + 1, e.message ?: "操作失败")
            }
        }
    }

    fun cancelActiveTask() {
        currentJob?.cancel()
        currentJob = null
        _activeTask.value = null
        stopForegroundHelper()
    }

    private fun stopForegroundHelper() {
        runCatching { context.stopService(Intent(context, FileTransferService::class.java)) }
    }
}

class FileTransferService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = (application as? FolioApplication)?.transferManager
        val initial = manager?.activeTask?.value
        if (initial == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification(initial))

        collectJob?.cancel()
        collectJob = scope.launch {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.activeTask.collect { task ->
                if (task == null) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    nm.notify(NOTIFICATION_ID, buildNotification(task))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        collectJob?.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "文件传输进度",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(task: TransferTask) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(
                when (task.type) {
                    TransferOpType.COPY -> "正在复制 (${task.completedItems}/${task.totalItems})"
                    TransferOpType.MOVE -> "正在移动 (${task.completedItems}/${task.totalItems})"
                    TransferOpType.DELETE -> "正在删除 (${task.completedItems}/${task.totalItems})"
                }
            )
            .setContentText(task.currentItemName)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, (task.progress * 100).toInt(), task.totalBytes == 0L && task.totalItems <= 1)
            .build()

    companion object {
        private const val CHANNEL_ID = "folio_file_transfer"
        private const val NOTIFICATION_ID = 7001
    }
}
