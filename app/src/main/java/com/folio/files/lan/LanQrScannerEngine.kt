package com.folio.files.lan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.net.URI

data class ParsedLanTarget(
    val url: String,
    val hostPort: String,
    val title: String,
    val isQrAutoLogin: Boolean
)

/**
 * Pure-Java ZXing QR decoder (no GMS dependency) + strict LAN URL validator/normalizer
 * for Folio's built-in QR scanner (live Camera2 YUV frames & gallery screenshots).
 */
object LanQrScannerEngine {

    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.ALSO_INVERTED to true,
        DecodeHintType.CHARACTER_SET to "UTF-8"
    )

    private val BARE_HOST_PORT_REGEX = Regex(
        "^(\\[[0-9a-fA-F:]+]|\\d{1,3}(?:\\.\\d{1,3}){3}|[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+)(?::(\\d{1,5}))?(/.*)?$"
    )

    /**
     * Validates and normalizes scanned QR text or user-entered LAN address into a safe HTTP(S) target.
     * Returns null for unrelated non-URL QR payloads or unsafe schemes.
     */
    fun parseLanConnectionUrl(raw: String): ParsedLanTarget? {
        val cleaned = raw.trim().trim('"', '\'', '<', '>')
        if (cleaned.isEmpty() || cleaned.length > 1024) return null

        val candidate = when {
            cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            cleaned.contains("://") -> return null // Reject non-HTTP schemes (javascript:, file:, etc.)
            BARE_HOST_PORT_REGEX.matches(cleaned) -> "http://$cleaned"
            else -> return null
        }

        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.trim().orEmpty()
        if (host.isEmpty()) return null
        val port = uri.port
        if (port > 65535) return null

        val hostPort = if (port > 0) "$host:$port" else host
        val cleanHostDisplay = host.removePrefix("[").removeSuffix("]")
        val shortHost = if (cleanHostDisplay.length > 20) {
            cleanHostDisplay.take(18) + "…"
        } else {
            cleanHostDisplay
        }
        val query = uri.rawQuery.orEmpty()
        val hasQrToken = query.split('&').any { it.startsWith("qr=", ignoreCase = true) && it.length > 3 }

        val normalizedUrl = if (uri.rawPath.isNullOrEmpty() && query.isEmpty()) {
            "$candidate/"
        } else {
            candidate
        }

        return ParsedLanTarget(
            url = normalizedUrl,
            hostPort = hostPort,
            title = "远程 · $shortHost",
            isQrAutoLogin = hasQrToken
        )
    }

    /**
     * Decodes a QR code directly from a Camera2 YUV_420_888 luminance plane (`planes[0]`).
     * Tries the central reticle region first for speed, then falls back to the full frame.
     */
    fun decodeQrFromYuvPlane(
        yData: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int
    ): String? {
        if (width <= 0 || height <= 0 || yData.isEmpty()) return null
        val compact = compactLuminancePlane(yData, width, height, rowStride, pixelStride) ?: return null
        val reader = QRCodeReader()

        // 1. Center square ROI (~72% of minor edge) for fast crisp detection
        val roiSize = (minOf(width, height) * 0.78f).toInt().coerceIn(64, minOf(width, height))
        val left = ((width - roiSize) / 2).coerceAtLeast(0)
        val top = ((height - roiSize) / 2).coerceAtLeast(0)
        decodePlanarSource(
            reader = reader,
            source = PlanarYUVLuminanceSource(compact, width, height, left, top, roiSize, roiSize, false)
        )?.let { return it }

        // 2. Full frame fallback (handles off-center or close-up QR codes)
        return decodePlanarSource(
            reader = reader,
            source = PlanarYUVLuminanceSource(compact, width, height, 0, 0, width, height, false)
        )
    }

    /**
     * Decodes a QR code from an Android Bitmap (e.g. screenshot or photo chosen from gallery).
     */
    fun decodeQrFromBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return decodeQrFromArgbPixels(pixels, w, h)
    }

    /**
     * Pure-JVM testable entry point for RGB/ARGB pixel buffers.
     */
    fun decodeQrFromArgbPixels(pixels: IntArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val reader = QRCodeReader()
        val source = RGBLuminanceSource(width, height, pixels)
        runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), decodeHints).text
        }.getOrNull()?.let { if (it.isNotBlank()) return it }
        reader.reset()
        return runCatching {
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), decodeHints).text
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Loads and downscales a gallery image Uri safely (max 1600px longest edge) and decodes any QR code inside.
     */
    fun decodeQrFromImageUri(context: Context, uri: Uri): String? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@runCatching null

            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            var sample = 1
            while (maxDim / sample > 1600) sample *= 2

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return@runCatching null
            try {
                decodeQrFromBitmap(bmp)
            } finally {
                bmp.recycle()
            }
        }.getOrNull()
    }

    private fun decodePlanarSource(reader: QRCodeReader, source: PlanarYUVLuminanceSource): String? {
        reader.reset()
        runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), decodeHints).text
        }.getOrNull()?.let { if (it.isNotBlank()) return it }

        reader.reset()
        return runCatching {
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), decodeHints).text
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun compactLuminancePlane(
        yData: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int
    ): ByteArray? {
        if (rowStride == width && pixelStride == 1 && yData.size >= width * height) {
            return yData
        }
        val out = ByteArray(width * height)
        var dstIdx = 0
        for (row in 0 until height) {
            val rowStart = row * rowStride
            if (pixelStride == 1) {
                val copyLen = minOf(width, yData.size - rowStart)
                if (copyLen <= 0) break
                System.arraycopy(yData, rowStart, out, dstIdx, copyLen)
                dstIdx += width
            } else {
                for (col in 0 until width) {
                    val srcIdx = rowStart + col * pixelStride
                    if (srcIdx >= yData.size) return out
                    out[dstIdx++] = yData[srcIdx]
                }
            }
        }
        return out
    }
}
