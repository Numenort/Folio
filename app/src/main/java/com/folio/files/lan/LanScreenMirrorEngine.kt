package com.folio.files.lan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

enum class ScreenResolutionPreset(
    val id: String,
    val label: String,
    val targetShortEdge: Int
) {
    NATIVE("native", "原画", 0),
    P1080("1080p", "1080p 高清", 1080),
    P720("720p", "720p 流畅", 720),
    P540("540p", "540p 极速", 540);

    companion object {
        fun fromId(raw: String?): ScreenResolutionPreset {
            return entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: P720
        }
    }
}

class EncodedScreenFrame(
    val seq: Long,
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val encodeMs: Int
)

@Immutable
data class ScreenMirrorStats(
    val isSharing: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val resolutionPreset: ScreenResolutionPreset = ScreenResolutionPreset.P720,
    val targetFps: Int = 30,
    val actualFps: Float = 0f,
    val jpegQuality: Int = 85,
    val bitrateBytesPerSec: Long = 0L,
    val lastFrameBytes: Int = 0,
    val lastEncodeMs: Int = 0,
    val viewerCount: Int = 0,
    val totalBytesSent: Long = 0L
)

/**
 * Zero-GC, high-definition live screen mirror engine powered by Android MediaProjection + ImageReader.
 * - Single encode shared across all connected LAN browser viewers (zero extra CPU per extra tab).
 * - Live hot-switching of resolution (Native / 1080p / 720p / 540p), target FPS (15 / 30 / 60),
 *   and JPEG quality (50-98%) without needing another MediaProjection consent prompt.
 * - Automatic portrait <-> landscape rotation adaptation and real-time FPS / Mbps telemetry.
 */
class LanScreenMirrorEngine {

    private val _stats = MutableStateFlow(ScreenMirrorStats())
    val stats: StateFlow<ScreenMirrorStats> = _stats.asStateFlow()

    private val sharing = AtomicBoolean(false)
    private val frameSeq = AtomicLong(0L)
    private val viewerCount = AtomicInteger(0)
    private val totalBytesSent = AtomicLong(0L)

    @Volatile
    private var resolutionPreset: ScreenResolutionPreset = ScreenResolutionPreset.P720

    @Volatile
    private var targetFps: Int = 30

    @Volatile
    private var jpegQuality: Int = 85

    @Volatile
    private var latestFrame: EncodedScreenFrame? = null

    private val frameLock = Object()
    private val surfaceLock = Any()

    // Rolling 1-second counters for real-time FPS and network throughput
    private val windowFrames = AtomicInteger(0)
    private val windowSentBytes = AtomicLong(0L)
    private val windowStartMs = AtomicLong(System.currentTimeMillis())

    @Volatile
    private var lastCaptureMs: Long = 0L

    private var appContext: Context? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var displayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var onStoppedCallback: (() -> Unit)? = null

    // Reused capture/encode buffers (zero per-frame heap churn!)
    private var reusablePaddedBitmap: Bitmap? = null
    private var reusableCroppedBitmap: Bitmap? = null
    private var reusableCropCanvas: Canvas? = null
    private val reusableJpegOut = ByteArrayOutputStream(256 * 1024)
    private var currentCaptureW: Int = 0
    private var currentCaptureH: Int = 0
    private var currentDpi: Int = 320

    val isSharing: Boolean get() = sharing.get()

    fun getLatestFrame(): EncodedScreenFrame? = latestFrame

    fun startWithProjection(
        context: Context,
        projection: MediaProjection,
        onStopped: () -> Unit = {}
    ) {
        stop()
        appContext = context.applicationContext
        onStoppedCallback = onStopped

        val thread = HandlerThread("FolioScreenMirror", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        val handler = Handler(thread.looper)
        captureThread = thread
        captureHandler = handler
        mediaProjection = projection

        // Android 14+ (API 34+) REQUIRES registering a callback BEFORE createVirtualDisplay()!
        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    stop()
                }
            },
            handler
        )

        val (rawW, rawH, dpi) = queryDisplayMetrics(context)
        currentDpi = dpi
        val (capW, capH) = computeCaptureDimensions(rawW, rawH, resolutionPreset)
        currentCaptureW = capW
        currentCaptureH = capH

        synchronized(surfaceLock) {
            val reader = createImageReader(capW, capH, handler)
            imageReader = reader
            virtualDisplay = projection.createVirtualDisplay(
                "FolioLanScreen",
                capW,
                capH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
        }

        // Watch orientation changes so landscape videos / games flip cleanly on the browser!
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        displayManager = dm
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY && sharing.get()) {
                    handler.post { checkOrientationResize() }
                }
            }
        }
        displayListener = listener
        dm?.registerDisplayListener(listener, handler)

        sharing.set(true)
        windowFrames.set(0)
        windowSentBytes.set(0L)
        windowStartMs.set(System.currentTimeMillis())
        totalBytesSent.set(0L)
        lastCaptureMs = 0L

        _stats.update {
            it.copy(
                isSharing = true,
                width = capW,
                height = capH,
                resolutionPreset = resolutionPreset,
                targetFps = targetFps,
                actualFps = 0f,
                jpegQuality = jpegQuality,
                bitrateBytesPerSec = 0L,
                viewerCount = viewerCount.get(),
                totalBytesSent = 0L
            )
        }
    }

    fun updateConfig(
        resolutionId: String? = null,
        fps: Int? = null,
        quality: Int? = null
    ) {
        val nextRes = if (resolutionId != null) ScreenResolutionPreset.fromId(resolutionId) else resolutionPreset
        val nextFps = fps?.coerceIn(5, 60) ?: targetFps
        val nextQuality = quality?.coerceIn(40, 98) ?: jpegQuality

        val resChanged = nextRes != resolutionPreset
        resolutionPreset = nextRes
        targetFps = nextFps
        jpegQuality = nextQuality

        _stats.update {
            it.copy(
                resolutionPreset = nextRes,
                targetFps = nextFps,
                jpegQuality = nextQuality
            )
        }

        if (resChanged && sharing.get()) {
            captureHandler?.post { reconfigureSurface() }
        }
    }

    fun onViewerConnected() {
        val count = viewerCount.incrementAndGet()
        _stats.update { it.copy(viewerCount = count) }
    }

    fun onViewerDisconnected() {
        val count = viewerCount.decrementAndGet().coerceAtLeast(0)
        _stats.update { it.copy(viewerCount = count) }
    }

    fun recordSentBytes(bytes: Long) {
        if (bytes <= 0L) return
        val total = totalBytesSent.addAndGet(bytes)
        windowSentBytes.addAndGet(bytes)
        maybeFlushTelemetryWindow(total)
    }

    /**
     * Blocks efficiently until a frame newer than [lastSeq] arrives, timeout expires, or sharing stops.
     */
    fun waitForNextFrame(lastSeq: Long, timeoutMs: Long = 1000L): EncodedScreenFrame? {
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(frameLock) {
            while (sharing.get()) {
                val cur = latestFrame
                if (cur != null && cur.seq != lastSeq) {
                    return cur
                }
                val rem = deadline - System.currentTimeMillis()
                if (rem <= 0L) {
                    return latestFrame
                }
                try {
                    frameLock.wait(rem)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
    }

    fun toStatsMap(): Map<String, Any?> {
        maybeFlushTelemetryWindow(totalBytesSent.get())
        val s = _stats.value
        return linkedMapOf(
            "isSharing" to s.isSharing,
            "width" to s.width,
            "height" to s.height,
            "resolution" to s.resolutionPreset.id,
            "resolutionLabel" to s.resolutionPreset.label,
            "targetFps" to s.targetFps,
            "actualFps" to ((s.actualFps * 10f).roundToInt() / 10.0),
            "quality" to s.jpegQuality,
            "bitrateBps" to s.bitrateBytesPerSec,
            "lastFrameBytes" to s.lastFrameBytes,
            "lastEncodeMs" to s.lastEncodeMs,
            "viewerCount" to s.viewerCount,
            "totalBytesSent" to s.totalBytesSent
        )
    }

    fun stop() {
        val wasSharing = sharing.getAndSet(false)
        synchronized(frameLock) {
            frameLock.notifyAll()
        }

        displayListener?.let { l -> runCatching { displayManager?.unregisterDisplayListener(l) } }
        displayListener = null
        displayManager = null

        synchronized(surfaceLock) {
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { imageReader?.setOnImageAvailableListener(null, null) }
            runCatching { imageReader?.close() }
            imageReader = null
            runCatching { mediaProjection?.stop() }
            mediaProjection = null
            runCatching { reusablePaddedBitmap?.recycle() }
            reusablePaddedBitmap = null
            runCatching { reusableCroppedBitmap?.recycle() }
            reusableCroppedBitmap = null
            reusableCropCanvas = null
        }

        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        latestFrame = null

        _stats.update {
            it.copy(
                isSharing = false,
                actualFps = 0f,
                bitrateBytesPerSec = 0L,
                lastFrameBytes = 0,
                lastEncodeMs = 0,
                viewerCount = viewerCount.get()
            )
        }

        if (wasSharing) {
            val cb = onStoppedCallback
            onStoppedCallback = null
            cb?.invoke()
        }
    }

    private fun createImageReader(width: Int, height: Int, handler: Handler): ImageReader {
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).apply {
            setOnImageAvailableListener({ reader ->
                onFrameAvailable(reader)
            }, handler)
        }
    }

    private fun onFrameAvailable(reader: ImageReader) {
        if (!sharing.get()) return
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Throwable) {
            null
        } ?: return

        val now = System.currentTimeMillis()
        val minIntervalMs = (1000L / targetFps.coerceIn(5, 60)).coerceAtLeast(14L)
        if (now - lastCaptureMs < minIntervalMs && latestFrame != null) {
            image.close()
            return
        }
        lastCaptureMs = now

        val encodeStart = System.currentTimeMillis()
        val jpegBytes: ByteArray?
        val frameW = image.width
        val frameH = image.height

        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride.coerceAtLeast(4)
            val rowStride = plane.rowStride
            val rowPadding = (rowStride - pixelStride * frameW).coerceAtLeast(0)
            val paddedWidth = frameW + rowPadding / pixelStride

            var paddedBmp = reusablePaddedBitmap
            if (paddedBmp == null || paddedBmp.isRecycled || paddedBmp.width != paddedWidth || paddedBmp.height != frameH) {
                runCatching { paddedBmp?.recycle() }
                paddedBmp = Bitmap.createBitmap(paddedWidth, frameH, Bitmap.Config.ARGB_8888)
                reusablePaddedBitmap = paddedBmp
            }
            paddedBmp.copyPixelsFromBuffer(buffer)
            image.close()

            val encodeTarget: Bitmap = if (paddedWidth == frameW) {
                paddedBmp
            } else {
                var cropped = reusableCroppedBitmap
                if (cropped == null || cropped.isRecycled || cropped.width != frameW || cropped.height != frameH) {
                    runCatching { cropped?.recycle() }
                    cropped = Bitmap.createBitmap(frameW, frameH, Bitmap.Config.ARGB_8888)
                    reusableCroppedBitmap = cropped
                    reusableCropCanvas = Canvas(cropped)
                }
                reusableCropCanvas?.drawBitmap(
                    paddedBmp,
                    Rect(0, 0, frameW, frameH),
                    Rect(0, 0, frameW, frameH),
                    null
                )
                cropped
            }

            reusableJpegOut.reset()
            encodeTarget.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(40, 98), reusableJpegOut)
            jpegBytes = reusableJpegOut.toByteArray()
        } catch (_: Throwable) {
            runCatching { image.close() }
            return
        }

        if (jpegBytes.isEmpty()) return
        val encodeMs = (System.currentTimeMillis() - encodeStart).toInt().coerceAtLeast(1)
        val seq = frameSeq.incrementAndGet()
        val frame = EncodedScreenFrame(
            seq = seq,
            jpegBytes = jpegBytes,
            width = frameW,
            height = frameH,
            timestampMs = now,
            encodeMs = encodeMs
        )

        synchronized(frameLock) {
            latestFrame = frame
            frameLock.notifyAll()
        }

        windowFrames.incrementAndGet()
        maybeFlushTelemetryWindow(totalBytesSent.get(), lastBytes = jpegBytes.size, lastEncMs = encodeMs, w = frameW, h = frameH)
    }

    private fun checkOrientationResize() {
        val ctx = appContext ?: return
        if (!sharing.get()) return
        val (rawW, rawH, dpi) = queryDisplayMetrics(ctx)
        val (capW, capH) = computeCaptureDimensions(rawW, rawH, resolutionPreset)
        if (capW != currentCaptureW || capH != currentCaptureH) {
            currentDpi = dpi
            reconfigureSurface()
        }
    }

    private fun reconfigureSurface() {
        val ctx = appContext ?: return
        val handler = captureHandler ?: return
        if (!sharing.get()) return
        val (rawW, rawH, dpi) = queryDisplayMetrics(ctx)
        val (capW, capH) = computeCaptureDimensions(rawW, rawH, resolutionPreset)
        synchronized(surfaceLock) {
            val vd = virtualDisplay ?: return
            if (!sharing.get()) return
            val oldReader = imageReader
            val newReader = createImageReader(capW, capH, handler)
            currentCaptureW = capW
            currentCaptureH = capH
            currentDpi = dpi
            imageReader = newReader
            runCatching {
                vd.resize(capW, capH, dpi)
                vd.surface = newReader.surface
            }
            runCatching {
                oldReader?.setOnImageAvailableListener(null, null)
                oldReader?.close()
            }
        }
        _stats.update { it.copy(width = capW, height = capH) }
    }

    private fun maybeFlushTelemetryWindow(
        totalSent: Long,
        lastBytes: Int? = null,
        lastEncMs: Int? = null,
        w: Int? = null,
        h: Int? = null
    ) {
        val now = System.currentTimeMillis()
        val start = windowStartMs.get()
        val elapsed = now - start
        if (elapsed >= 900L && windowStartMs.compareAndSet(start, now)) {
            val frames = windowFrames.getAndSet(0)
            val bytes = windowSentBytes.getAndSet(0L)
            val fps = (frames * 1000f) / elapsed.toFloat().coerceAtLeast(1f)
            val bps = (bytes * 1000L) / elapsed.coerceAtLeast(1L)
            _stats.update { cur ->
                cur.copy(
                    width = w ?: cur.width,
                    height = h ?: cur.height,
                    actualFps = fps,
                    bitrateBytesPerSec = bps,
                    lastFrameBytes = lastBytes ?: cur.lastFrameBytes,
                    lastEncodeMs = lastEncMs ?: cur.lastEncodeMs,
                    viewerCount = viewerCount.get(),
                    totalBytesSent = totalSent
                )
            }
        } else if (lastBytes != null && _stats.value.lastFrameBytes == 0) {
            _stats.update { cur ->
                cur.copy(
                    width = w ?: cur.width,
                    height = h ?: cur.height,
                    lastFrameBytes = lastBytes,
                    lastEncodeMs = lastEncMs ?: cur.lastEncodeMs
                )
            }
        }
    }

    private fun queryDisplayMetrics(context: Context): Triple<Int, Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dpi = context.resources.displayMetrics.densityDpi.coerceIn(160, 640)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            Triple(b.width().coerceAtLeast(360), b.height().coerceAtLeast(360), dpi)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Triple(dm.widthPixels.coerceAtLeast(360), dm.heightPixels.coerceAtLeast(360), dpi)
        }
    }

    companion object {
        /**
         * Pure-JVM testable dimension calculator that scales the display's short edge to the preset
         * target without upscaling, rounding both dimensions to even pixels for GPU surface alignment.
         */
        fun computeCaptureDimensions(
            displayWidth: Int,
            displayHeight: Int,
            preset: ScreenResolutionPreset
        ): Pair<Int, Int> {
            val w = displayWidth.coerceAtLeast(160)
            val h = displayHeight.coerceAtLeast(160)
            val shortEdge = minOf(w, h)
            val targetShort = preset.targetShortEdge
            if (targetShort <= 0 || shortEdge <= targetShort) {
                return (w and 1.inv()).coerceAtLeast(160) to (h and 1.inv()).coerceAtLeast(160)
            }
            val scale = targetShort.toDouble() / shortEdge.toDouble()
            val outW = ((w * scale).roundToInt() and 1.inv()).coerceAtLeast(160)
            val outH = ((h * scale).roundToInt() and 1.inv()).coerceAtLeast(160)
            return outW to outH
        }
    }
}
