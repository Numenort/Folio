package com.folio.files.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.runtime.Immutable
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class PhotoExifInfo(
    val fileName: String,
    val fileSizeBytes: Long,
    val dimensions: String?,
    val dateTimeOriginal: String?,
    val cameraModel: String?,
    val lensModel: String?,
    val exposureSummary: String?,
    val gpsLatitude: Double?,
    val gpsLongitude: Double?,
    val gpsFormatted: String?,
    val altitudeMeters: Double?,
    val software: String?,
    val authorOrComment: String?,
    val hasGps: Boolean,
    val hasSensitivePrivacyData: Boolean
)

/**
 * Reads camera & GPS EXIF metadata and strips all location/device/personal privacy tags
 * losslessly (zero pixel recompression for JPEG/WebP/PNG/DNG; graceful orientation-preserving
 * fallback for non-writable formats such as HEIC).
 */
object PhotoExifHelper {

    private val SENSITIVE_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_DEST_LATITUDE,
        ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
        ExifInterface.TAG_GPS_DEST_LONGITUDE,
        ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
        ExifInterface.TAG_GPS_MAP_DATUM,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SERIAL_NUMBER,
        ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_MAKER_NOTE,
        ExifInterface.TAG_IMAGE_UNIQUE_ID,
        ExifInterface.TAG_XMP
    )

    suspend fun readExif(file: File): Result<PhotoExifInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            val width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
            val height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
            val dims = if (width > 0 && height > 0) {
                "$width × $height"
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }
                if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight}" else null
            }

            val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
            val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
            val camera = when {
                make.isNotEmpty() && model.isNotEmpty() -> {
                    if (model.startsWith(make, ignoreCase = true)) model else "$make $model"
                }
                model.isNotEmpty() -> model
                make.isNotEmpty() -> make
                else -> null
            }

            val lens = exif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() }
            val dateTime = (exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME))?.trim()?.takeIf { it.isNotEmpty() }

            val aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                .takeIf { it > 0.0 }
                ?.let { String.format(Locale.US, "f/%.1f", it) }
            val shutter = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                .takeIf { it > 0.0 }
                ?.let { sec ->
                    if (sec >= 1.0) String.format(Locale.US, "%.1fs", sec)
                    else "1/${(1.0 / sec).roundToInt()}s"
                }
            val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                ?.trim()?.takeIf { it.isNotEmpty() }?.let { "ISO $it" }
            val focal = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                .takeIf { it > 0.0 }
                ?.let { "${it.roundToInt()}mm" }

            val exposure = listOfNotNull(aperture, shutter, iso, focal)
                .joinToString(" · ")
                .ifEmpty { null }

            val latLong = exif.latLong
            val lat = latLong?.getOrNull(0)
            val lon = latLong?.getOrNull(1)
            val hasGps = lat != null && lon != null && (abs(lat) > 0.00001 || abs(lon) > 0.00001)
            val gpsText = if (hasGps) {
                formatGpsCoordinates(lat!!, lon!!)
            } else null

            val alt = exif.getAltitude(Double.NaN).takeIf { !it.isNaN() && abs(it) < 20000.0 }
            val software = exif.getAttribute(ExifInterface.TAG_SOFTWARE)?.trim()?.takeIf { it.isNotEmpty() }
            val author = listOfNotNull(
                exif.getAttribute(ExifInterface.TAG_ARTIST)?.trim()?.takeIf { it.isNotEmpty() },
                exif.getAttribute(ExifInterface.TAG_CAMERA_OWNER_NAME)?.trim()?.takeIf { it.isNotEmpty() },
                exif.getAttribute(ExifInterface.TAG_USER_COMMENT)?.trim()?.takeIf { it.isNotEmpty() }
            ).joinToString(" / ").ifEmpty { null }

            val hasPrivacy = hasGps || camera != null || lens != null || dateTime != null ||
                software != null || author != null

            PhotoExifInfo(
                fileName = file.name,
                fileSizeBytes = file.length().coerceAtLeast(0L),
                dimensions = dims,
                dateTimeOriginal = dateTime,
                cameraModel = camera,
                lensModel = lens,
                exposureSummary = exposure,
                gpsLatitude = if (hasGps) lat else null,
                gpsLongitude = if (hasGps) lon else null,
                gpsFormatted = gpsText,
                altitudeMeters = if (hasGps) alt else null,
                software = software,
                authorOrComment = author,
                hasGps = hasGps,
                hasSensitivePrivacyData = hasPrivacy
            )
        }
    }

    /**
     * Produces a privacy-scrubbed image at [targetFile] with ALL GPS, camera, lens, serial,
     * timestamp, author, and XMP metadata removed while preserving display orientation.
     * Uses lossless in-place ExifInterface editing whenever supported (JPEG/PNG/WebP/DNG).
     */
    suspend fun stripPrivacyToFile(sourceFile: File, targetFile: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val origExif = runCatching { ExifInterface(sourceFile.absolutePath) }.getOrNull()
            val orientation = origExif?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            ) ?: ExifInterface.ORIENTATION_NORMAL

            val workingTmp = File(
                targetFile.parentFile ?: sourceFile.parentFile,
                ".folio_exif_${System.nanoTime()}_${targetFile.name}"
            )
            try {
                sourceFile.copyTo(workingTmp, overwrite = true)
                val losslessOk = runCatching {
                    val dstExif = ExifInterface(workingTmp.absolutePath)
                    for (tag in SENSITIVE_TAGS) {
                        dstExif.setAttribute(tag, null)
                    }
                    dstExif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                    dstExif.saveAttributes()
                    true
                }.getOrDefault(false)

                if (!losslessOk) {
                    // Pure-Kotlin byte-level lossless JPEG metadata segment stripper (APP1 EXIF/XMP, APP13 IPTC, COM)
                    val pureJpegOk = runCatching { stripJpegSensitiveSegments(sourceFile, workingTmp) }.getOrDefault(false)
                    if (!pureJpegOk) {
                        // Fallback for non-JPEG formats ExifInterface cannot save in-place (e.g. HEIC -> clean JPEG)
                        val bmp = BitmapFactory.decodeFile(sourceFile.absolutePath)
                            ?: throw IllegalStateException("无法解码该图片格式")
                        val oriented = applyOrientationIfNeeded(bmp, orientation)
                        try {
                            FileOutputStream(workingTmp).use { out ->
                                oriented.compress(Bitmap.CompressFormat.JPEG, 96, out)
                            }
                        } finally {
                            if (oriented !== bmp) oriented.recycle()
                            bmp.recycle()
                        }
                    }
                }

                targetFile.parentFile?.mkdirs()
                if (targetFile.exists()) targetFile.delete()
                if (!workingTmp.renameTo(targetFile)) {
                    workingTmp.copyTo(targetFile, overwrite = true)
                    workingTmp.delete()
                }
                targetFile
            } finally {
                if (workingTmp.exists()) runCatching { workingTmp.delete() }
            }
        }
    }

    fun formatGpsCoordinates(lat: Double, lon: Double): String {
        val ns = if (lat >= 0.0) "N" else "S"
        val ew = if (lon >= 0.0) "E" else "W"
        return String.format(Locale.US, "%.5f° %s, %.5f° %s", abs(lat), ns, abs(lon), ew)
    }

    /**
     * Pure-Kotlin lossless JPEG segment scrubber: removes APP1 (EXIF / GPS / XMP), APP13 (IPTC),
     * and COM (Comment) segments at the byte level while preserving JFIF/ICC and every encoded
     * image scan byte untouched. Returns true if input was a valid JPEG and scrubbed cleanly.
     */
    fun stripJpegSensitiveSegments(sourceFile: File, targetFile: File): Boolean {
        val bytes = sourceFile.readBytes()
        if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) {
            return false
        }
        val out = java.io.ByteArrayOutputStream(bytes.size)
        out.write(0xFF)
        out.write(0xD8) // SOI

        var pos = 2
        while (pos + 1 < bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) return false
            while (pos < bytes.size && bytes[pos] == 0xFF.toByte()) pos++
            if (pos >= bytes.size) break
            val marker = bytes[pos++].toInt() and 0xFF

            // Start of Scan (0xDA) or End of Image (0xD9): copy rest verbatim
            if (marker == 0xDA || marker == 0xD9) {
                out.write(0xFF)
                out.write(marker)
                if (pos < bytes.size) {
                    out.write(bytes, pos, bytes.size - pos)
                }
                break
            }
            // Standalone markers without length
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                out.write(0xFF)
                out.write(marker)
                continue
            }

            if (pos + 1 >= bytes.size) return false
            val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > bytes.size) return false

            // Strip APP1 (0xE1: EXIF/GPS/XMP), APP13 (0xED: Photoshop/IPTC), and COM (0xFE: comments)
            val shouldStrip = marker == 0xE1 || marker == 0xED || marker == 0xFE
            if (!shouldStrip) {
                out.write(0xFF)
                out.write(marker)
                out.write(bytes, pos, segLen)
            }
            pos += segLen
        }

        targetFile.parentFile?.mkdirs()
        targetFile.writeBytes(out.toByteArray())
        return true
    }

    private fun applyOrientationIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }
}
