package com.folio.files.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

enum class ImageOutputFormat(val label: String, val extension: String) {
    JPEG("JPG（体积小，通用）", "jpg"),
    WEBP("WebP（更小体积，高画质）", "webp"),
    PNG("PNG（无损透明）", "png")
}

enum class PdfPageFitMode(val label: String, val subtitle: String) {
    FIT_IMAGE("原图比例自适应（推荐）", "每页紧贴图片长宽比，无多余白边"),
    A4_PORTRAIT("标准 A4 竖排居中", "统一 A4 纸张尺寸，适合打印/归档")
}

@Immutable
data class PdfBuildResult(
    val outputFile: File,
    val pageCount: Int,
    val outputBytes: Long,
    val elapsedMs: Long
)

@Immutable
data class BatchImageCompressResult(
    val outputFiles: List<File>,
    val succeededCount: Int,
    val failedCount: Int,
    val totalOriginalBytes: Long,
    val totalOutputBytes: Long,
    val elapsedMs: Long
) {
    val savedPercent: Int
        get() = if (totalOriginalBytes <= 0L) 0
        else (((totalOriginalBytes - totalOutputBytes) * 100L) / totalOriginalBytes).toInt()
}

@Immutable
data class VideoMediaInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val hasAudio: Boolean
)

@Immutable
data class MediaToolOutputResult(
    val outputFile: File,
    val outputBytes: Long,
    val elapsedMs: Long
)

/**
 * Lightweight, zero-bloat native Android media toolkit:
 * - Multi-Image -> PDF (android.graphics.pdf.PdfDocument, EXIF-aware, OOM-safe subsampling)
 * - 4-way parallel Batch Image Compress / Format Convert (JPG / WebP / PNG + resize)
 * - Lossless Instant Video Trim (MediaExtractor + MediaMuxer, ZERO re-encoding!)
 * - Lossless Instant Audio Track Extraction (MP4/MKV/MOV -> M4A / WebM, ZERO re-encoding!)
 */
object MediaToolkitEngine {

    private const val A4_WIDTH_PT = 595
    private const val A4_HEIGHT_PT = 842
    private const val MAX_PDF_BITMAP_EDGE = 2048

    // --- Pure-JVM testable math & container helpers ---

    fun calculateSampleSize(rawWidth: Int, rawHeight: Int, maxEdgePx: Int): Int {
        if (maxEdgePx <= 0 || rawWidth <= 0 || rawHeight <= 0) return 1
        var sample = 1
        while ((rawWidth / (sample * 2)) >= maxEdgePx || (rawHeight / (sample * 2)) >= maxEdgePx) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    fun calculateTargetDimensions(width: Int, height: Int, maxEdgePx: Int): Pair<Int, Int> {
        if (maxEdgePx <= 0 || width <= 0 || height <= 0) return width to height
        val longest = maxOf(width, height)
        if (longest <= maxEdgePx) return width to height
        val scale = maxEdgePx.toDouble() / longest.toDouble()
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        return w to h
    }

    fun chooseAudioContainerForMime(mime: String): Pair<Int, String>? {
        val m = mime.lowercase()
        return when {
            m.contains("mp4a") || m.contains("aac") || m == "audio/mpeg" ||
                m.contains("3gpp") || m.contains("amr") || m.contains("alac") -> {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 to "m4a"
            }
            m.contains("opus") || m.contains("vorbis") -> {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM to "webm"
            }
            else -> null
        }
    }

    fun resolveNonConflictingFile(dir: File, desiredFileName: String): File {
        dir.mkdirs()
        val dot = desiredFileName.lastIndexOf('.')
        val stem = if (dot > 0) desiredFileName.substring(0, dot) else desiredFileName
        val ext = if (dot > 0) desiredFileName.substring(dot) else ""
        var candidate = File(dir, desiredFileName)
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($idx)$ext")
            idx++
        }
        return candidate
    }

    // --- 1. Multi-Image -> PDF ---

    suspend fun imagesToPdf(
        imageFiles: List<File>,
        outputPdfFile: File,
        fitMode: PdfPageFitMode = PdfPageFitMode.FIT_IMAGE,
        maxEdgePx: Int = MAX_PDF_BITMAP_EDGE,
        onProgress: ((done: Int, total: Int, name: String) -> Unit)? = null
    ): Result<PdfBuildResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageFiles.isNotEmpty()) { "未选择需要合成的图片" }
            val startMs = System.currentTimeMillis()
            outputPdfFile.parentFile?.mkdirs()

            val pdf = PdfDocument()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            var pageCount = 0

            try {
                imageFiles.forEachIndexed { idx, imgFile ->
                    currentCoroutineContext().ensureActive()
                    onProgress?.invoke(idx + 1, imageFiles.size, imgFile.name)
                    val bitmap = decodeOrientedBitmap(imgFile, maxEdgePx) ?: return@forEachIndexed
                    try {
                        val bw = bitmap.width.coerceAtLeast(1)
                        val bh = bitmap.height.coerceAtLeast(1)
                        val (pageW, pageH, destRect) = when (fitMode) {
                            PdfPageFitMode.FIT_IMAGE -> {
                                // Keep crisp high-res page points proportional to image (target width ~595pt)
                                val scale = A4_WIDTH_PT.toFloat() / bw.toFloat()
                                val pw = A4_WIDTH_PT
                                val ph = (bh * scale).roundToInt().coerceIn(200, 2400)
                                Triple(pw, ph, Rect(0, 0, pw, ph))
                            }
                            PdfPageFitMode.A4_PORTRAIT -> {
                                val margin = 24
                                val availW = A4_WIDTH_PT - margin * 2
                                val availH = A4_HEIGHT_PT - margin * 2
                                val scale = minOf(availW.toFloat() / bw, availH.toFloat() / bh)
                                val drawW = (bw * scale).roundToInt().coerceAtLeast(1)
                                val drawH = (bh * scale).roundToInt().coerceAtLeast(1)
                                val left = (A4_WIDTH_PT - drawW) / 2
                                val top = (A4_HEIGHT_PT - drawH) / 2
                                Triple(A4_WIDTH_PT, A4_HEIGHT_PT, Rect(left, top, left + drawW, top + drawH))
                            }
                        }

                        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageCount + 1).create()
                        val page = pdf.startPage(pageInfo)
                        val canvas: Canvas = page.canvas
                        canvas.drawColor(Color.WHITE)
                        canvas.drawBitmap(bitmap, null, destRect, paint)
                        pdf.finishPage(page)
                        pageCount++
                    } finally {
                        bitmap.recycle()
                    }
                }

                if (pageCount == 0) throw IOException("没有成功解码任何图片")

                BufferedOutputStream(FileOutputStream(outputPdfFile), 128 * 1024).use { out ->
                    pdf.writeTo(out)
                }
            } finally {
                pdf.close()
            }

            PdfBuildResult(
                outputFile = outputPdfFile,
                pageCount = pageCount,
                outputBytes = outputPdfFile.length(),
                elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            )
        }.onFailure {
            runCatching { outputPdfFile.delete() }
        }
    }

    // --- 2. 4-Way Parallel Batch Image Compress & Format Convert ---

    suspend fun batchCompressImages(
        imageFiles: List<File>,
        outputDir: File,
        format: ImageOutputFormat = ImageOutputFormat.JPEG,
        quality: Int = 82,
        maxEdgePx: Int = 0, // 0 = keep original resolution
        onProgress: ((done: Int, total: Int, name: String) -> Unit)? = null
    ): Result<BatchImageCompressResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageFiles.isNotEmpty()) { "未选择图片" }
            val startMs = System.currentTimeMillis()
            outputDir.mkdirs()

            val clampedQuality = quality.coerceIn(20, 100)
            val semaphore = Semaphore(4)
            val doneCounter = AtomicInteger(0)
            val compressFormat = when (format) {
                ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageOutputFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }

            data class SingleOutcome(val outFile: File?, val origBytes: Long, val outBytes: Long)

            val outcomes = coroutineScope {
                imageFiles.map { src ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            val origBytes = src.length().coerceAtLeast(0L)
                            val bmp = decodeOrientedBitmap(src, maxEdgePx)
                            if (bmp == null) {
                                val done = doneCounter.incrementAndGet()
                                onProgress?.invoke(done, imageFiles.size, src.name)
                                return@withPermit SingleOutcome(null, origBytes, 0L)
                            }
                            try {
                                val baseStem = src.name.substringBeforeLast('.').ifBlank { src.name }
                                val desiredName = "${baseStem}_opt.${format.extension}"
                                val outFile = synchronized(outputDir) {
                                    resolveNonConflictingFile(outputDir, desiredName).also { it.createNewFile() }
                                }
                                BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { out ->
                                    if (!bmp.compress(compressFormat, clampedQuality, out)) {
                                        throw IOException("图片编码失败")
                                    }
                                }
                                val done = doneCounter.incrementAndGet()
                                onProgress?.invoke(done, imageFiles.size, src.name)
                                SingleOutcome(outFile, origBytes, outFile.length())
                            } catch (_: Throwable) {
                                val done = doneCounter.incrementAndGet()
                                onProgress?.invoke(done, imageFiles.size, src.name)
                                SingleOutcome(null, origBytes, 0L)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }.awaitAll()
            }

            val succeeded = outcomes.mapNotNull { it.outFile }
            val origSum = outcomes.filter { it.outFile != null }.sumOf { it.origBytes }
            val outSum = outcomes.filter { it.outFile != null }.sumOf { it.outBytes }
            BatchImageCompressResult(
                outputFiles = succeeded,
                succeededCount = succeeded.size,
                failedCount = outcomes.size - succeeded.size,
                totalOriginalBytes = origSum,
                totalOutputBytes = outSum,
                elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            )
        }
    }

    // --- 3. Probe Video Metadata ---

    suspend fun probeVideoInfo(file: File): Result<VideoMediaInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
                VideoMediaInfo(dur.coerceAtLeast(0L), w, h, rot, hasAudio)
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    // --- 4. Lossless Instant Video Trim (Zero Re-encoding!) ---

    suspend fun trimVideoLossless(
        inputFile: File,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        onProgress: ((progress: Float) -> Unit)? = null
    ): Result<MediaToolOutputResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(endMs > startMs) { "结束时间必须大于起始时间" }
            val startWall = System.currentTimeMillis()
            outputFile.parentFile?.mkdirs()

            val rotation = runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(inputFile.absolutePath)
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                } finally {
                    r.release()
                }
            }.getOrDefault(0)

            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var muxerStarted = false

            try {
                extractor.setDataSource(inputFile.absolutePath)
                val trackIndexMap = LinkedHashMap<Int, Int>()
                var maxBufSize = 512 * 1024
                var videoTrackSrc = -1

                muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                if (rotation != 0) {
                    muxer.setOrientationHint(rotation)
                }

                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                        val dstTrack = runCatching { muxer.addTrack(format) }.getOrNull() ?: continue
                        trackIndexMap[i] = dstTrack
                        extractor.selectTrack(i)
                        if (mime.startsWith("video/") && videoTrackSrc < 0) videoTrackSrc = i
                        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            val req = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                            if (req > maxBufSize) maxBufSize = req
                        }
                    }
                }
                if (trackIndexMap.isEmpty()) {
                    throw IOException("无法识别视频或音轨格式（不支持无损封装此容器）")
                }

                muxer.start()
                muxerStarted = true

                val startUs = startMs.coerceAtLeast(0L) * 1000L
                val endUs = endMs * 1000L
                val spanUs = (endUs - startUs).coerceAtLeast(1L)

                if (startUs > 0L) {
                    extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                }

                val buffer = ByteBuffer.allocate(maxBufSize.coerceIn(512 * 1024, 4 * 1024 * 1024))
                val info = MediaCodec.BufferInfo()
                var basePtsUs = -1L
                var lastProgressMs = 0L

                while (true) {
                    currentCoroutineContext().ensureActive()
                    info.offset = 0
                    info.size = extractor.readSampleData(buffer, 0)
                    if (info.size < 0) break

                    val sampleTime = extractor.sampleTime
                    if (sampleTime > endUs) {
                        // Stop once all tracks pass endUs (primary check on video track if present)
                        val trackIdx = extractor.sampleTrackIndex
                        if (videoTrackSrc < 0 || trackIdx == videoTrackSrc) break
                        extractor.advance()
                        continue
                    }

                    val srcTrack = extractor.sampleTrackIndex
                    val dstTrack = trackIndexMap[srcTrack]
                    if (dstTrack != null) {
                        if (basePtsUs < 0L) basePtsUs = sampleTime
                        info.presentationTimeUs = (sampleTime - basePtsUs).coerceAtLeast(0L)
                        info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                        muxer.writeSampleData(dstTrack, buffer, info)
                    }

                    val now = System.currentTimeMillis()
                    if (onProgress != null && now - lastProgressMs >= 80L) {
                        lastProgressMs = now
                        val p = ((sampleTime - startUs).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f)
                        onProgress(p)
                    }
                    extractor.advance()
                }
                onProgress?.invoke(1f)
            } finally {
                if (muxerStarted) {
                    runCatching { muxer?.stop() }
                }
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
            }

            MediaToolOutputResult(
                outputFile = outputFile,
                outputBytes = outputFile.length(),
                elapsedMs = (System.currentTimeMillis() - startWall).coerceAtLeast(1L)
            )
        }.onFailure {
            runCatching { outputFile.delete() }
        }
    }

    // --- 5. Lossless Instant Audio Track Extraction (MP4/MKV/MOV -> M4A / WebM) ---

    suspend fun extractAudioTrackLossless(
        inputFile: File,
        outputDir: File,
        baseFileName: String,
        onProgress: ((progress: Float) -> Unit)? = null
    ): Result<MediaToolOutputResult> = withContext(Dispatchers.IO) {
        runCatching {
            val startWall = System.currentTimeMillis()
            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var muxerStarted = false
            var outputFile: File? = null

            try {
                extractor.setDataSource(inputFile.absolutePath)
                var audioTrackIndex = -1
                var audioFormat: MediaFormat? = null
                var audioMime = ""

                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = fmt
                        audioMime = mime
                        break
                    }
                }
                if (audioTrackIndex < 0 || audioFormat == null) {
                    throw IOException("该视频中未检测到音轨")
                }

                val (muxerFormat, ext) = chooseAudioContainerForMime(audioMime)
                    ?: throw IOException("不支持无损直抽此音频编码：$audioMime")

                val target = resolveNonConflictingFile(outputDir, "${baseFileName}_audio.$ext")
                outputFile = target

                muxer = MediaMuxer(target.absolutePath, muxerFormat)
                val dstTrack = muxer.addTrack(audioFormat)
                extractor.selectTrack(audioTrackIndex)
                muxer.start()
                muxerStarted = true

                val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    audioFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
                } else 1L

                val maxBuf = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(256 * 1024, 2 * 1024 * 1024)
                } else 512 * 1024
                val buffer = ByteBuffer.allocate(maxBuf)
                val info = MediaCodec.BufferInfo()
                var lastProgressMs = 0L

                while (true) {
                    currentCoroutineContext().ensureActive()
                    info.offset = 0
                    info.size = extractor.readSampleData(buffer, 0)
                    if (info.size < 0) break
                    info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                    info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                    muxer.writeSampleData(dstTrack, buffer, info)

                    val now = System.currentTimeMillis()
                    if (onProgress != null && now - lastProgressMs >= 80L) {
                        lastProgressMs = now
                        onProgress((info.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f))
                    }
                    extractor.advance()
                }
                onProgress?.invoke(1f)

                MediaToolOutputResult(
                    outputFile = target,
                    outputBytes = target.length(),
                    elapsedMs = (System.currentTimeMillis() - startWall).coerceAtLeast(1L)
                )
            } catch (ex: Throwable) {
                outputFile?.let { runCatching { it.delete() } }
                throw ex
            } finally {
                if (muxerStarted) {
                    runCatching { muxer?.stop() }
                }
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
            }
        }
    }

    private fun mapExtractorFlagsToCodecFlags(extractorFlags: Int): Int {
        var flags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return flags
    }

    private fun decodeOrientedBitmap(file: File, maxEdgePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        val sample = calculateSampleSize(rawW, rawH, maxEdgePx)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val rotation = runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)

        val (targetW, targetH) = calculateTargetDimensions(decoded.width, decoded.height, maxEdgePx)
        val needsResize = targetW != decoded.width || targetH != decoded.height
        if (rotation == 0 && !needsResize) return decoded

        val matrix = Matrix().apply {
            if (needsResize) {
                postScale(targetW.toFloat() / decoded.width.toFloat(), targetH.toFloat() / decoded.height.toFloat())
            }
            if (rotation != 0) {
                postRotate(rotation.toFloat())
            }
        }
        val transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (transformed !== decoded) decoded.recycle()
        return transformed
    }
}
