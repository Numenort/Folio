package com.folio.files.lan

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.util.LruCache
import android.util.Size
import androidx.core.app.NotificationCompat
import androidx.exifinterface.media.ExifInterface
import com.folio.files.FolioApplication
import com.folio.files.MainActivity
import com.folio.files.engine.ShizukuController
import com.folio.files.model.ShizukuStatus
import com.folio.files.util.PhotoExifHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.Semaphore

/**
 * Application-scoped controller that owns the embedded [LanWebServer], loads the bundled
 * cross-platform HTML5 Web UI from assets, and coordinates the foreground [LanTransferService].
 */
class LanTransferController(
    private val context: Context,
    private val shizukuController: ShizukuController,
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

    private val thumbCache = object : LruCache<String, ByteArray>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size.coerceAtLeast(1)
    }
    private val thumbDecodeSemaphore = Semaphore(3)

    val screenMirror = LanScreenMirrorEngine()

    val remoteControl = LanRemoteControlEngine(
        context = context.applicationContext,
        shizukuServiceProvider = { shizukuController.getService() },
        displayDimensionsProvider = { screenMirror.getDisplayDimensions() }
    )

    val server: LanWebServer = LanWebServer(
        deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        webHtmlProvider = { cachedHtml },
        allowedTrashRootsProvider = allowedRootsProvider,
        onFilesChanged = { dirPath -> _changedDirs.tryEmit(dirPath) },
        thumbnailProvider = ::generateMediaThumbnail,
        mediaInfoProvider = ::extractMediaInfo,
        screenMirror = screenMirror,
        remoteControl = remoteControl,
        onRequestRemoteControlAuth = ::requestRemoteControlAuthOnDevice,
        onAutoIdleStopped = {
            stopScreenMirror()
            thumbCache.evictAll()
            runCatching { context.stopService(Intent(context, LanTransferService::class.java)) }
        }
    )

    private fun extractMediaInfo(file: File): Map<String, Any?>? {
        val ext = file.name.substringAfterLast('.', "").lowercase()
        val info = LinkedHashMap<String, Any?>()
        if (ext in IMAGE_THUMB_EXTS || ext == "dng" || ext == "avif" || ext == "svg") {
            val exif = runCatching { runBlocking { PhotoExifHelper.readExif(file).getOrNull() } }.getOrNull()
            if (exif != null) {
                info["kind"] = "image"
                exif.dimensions?.let { info["dimensions"] = it }
                exif.cameraModel?.let { info["camera"] = it }
                exif.lensModel?.let { info["lens"] = it }
                exif.exposureSummary?.let { info["exposure"] = it }
                exif.dateTimeOriginal?.let { info["takenAt"] = it }
                info["hasGps"] = exif.hasGps
                exif.gpsFormatted?.let { info["gps"] = it }
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    info["kind"] = "image"
                    info["dimensions"] = "${opts.outWidth} × ${opts.outHeight}"
                }
            }
            return info.ifEmpty { null }
        }

        if (ext in VIDEO_THUMB_EXTS || ext in AUDIO_INFO_EXTS) {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(file.absolutePath)
                val isVideo = ext in VIDEO_THUMB_EXTS
                info["kind"] = if (isVideo) "video" else "audio"
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (durMs != null && durMs > 0L) info["durationMs"] = durMs
                val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                if (bitrate != null && bitrate > 0L) info["bitrateBps"] = bitrate
                if (isVideo) {
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                    val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (w != null && h != null && w > 0 && h > 0) {
                        val (dw, dh) = if (rot == 90 || rot == 270) h to w else w to h
                        info["dimensions"] = "$dw × $dh"
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
                        if (frames != null && durMs != null && durMs > 0L) {
                            val fps = (frames * 1000.0) / durMs.toDouble()
                            if (fps in 1.0..240.0) info["fps"] = String.format(java.util.Locale.US, "%.1f fps", fps)
                        }
                    }
                }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { info["title"] = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { info["artist"] = it }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { info["album"] = it }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                        ?.let { info["sampleRateHz"] = it }
                }
                info.ifEmpty { null }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
        return null
    }

    private fun generateMediaThumbnail(file: File, maxDim: Int): ByteArray? {
        val ext = file.name.substringAfterLast('.', "").lowercase()
        val isImage = ext in IMAGE_THUMB_EXTS
        val isVideo = ext in VIDEO_THUMB_EXTS
        if (!isImage && !isVideo) return null
        val cacheKey = "${file.absolutePath}|${file.lastModified()}|$maxDim"
        thumbCache.get(cacheKey)?.let { return it }

        thumbDecodeSemaphore.acquire()
        return try {
            thumbCache.get(cacheKey)?.let { return it }
            val rawBitmap: Bitmap? = if (isImage) {
                decodeSampledImage(file, maxDim)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { ThumbnailUtils.createVideoThumbnail(file, Size(maxDim, maxDim), null) }.getOrNull()
            } else {
                null
            }
            if (rawBitmap == null) return null
            val out = ByteArrayOutputStream(12 * 1024)
            try {
                rawBitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            } finally {
                rawBitmap.recycle()
            }
            val bytes = out.toByteArray()
            if (bytes.isNotEmpty()) {
                thumbCache.put(cacheKey, bytes)
            }
            bytes
        } catch (_: Throwable) {
            null
        } finally {
            thumbDecodeSemaphore.release()
        }
    }

    private fun decodeSampledImage(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        while ((w / sample) > maxDim * 2 || (h / sample) > maxDim * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        val rotation = readExifRotation(file)
        val maxSide = maxOf(decoded.width, decoded.height)
        val scale = if (maxSide > maxDim) maxDim.toFloat() / maxSide.toFloat() else 1f
        if (rotation == 0 && scale >= 0.99f) return decoded

        val matrix = Matrix().apply {
            if (scale < 0.99f) postScale(scale, scale)
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (transformed !== decoded) decoded.recycle()
        return transformed
    }

    private fun readExifRotation(file: File): Int {
        return runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
    }

    companion object {
        private val IMAGE_THUMB_EXTS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif")
        private val VIDEO_THUMB_EXTS = setOf("mp4", "mkv", "mov", "webm", "m4v", "3gp", "avi")
        private val AUDIO_INFO_EXTS = setOf("mp3", "flac", "wav", "aac", "m4a", "ogg", "opus", "wma")
    }

    val state: StateFlow<LanServerState> = server.state
    val screenMirrorStats: StateFlow<ScreenMirrorStats> = screenMirror.stats
    val remoteControlEnabled: StateFlow<Boolean> = remoteControl.enabledFlow

    fun setRemoteControlEnabled(enabled: Boolean) {
        remoteControl.enabled = enabled
    }

    fun getRemoteControlBackend(): RemoteControlBackend = remoteControl.activeBackend()

    fun openRemoteAccessibilitySettings(): Boolean = remoteControl.openAccessibilitySettings()

    fun openAppDetailsSettings(): Boolean = remoteControl.openAppDetailsSettings()

    /**
     * Triggered remotely from a connected tablet/PC when the user taps "操控：待授权":
     * - If Shizuku is alive and awaiting permission, immediately pops the native 1-tap Shizuku dialog.
     * - Otherwise launches Accessibility settings deep-link directly AND posts a heads-up notification
     *   so even when Folio is backgrounded on Android 10–15, 1 tap jumps straight to authorization!
     */
    fun requestRemoteControlAuthOnDevice(): Pair<Boolean, String> {
        shizukuController.refreshStateAndBind()
        val backend = remoteControl.activeBackend()
        if (backend != RemoteControlBackend.NONE) {
            return true to "被控设备已就绪（${backend.label}）"
        }
        val shizukuStatus = shizukuController.status.value
        if (shizukuStatus == ShizukuStatus.PERMISSION_REQUIRED) {
            shizukuController.requestPermission()
            postRemoteAuthNotification(preferShizuku = true)
            return true to "已在被控设备弹出 Shizuku 一键授权框，请在被控端点击「允许」"
        }
        val opened = remoteControl.openAccessibilitySettings()
        postRemoteAuthNotification(preferShizuku = false)
        return if (opened) {
            true to "已在被控设备拉起无障碍授权页（若在后台请点击顶部通知一键直达）"
        } else {
            true to "已在被控设备推送授权通知，请点击通知一键开启远程操控"
        }
    }

    private fun postRemoteAuthNotification(preferShizuku: Boolean) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "folio_remote_auth"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    channelId,
                    "远程操控授权快捷提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "远程设备请求操控本机时一键直达授权界面"
                }
                nm.createNotificationChannel(ch)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val primaryIntent = if (preferShizuku) {
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            } else {
                remoteControl.buildAccessibilitySettingsIntent(context)
            }
            val primaryPi = PendingIntent.getActivity(context, 4101, primaryIntent, flags)
            val appInfoPi = PendingIntent.getActivity(
                context,
                4102,
                remoteControl.buildAppDetailsSettingsIntent(context),
                flags
            )
            val notif = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("远程设备请求操控本机")
                .setContentText(
                    if (preferShizuku) "点击一键授权 Shizuku 毫秒级远程触控"
                    else "点击一键直达「Folio 局域网远程操控」无障碍开关"
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(primaryPi)
                .addAction(0, "无障碍授权", primaryPi)
                .addAction(0, "解锁受限设置", appInfoPi)
                .build()
            nm.notify(4109, notif)
        }
    }

    fun startScreenMirror(resultCode: Int, data: Intent) {
        ScreenCaptureService.startProjection(context, resultCode, data)
    }

    fun stopScreenMirror() {
        screenMirror.stop()
        ScreenCaptureService.stopProjection(context)
    }

    fun updateScreenMirrorConfig(
        resolutionId: String? = null,
        fps: Int? = null,
        quality: Int? = null,
        bitrateMbps: Int? = null,
        codecId: String? = null
    ) {
        screenMirror.updateConfig(resolutionId, fps, quality, bitrateMbps, codecId)
    }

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
        stopScreenMirror()
        server.stop()
        thumbCache.evictAll()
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

    fun regenerateQrToken(): String = server.regenerateQrToken()

    fun setWebDavEnabled(enabled: Boolean) = server.updateSettings(webDavEnabled = enabled)

    fun setIdleTimeoutMinutes(minutes: Int) = server.updateSettings(idleTimeoutMinutes = minutes)

    fun kickClient(clientId: String): Boolean = server.kickClient(clientId)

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
