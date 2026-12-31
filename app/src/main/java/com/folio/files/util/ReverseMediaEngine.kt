package com.folio.files.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin 16-bit PCM frame reversal & standard RIFF/WAVE writer.
 * Runs in O(1) ~256 KB RAM via backward block streaming so multi-minute stereo songs
 * reverse cleanly with zero OOM risk and are 100% unit-testable on pure JVM.
 */
object ReverseAudioMath {

    fun reversePcm16FramesInPlace(buf: ByteArray, length: Int, channelCount: Int) {
        val frameBytes = (channelCount.coerceIn(1, 8)) * 2
        val validBytes = (length / frameBytes) * frameBytes
        if (validBytes <= frameBytes) return
        var left = 0
        var right = validBytes - frameBytes
        while (left < right) {
            for (k in 0 until frameBytes) {
                val tmp = buf[left + k]
                buf[left + k] = buf[right + k]
                buf[right + k] = tmp
            }
            left += frameBytes
            right -= frameBytes
        }
    }

    fun buildWavHeader(pcmDataBytes: Long, sampleRate: Int, channelCount: Int, bitsPerSample: Int = 16): ByteArray {
        val channels = channelCount.coerceIn(1, 8)
        val clampedData = pcmDataBytes.coerceAtMost(0x7FFF_FF00L).toInt()
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val riffChunkSize = 36 + clampedData

        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put('R'.code.toByte()); bb.put('I'.code.toByte()); bb.put('F'.code.toByte()); bb.put('F'.code.toByte())
        bb.putInt(riffChunkSize)
        bb.put('W'.code.toByte()); bb.put('A'.code.toByte()); bb.put('V'.code.toByte()); bb.put('E'.code.toByte())
        bb.put('f'.code.toByte()); bb.put('m'.code.toByte()); bb.put('t'.code.toByte()); bb.put(' '.code.toByte())
        bb.putInt(16) // PCM subchunk size
        bb.putShort(1) // PCM format
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(byteRate)
        bb.putShort(blockAlign.toShort())
        bb.putShort(bitsPerSample.toShort())
        bb.put('d'.code.toByte()); bb.put('a'.code.toByte()); bb.put('t'.code.toByte()); bb.put('a'.code.toByte())
        bb.putInt(clampedData)
        return bb.array()
    }

    /**
     * Streams [rawPcmFile] backwards in frame-aligned 256 KB chunks into a valid reversed WAV file.
     */
    fun writeReversedWavFromRawPcmFile(
        rawPcmFile: File,
        outWavFile: File,
        sampleRate: Int,
        channelCount: Int
    ): Long {
        val frameBytes = channelCount.coerceIn(1, 8) * 2
        val totalRaw = rawPcmFile.length()
        val alignedTotal = (totalRaw / frameBytes) * frameBytes
        if (alignedTotal <= 0L) return 0L

        val chunkSize = (256 * 1024 / frameBytes) * frameBytes
        val buf = ByteArray(chunkSize)

        BufferedOutputStream(FileOutputStream(outWavFile), 128 * 1024).use { out ->
            out.write(buildWavHeader(alignedTotal, sampleRate, channelCount, 16))
            RandomAccessFile(rawPcmFile, "r").use { raf ->
                var remaining = alignedTotal
                while (remaining > 0L) {
                    val toRead = minOf(chunkSize.toLong(), remaining).toInt()
                    val startOffset = remaining - toRead
                    raf.seek(startOffset)
                    raf.readFully(buf, 0, toRead)
                    reversePcm16FramesInPlace(buf, toRead, channelCount)
                    out.write(buf, 0, toRead)
                    remaining -= toRead
                }
            }
            out.flush()
        }
        return alignedTotal
    }
}

data class ReversedAudioResult(
    val wavFile: File?,
    val durationMs: Long,
    val note: String? = null
)

data class ReverseVideoSpecs(
    val durationMs: Long,
    val totalFrames: Int,
    val rawWidth: Int,
    val rawHeight: Int,
    val fps: Float
)

/**
 * Pure Android-SDK hardware-accelerated Audio & Video Reverse Playback Engine (zero FFmpeg bloat).
 *
 * - Audio (MP3/FLAC/WAV/M4A/AAC/OGG & MP4 audio track): MediaExtractor + MediaCodec -> streaming
 *   backward PCM WAV reversal in ~512 KB RAM, played natively via MediaPlayer with full speed/seek/loop.
 * - Video (MP4/MKV/MOV/WebM): Batch hardware frame decode (API 28+ getFramesAtIndex for <=1080p)
 *   or scaled frame stepping (for 4K/exotic containers), synced cleanly to the reversed audio clock.
 */
object ReverseMediaEngine {

    private const val MAX_AUDIO_REVERSE_DURATION_US = 8L * 60L * 1_000_000L // 8 minutes max PCM reverse
    private const val MAX_PCM_BYTES = 120L * 1024L * 1024L // Hard cap ~120 MB temp PCM

    fun reverseCacheDir(context: Context): File =
        File(context.cacheDir, "folio_reverse").apply { mkdirs() }

    fun cleanupReverseCache(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, "folio_reverse")
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    /**
     * Decodes the audio track of an audio or video file/URI and produces a genuine reversed WAV file.
     * Returns [ReversedAudioResult.wavFile] == null gracefully if the media has no audio track or exceeds 8 minutes.
     */
    suspend fun prepareReversedAudioWav(
        context: Context,
        file: File?,
        uri: Uri?,
        onProgress: (Float) -> Unit = {}
    ): Result<ReversedAudioResult> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = MediaExtractor()
            val cacheDir = reverseCacheDir(context)
            val stamp = System.nanoTime().toString(36)
            val rawPcmFile = File(cacheDir, "raw_$stamp.pcm")
            val outWavFile = File(cacheDir, "rev_$stamp.wav")
            var codec: MediaCodec? = null

            try {
                if (file != null) {
                    extractor.setDataSource(file.absolutePath)
                } else if (uri != null) {
                    extractor.setDataSource(context, uri, null)
                } else {
                    throw IllegalArgumentException("无效的媒体源")
                }

                var audioTrackIndex = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = fmt
                        break
                    }
                }

                if (audioTrackIndex < 0 || audioFormat == null) {
                    return@runCatching ReversedAudioResult(null, 0L, "该媒体无音轨，仅倒放画面")
                }

                val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    audioFormat.getLong(MediaFormat.KEY_DURATION)
                } else 0L

                if (durationUs > MAX_AUDIO_REVERSE_DURATION_US) {
                    return@runCatching ReversedAudioResult(
                        wavFile = null,
                        durationMs = durationUs / 1000L,
                        note = "时长超过 8 分钟，为节省空间已开启静音画面倒放"
                    )
                }

                extractor.selectTrack(audioTrackIndex)
                val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
                var sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channelCount = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)

                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(audioFormat, null, null, 0)
                    start()
                }

                val bufferInfo = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var writtenPcmBytes = 0L
                val copyBuf = ByteArray(64 * 1024)

                BufferedOutputStream(FileOutputStream(rawPcmFile), 128 * 1024).use { pcmOut ->
                    while (!outputDone) {
                        currentCoroutineContext().ensureActive()
                        if (!inputDone) {
                            val inIdx = codec.dequeueInputBuffer(10_000L)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)!!
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val pts = extractor.sampleTime.coerceAtLeast(0L)
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                    extractor.advance()
                                    if (durationUs > 0L) {
                                        onProgress(((pts.toFloat() / durationUs.toFloat()) * 0.85f).coerceIn(0f, 0.85f))
                                    }
                                }
                            }
                        }

                        val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                        when {
                            outIdx >= 0 -> {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && bufferInfo.size > 0 && writtenPcmBytes < MAX_PCM_BYTES) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    var rem = bufferInfo.size
                                    while (rem > 0) {
                                        val step = minOf(copyBuf.size, rem)
                                        outBuf.get(copyBuf, 0, step)
                                        pcmOut.write(copyBuf, 0, step)
                                        writtenPcmBytes += step
                                        rem -= step
                                    }
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val actual = codec.outputFormat
                                if (actual.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    sampleRate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                }
                                if (actual.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    channelCount = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                                }
                            }
                        }
                    }
                    pcmOut.flush()
                }

                onProgress(0.90f)
                currentCoroutineContext().ensureActive()

                val bytesWritten = ReverseAudioMath.writeReversedWavFromRawPcmFile(
                    rawPcmFile = rawPcmFile,
                    outWavFile = outWavFile,
                    sampleRate = sampleRate,
                    channelCount = channelCount
                )
                onProgress(1f)

                if (bytesWritten <= 0L) {
                    outWavFile.delete()
                    ReversedAudioResult(null, durationUs / 1000L, "未能解码音轨")
                } else {
                    val computedDurMs = (bytesWritten * 1000L) / (sampleRate.toLong() * channelCount.toLong() * 2L).coerceAtLeast(1L)
                    ReversedAudioResult(outWavFile, computedDurMs.coerceAtLeast(durationUs / 1000L))
                }
            } catch (e: Exception) {
                runCatching { outWavFile.delete() }
                throw e
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
                runCatching { rawPcmFile.delete() }
            }
        }
    }

    fun probeVideoSpecs(context: Context, file: File?, uri: Uri?): ReverseVideoSpecs {
        val retriever = MediaMetadataRetriever()
        return try {
            if (file != null) retriever.setDataSource(file.absolutePath)
            else if (uri != null) retriever.setDataSource(context, uri)
            else return ReverseVideoSpecs(0L, 0, 0, 0, 24f)

            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val frames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
            } else 0
            val fps = if (frames > 0 && durMs > 0L) {
                ((frames * 1000.0) / durMs.toDouble()).toFloat().coerceIn(10f, 60f)
            } else 24f
            ReverseVideoSpecs(durMs, frames, w, h, fps)
        } catch (_: Throwable) {
            ReverseVideoSpecs(0L, 0, 0, 0, 24f)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Decodes a batch of consecutive frames ending at [endFrameInclusive] (going backwards)
     * in a single sequential hardware pass on API 28+, scaling large frames down to <= 960px
     * to keep memory crisp and OOM-free. Returns pairs of (approxTimeMs, Bitmap) in reverse order.
     */
    fun decodeReverseFrameBatch(
        retriever: MediaMetadataRetriever,
        specs: ReverseVideoSpecs,
        targetTimeMs: Long
    ): List<Pair<Long, Bitmap>> {
        if (specs.durationMs <= 0L) return emptyList()
        val maxDim = maxOf(specs.rawWidth, specs.rawHeight)
        val canUseBatchIndex = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            specs.totalFrames > 1 &&
            maxDim in 1..2048

        if (canUseBatchIndex) {
            val batchSize = if (maxDim <= 1280) 10 else 6
            val frac = (targetTimeMs.toDouble() / specs.durationMs.toDouble()).coerceIn(0.0, 1.0)
            val endIdx = ((specs.totalFrames - 1) * frac).toInt().coerceIn(0, specs.totalFrames - 1)
            val startIdx = (endIdx - batchSize + 1).coerceAtLeast(0)
            val count = endIdx - startIdx + 1
            val params = MediaMetadataRetriever.BitmapParams().apply {
                preferredConfig = Bitmap.Config.RGB_565
            }
            val rawFrames = runCatching {
                retriever.getFramesAtIndex(startIdx, count, params)
            }.getOrNull()

            if (!rawFrames.isNullOrEmpty()) {
                val result = ArrayList<Pair<Long, Bitmap>>(rawFrames.size)
                for (i in rawFrames.indices.reversed()) {
                    val rawBmp = rawFrames[i]
                    val scaled = downscaleIfNeeded(rawBmp, 960)
                    val frameIdx = startIdx + i
                    val approxMs = ((frameIdx.toDouble() / (specs.totalFrames - 1).coerceAtLeast(1).toDouble()) * specs.durationMs).toLong()
                    result.add(approxMs to scaled)
                }
                return result
            }
        }

        // Fallback for 4K / HEVC / containers without frame-count metadata: single scaled frame decode
        val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                retriever.getScaledFrameAtTime(
                    targetTimeMs.coerceAtLeast(0L) * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    960,
                    960
                )
            }.getOrNull()
        } else {
            runCatching {
                retriever.getFrameAtTime(targetTimeMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            }.getOrNull()?.let { downscaleIfNeeded(it, 960) }
        }
        return if (bmp != null) listOf(targetTimeMs to bmp) else emptyList()
    }

    private fun downscaleIfNeeded(src: Bitmap, maxEdge: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxEdge) return src
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val dstW = (w * ratio).toInt().coerceAtLeast(1)
        val dstH = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, dstW, dstH, true)
        if (scaled !== src) src.recycle()
        return scaled
    }
}
