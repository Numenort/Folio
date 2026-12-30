package com.folio.files.lan

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.folio.files.FolioApplication
import com.folio.files.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets

/**
 * Application-scoped controller that owns the embedded [LanWebServer], loads the bundled
 * cross-platform HTML5 Web UI from assets, and coordinates the foreground [LanTransferService].
 */
class LanTransferController(
    private val context: Context,
    private val allowedRootsProvider: () -> List<String>
) {
    private val cachedHtml: ByteArray by lazy {
        runCatching {
            context.assets.open("lan_web/index.html").use { it.readBytes() }
        }.getOrElse {
            "<html><body><h1>Folio LAN Transfer</h1><p>UI asset missing</p></body></html>"
                .toByteArray(StandardCharsets.UTF_8)
        }
    }

    private val _changedDirs = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val changedDirs: SharedFlow<String> = _changedDirs.asSharedFlow()

    val server: LanWebServer = LanWebServer(
        deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        webHtmlProvider = { cachedHtml },
        allowedTrashRootsProvider = allowedRootsProvider,
        onFilesChanged = { dirPath -> _changedDirs.tryEmit(dirPath) }
    )

    val state: StateFlow<LanServerState> = server.state

    fun startServer(
        sharedRootPath: String,
        sharedRootLabel: String,
        pinEnabled: Boolean = state.value.pinEnabled,
        readOnly: Boolean = state.value.readOnly
    ): Result<LanServerState> {
        val result = server.start(
            sharedRootPath = sharedRootPath,
            sharedRootLabel = sharedRootLabel,
            pinEnabled = pinEnabled,
            readOnly = readOnly
        )
        if (result.isSuccess) {
            runCatching {
                val intent = Intent(context, LanTransferService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
        return result
    }

    fun stopServer() {
        server.stop()
        runCatching { context.stopService(Intent(context, LanTransferService::class.java)) }
    }

    fun refreshAddresses() = server.refreshAddresses()

    fun setPinEnabled(enabled: Boolean) = server.updateSettings(pinEnabled = enabled)

    fun setReadOnly(readOnly: Boolean) = server.updateSettings(readOnly = readOnly)

    fun switchSharedRoot(path: String, label: String) = server.updateSettings(
        sharedRootPath = path,
        sharedRootLabel = label
    )

    fun regeneratePin(): String = server.regeneratePin()

    fun setClipboardText(text: String) = server.setClipboardText(text)
}

/**
 * Foreground service keeping the LAN HTTP server & Wi-Fi high-performance lock alive while
 * transferring large files between Android and Mac / Windows even when screen locks.
 */
class LanTransferService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = (application as? FolioApplication)?.lanTransferController
        if (intent?.action == ACTION_STOP) {
            controller?.stopServer()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val current = controller?.state?.value
        if (current == null || !current.isRunning) {
            stopSelf()
            return START_NOT_STICKY
        }

        acquireWifiLock()
        startForeground(NOTIFICATION_ID, buildNotification(current))

        collectJob?.cancel()
        collectJob = scope.launch {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            controller.state.collect { st ->
                if (!st.isRunning) {
                    releaseWifiLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    nm.notify(NOTIFICATION_ID, buildNotification(st))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        collectJob?.cancel()
        releaseWifiLock()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "Folio:LanTransferWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseWifiLock() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "局域网快传服务",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: LanServerState) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("Folio 局域网快传运行中")
            .setContentText(
                buildString {
                    append(state.urls.firstOrNull() ?: "等待 Wi-Fi 连接")
                    if (state.pinEnabled) append(" · PIN ${state.pinCode}")
                }
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .addAction(
                0,
                "停止服务",
                PendingIntent.getService(
                    this,
                    1,
                    Intent(this, LanTransferService::class.java).apply { action = ACTION_STOP },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()

    companion object {
        private const val CHANNEL_ID = "folio_lan_transfer"
        private const val NOTIFICATION_ID = 7002
        const val ACTION_STOP = "com.folio.files.lan.ACTION_STOP"
    }
}
