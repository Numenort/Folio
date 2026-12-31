package com.folio.files.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.folio.files.lan.LanQrScannerEngine
import com.folio.files.lan.ParsedLanTarget
import com.folio.files.ui.theme.FolioThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Full-screen built-in native Camera2 QR code scanner overlay for zero-friction Android-to-Android
 * LAN pairing & remote screen control:
 * - Zero CameraX / GMS bloat (uses Android Camera2 + ZXing core)
 * - Supports live viewfinder, tap-to-focus, flashlight toggle, gallery screenshot QR decoding,
 *   and manual LAN IP/URL input fallback.
 */
@Composable
fun QrScannerOverlay(
    visible: Boolean,
    onTargetScanned: (ParsedLanTarget) -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val palette = FolioThemeTokens.palette

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var scanHint by remember { mutableStateOf("将取景框对准另一台 Folio 设备的连接二维码") }
    var showManualDialog by remember { mutableStateOf(false) }

    val delivered = remember { AtomicBoolean(false) }
    val controllerRef = remember { mutableStateOf<Camera2QrController?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            scanHint = "未获得相机权限，可从相册识别二维码或手动输入局域网地址"
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scanHint = "正在解析图片中的二维码..."
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    LanQrScannerEngine.decodeQrFromImageUri(context, uri)
                }
                if (decoded == null) {
                    scanHint = "图片中未检测到二维码，请换一张更清晰的截图"
                } else {
                    val parsed = LanQrScannerEngine.parseLanConnectionUrl(decoded)
                    if (parsed != null) {
                        if (delivered.compareAndSet(false, true)) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTargetScanned(parsed)
                        }
                    } else {
                        scanHint = "二维码内容不是局域网连接地址：${decoded.take(36)}"
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            permissionRequestedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A10))
    ) {
        if (hasCameraPermission && cameraError == null) {
            Camera2QrPreview(
                torchEnabled = torchEnabled,
                onFlashSupportDetected = { hasFlashUnit = it },
                onControllerReady = { controllerRef.value = it },
                onCameraError = { err -> cameraError = err },
                onQrTextDetected = { rawText ->
                    val parsed = LanQrScannerEngine.parseLanConnectionUrl(rawText)
                    if (parsed != null) {
                        if (delivered.compareAndSet(false, true)) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTargetScanned(parsed)
                        }
                    } else {
                        scanHint = "非局域网地址：${rawText.take(34)}（继续扫描中...）"
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures {
                            controllerRef.value?.triggerAutoFocus()
                        }
                    }
            )

            // Sleek dark mask + animated laser viewfinder reticle
            QrReticleOverlay(
                accentColor = Color(0xFF34D399),
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Permission denied or device without camera: graceful, still-usable screen
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .widthIn(max = 380.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF121826))
                    .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = if (cameraError != null) "无法启动相机" else "需要相机权限进行扫码",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = cameraError ?: "授予相机权限即可扫描另一台安卓设备上的 Folio 局域网二维码；你也可以直接从相册选图或手动输入地址。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center
                )
                if (!hasCameraPermission) {
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Text("授予相机权限", fontWeight = FontWeight.SemiBold)
                    }
                }
                OutlinedButton(
                    onClick = { galleryLauncher.launch("image/*") },
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("从相册识别二维码", color = Color.White)
                }
                OutlinedButton(
                    onClick = { showManualDialog = true },
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(17.dp), tint = Color(0xFF38BDF8))
                    Spacer(Modifier.width(6.dp))
                    Text("手动输入局域网地址", color = Color(0xFF38BDF8))
                }
            }
        }

        // Top Bar (Close + Title + Torch)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭扫码", tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "扫码连接局域网设备",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "扫码后自动在新标签页打开，支持互传与控屏",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
            if (hasCameraPermission && hasFlashUnit && cameraError == null) {
                IconButton(
                    onClick = { torchEnabled = !torchEnabled },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (torchEnabled) Color(0xFFFBBF24).copy(alpha = 0.28f)
                            else Color.Black.copy(alpha = 0.45f)
                        )
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = "手电筒",
                        tint = if (torchEnabled) Color(0xFFFBBF24) else Color.White
                    )
                }
            }
        }

        // Bottom Hint + Quick Action Pills (Gallery QR & Manual URL)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = scanHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ScannerActionPill(
                    icon = Icons.Rounded.PhotoLibrary,
                    label = "相册选图",
                    onClick = { galleryLauncher.launch("image/*") }
                )
                ScannerActionPill(
                    icon = Icons.Rounded.Edit,
                    label = "手动输入地址",
                    onClick = { showManualDialog = true }
                )
            }
        }
    }

    if (showManualDialog) {
        ManualLanUrlDialog(
            onConfirm = { parsed ->
                showManualDialog = false
                if (delivered.compareAndSet(false, true)) {
                    onTargetScanned(parsed)
                }
            },
            onDismiss = { showManualDialog = false }
        )
    }
}

@Composable
private fun ScannerActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFF141C2B).copy(alpha = 0.88f))
            .border(0.8.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

@Composable
private fun QrReticleOverlay(
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "qrScanBeam")
    val sweepProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "qrSweep"
    )

    Canvas(
        modifier = modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    ) {
        val boxSide = (minOf(size.width, size.height) * 0.66f).coerceIn(220.dp.toPx(), 320.dp.toPx())
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) / 2f - 18.dp.toPx()
        val right = left + boxSide
        val bottom = top + boxSide
        val cornerRad = 22.dp.toPx()

        // Dim outer region
        drawRect(color = Color.Black.copy(alpha = 0.56f))

        // Clear rounded reticle window
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(boxSide, boxSide),
            cornerRadius = CornerRadius(cornerRad, cornerRad),
            blendMode = BlendMode.Clear
        )

        // Subtle frame outline
        drawRoundRect(
            color = Color.White.copy(alpha = 0.24f),
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(boxSide, boxSide),
            cornerRadius = CornerRadius(cornerRad, cornerRad),
            style = Stroke(width = 1.dp.toPx())
        )

        // Animated emerald scanning beam
        val beamY = top + 16.dp.toPx() + (boxSide - 32.dp.toPx()) * sweepProgress
        drawLine(
            brush = Brush.horizontalGradient(
                listOf(
                    Color.Transparent,
                    accentColor.copy(alpha = 0.92f),
                    Color.White.copy(alpha = 0.95f),
                    accentColor.copy(alpha = 0.92f),
                    Color.Transparent
                ),
                startX = left + 14.dp.toPx(),
                endX = right - 14.dp.toPx()
            ),
            start = Offset(left + 14.dp.toPx(), beamY),
            end = Offset(right - 14.dp.toPx(), beamY),
            strokeWidth = 2.6.dp.toPx(),
            cap = StrokeCap.Round
        )

        // 4 crisp corner brackets
        val bracketLen = 28.dp.toPx()
        val strokeW = 3.6.dp.toPx()
        // Top-left
        drawLine(accentColor, Offset(left, top + bracketLen), Offset(left, top + cornerRad * 0.55f), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(left + cornerRad * 0.55f, top), Offset(left + bracketLen, top), strokeW, StrokeCap.Round)
        // Top-right
        drawLine(accentColor, Offset(right - bracketLen, top), Offset(right - cornerRad * 0.55f, top), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(right, top + cornerRad * 0.55f), Offset(right, top + bracketLen), strokeW, StrokeCap.Round)
        // Bottom-left
        drawLine(accentColor, Offset(left, bottom - bracketLen), Offset(left, bottom - cornerRad * 0.55f), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(left + cornerRad * 0.55f, bottom), Offset(left + bracketLen, bottom), strokeW, StrokeCap.Round)
        // Bottom-right
        drawLine(accentColor, Offset(right - bracketLen, bottom), Offset(right - cornerRad * 0.55f, bottom), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(right, bottom - cornerRad * 0.55f), Offset(right, bottom - bracketLen), strokeW, StrokeCap.Round)
    }
}

@Composable
private fun ManualLanUrlDialog(
    onConfirm: (ParsedLanTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = FolioThemeTokens.palette
    var input by remember { mutableStateOf("http://") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    FolioElegantDialog(
        onDismissRequest = onDismiss,
        title = "手动输入局域网地址",
        subtitle = "输入另一台 Folio 设备显示的局域网 IP 与端口",
        icon = Icons.Rounded.QrCodeScanner,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; errorMsg = null },
                    singleLine = true,
                    shape = RoundedCornerShape(13.dp),
                    label = { Text("局域网地址") },
                    placeholder = { Text("例如 192.168.31.47:8899") },
                    isError = errorMsg != null,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.danger
                    )
                }
            }
        },
        actions = {
            FolioDialogActionBar(
                dismissLabel = "取消",
                confirmLabel = "连接",
                confirmEnabled = input.trim().length >= 5,
                onDismiss = onDismiss,
                onConfirm = {
                    val parsed = LanQrScannerEngine.parseLanConnectionUrl(input)
                    if (parsed != null) {
                        onConfirm(parsed)
                    } else {
                        errorMsg = "地址格式无效，请输入如 http://192.168.1.10:8899"
                    }
                }
            )
        }
    )
}

@Composable
private fun Camera2QrPreview(
    torchEnabled: Boolean,
    onFlashSupportDetected: (Boolean) -> Unit,
    onControllerReady: (Camera2QrController) -> Unit,
    onCameraError: (String) -> Unit,
    onQrTextDetected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val controller = remember {
        Camera2QrController(
            context = context.applicationContext,
            onFlashSupport = onFlashSupportDetected,
            onError = onCameraError,
            onQrDetected = onQrTextDetected
        )
    }

    LaunchedEffect(controller) {
        onControllerReady(controller)
    }

    LaunchedEffect(torchEnabled) {
        controller.setTorch(torchEnabled)
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.release()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        controller.attachTexture(this@apply, width, height)
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                        controller.updateTransform(this@apply, width, height)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        controller.release()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        }
    )
}

/**
 * Lean, self-contained Android Camera2 + YUV ImageReader QR scanner controller.
 * Runs camera callbacks and ZXing decoding off the main thread, handles rotation & center-crop
 * for phones and tablets alike, and guarantees clean teardown on exit.
 */
private class Camera2QrController(
    private val context: Context,
    private val onFlashSupport: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val onQrDetected: (String) -> Unit
) {
    private val mainHandler = Handler(context.mainLooper)
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewBuilder: CaptureRequest.Builder? = null
    private var textureView: TextureView? = null

    private var previewSize: Size = Size(1280, 720)
    private var sensorOrientation: Int = 90
    private var torchWanted = false
    private var hasFlash = false
    private val closed = AtomicBoolean(false)
    private val lastDecodeAtMs = AtomicLong(0L)

    @SuppressLint("MissingPermission")
    fun attachTexture(tv: TextureView, viewWidth: Int, viewHeight: Int) {
        if (closed.get()) return
        textureView = tv
        val thread = HandlerThread("FolioQrCamera").apply { start() }
        bgThread = thread
        val handler = Handler(thread.looper)
        bgHandler = handler

        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = selectBestCameraId(manager)
        if (cameraId == null) {
            mainHandler.post { onError("未检测到可用摄像头，请使用相册选图或手动输入地址") }
            return
        }

        val chars = runCatching { manager.getCameraCharacteristics(cameraId) }.getOrNull()
        if (chars == null) {
            mainHandler.post { onError("无法读取摄像头参数") }
            return
        }

        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        mainHandler.post { onFlashSupport(hasFlash) }

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val previewChoices = map?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
        previewSize = chooseOptimalSize(previewChoices, 1280, 720)
        val analysisChoices = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        val analysisSize = chooseOptimalSize(analysisChoices, 960, 720)

        mainHandler.post { updateTransform(tv, viewWidth, viewHeight) }

        val reader = ImageReader.newInstance(
            analysisSize.width,
            analysisSize.height,
            ImageFormat.YUV_420_888,
            2
        ).apply {
            setOnImageAvailableListener({ r ->
                val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (closed.get()) return@setOnImageAvailableListener
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastDecodeAtMs.get() < 110L) return@setOnImageAvailableListener
                    lastDecodeAtMs.set(now)

                    val plane = img.planes.firstOrNull() ?: return@setOnImageAvailableListener
                    val buf = plane.buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)

                    val text = LanQrScannerEngine.decodeQrFromYuvPlane(
                        yData = bytes,
                        width = img.width,
                        height = img.height,
                        rowStride = plane.rowStride,
                        pixelStride = plane.pixelStride
                    )
                    if (!text.isNullOrBlank()) {
                        mainHandler.post { onQrDetected(text) }
                    }
                } finally {
                    runCatching { img.close() }
                }
            }, handler)
        }
        imageReader = reader

        runCatching {
            manager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (closed.get()) {
                            runCatching { camera.close() }
                            return
                        }
                        cameraDevice = camera
                        createSession(camera, tv, reader, handler)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        runCatching { camera.close() }
                        cameraDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        runCatching { camera.close() }
                        cameraDevice = null
                        mainHandler.post { onError("相机打开失败（错误码 $error）") }
                    }
                },
                handler
            )
        }.onFailure { e ->
            mainHandler.post { onError("打开相机失败：${e.message}") }
        }
    }

    @Suppress("DEPRECATION")
    private fun createSession(
        camera: CameraDevice,
        tv: TextureView,
        reader: ImageReader,
        handler: Handler
    ) {
        val surfaceTexture = tv.surfaceTexture ?: return
        surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
        val previewSurface = Surface(surfaceTexture)
        val readerSurface = reader.surface

        val builder = runCatching {
            camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                addTarget(readerSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                if (hasFlash && torchWanted) {
                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                }
            }
        }.getOrNull() ?: return
        previewBuilder = builder

        runCatching {
            camera.createCaptureSession(
                listOf(previewSurface, readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (closed.get()) {
                            runCatching { session.close() }
                            return
                        }
                        captureSession = session
                        runCatching { session.setRepeatingRequest(builder.build(), null, handler) }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        mainHandler.post { onError("相机预览配置失败") }
                    }
                },
                handler
            )
        }.onFailure { e ->
            mainHandler.post { onError("相机预览启动失败：${e.message}") }
        }
    }

    fun setTorch(enabled: Boolean) {
        torchWanted = enabled
        if (!hasFlash) return
        val session = captureSession ?: return
        val builder = previewBuilder ?: return
        val handler = bgHandler ?: return
        handler.post {
            runCatching {
                builder.set(
                    CaptureRequest.FLASH_MODE,
                    if (enabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
                session.setRepeatingRequest(builder.build(), null, handler)
            }
        }
    }

    fun triggerAutoFocus() {
        val session = captureSession ?: return
        val builder = previewBuilder ?: return
        val handler = bgHandler ?: return
        handler.post {
            runCatching {
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                session.capture(builder.build(), null, handler)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                session.setRepeatingRequest(builder.build(), null, handler)
            }
        }
    }

    fun updateTransform(tv: TextureView, viewWidth: Int, viewHeight: Int) {
        if (viewWidth <= 0 || viewHeight <= 0) return
        val rotation = getDisplayRotation(context)
        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
        val bufferRect = RectF(0f, 0f, previewSize.height.toFloat(), previewSize.width.toFloat())
        val centerX = viewRect.centerX()
        val centerY = viewRect.centerY()

        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
            val scale = maxOf(
                viewHeight.toFloat() / previewSize.height.toFloat(),
                viewWidth.toFloat() / previewSize.width.toFloat()
            )
            matrix.postScale(scale, scale, centerX, centerY)
            matrix.postRotate(90f * (rotation - 2), centerX, centerY)
        } else {
            val previewRatio = previewSize.height.toFloat() / previewSize.width.toFloat()
            val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
            var scaleX = 1f
            var scaleY = 1f
            if (viewRatio > previewRatio) {
                scaleY = viewRatio / previewRatio
            } else {
                scaleX = previewRatio / viewRatio
            }
            matrix.setScale(scaleX, scaleY, centerX, centerY)
            if (rotation == Surface.ROTATION_180) {
                matrix.postRotate(180f, centerX, centerY)
            }
        }
        tv.setTransform(matrix)
    }

    fun release() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        bgThread?.quitSafely()
        bgThread = null
        bgHandler = null
        textureView = null
    }

    private fun selectBestCameraId(manager: CameraManager): String? {
        val ids = runCatching { manager.cameraIdList }.getOrNull().orEmpty()
        var fallback: String? = null
        for (id in ids) {
            val facing = runCatching {
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            }.getOrNull()
            if (facing == CameraCharacteristics.LENS_FACING_BACK) return id
            if (fallback == null) fallback = id
        }
        return fallback
    }

    private fun chooseOptimalSize(choices: Array<out Size>, targetW: Int, targetH: Int): Size {
        if (choices.isEmpty()) return Size(targetW, targetH)
        return choices.minByOrNull { s ->
            val maxEdge = maxOf(s.width, s.height)
            val areaPenalty = abs(s.width * s.height - targetW * targetH)
            val oversizePenalty = if (maxEdge > 1920) 5_000_000 else 0
            areaPenalty + oversizePenalty
        } ?: Size(targetW, targetH)
    }

    @Suppress("DEPRECATION")
    private fun getDisplayRotation(ctx: Context): Int {
        return runCatching {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                wm.defaultDisplay?.rotation ?: Surface.ROTATION_0
            } else {
                wm.defaultDisplay.rotation
            }
        }.getOrDefault(Surface.ROTATION_0)
    }
}
