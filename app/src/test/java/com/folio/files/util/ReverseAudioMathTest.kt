package com.folio.files.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ReverseAudioMathTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun stereo16BitPcmReversalPreservesSampleEndiannessAndChannelOrder() {
        // 3 stereo frames: [L0, R0], [L1, R1], [L2, R2]
        val samples = shortArrayOf(100, -100, 2000, -2000, 30000, -30000)
        val pcm = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { pcm.putShort(it) }
        val bytes = pcm.array()

        ReverseAudioMath.reversePcm16FramesInPlace(bytes, bytes.size, channelCount = 2)

        val out = ShortArray(samples.size)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        assertArrayEquals(shortArrayOf(30000, -30000, 2000, -2000, 100, -100), out)
    }

    @Test
    fun streamingBackwardWavWriterProducesValidHeaderAndExactReversedMultiBlockPcm() {
        val rawFile = File(tempFolder.root, "input.pcm")
        val wavFile = File(tempFolder.root, "reversed.wav")

        // Create > 256 KB raw mono 16-bit PCM to exercise multi-chunk backward streaming
        val totalFrames = 180_000 // 360,000 bytes
        val rawBuf = ByteBuffer.allocate(totalFrames * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until totalFrames) {
            rawBuf.putShort((i and 0x7FFF).toShort())
        }
        rawFile.writeBytes(rawBuf.array())

        val written = ReverseAudioMath.writeReversedWavFromRawPcmFile(
            rawPcmFile = rawFile,
            outWavFile = wavFile,
            sampleRate = 44100,
            channelCount = 1
        )
        assertEquals((totalFrames * 2).toLong(), written)

        val wavBytes = wavFile.readBytes()
        assertEquals(44 + totalFrames * 2, wavBytes.size)
        assertEquals("RIFF", String(wavBytes, 0, 4))
        assertEquals("WAVE", String(wavBytes, 8, 4))
        assertEquals("data", String(wavBytes, 36, 4))

        val hdr = ByteBuffer.wrap(wavBytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + totalFrames * 2, hdr.getInt(4))
        assertEquals(44100, hdr.getInt(24))
        assertEquals(totalFrames * 2, hdr.getInt(40))

        // Verify first, middle, and last frames are exact reverse
        val dataView = ByteBuffer.wrap(wavBytes, 44, totalFrames * 2).slice().order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(((totalFrames - 1) and 0x7FFF).toShort(), dataView.getShort(0))
        assertEquals(((totalFrames - 1 - 12345) and 0x7FFF).toShort(), dataView.getShort(12345 * 2))
        assertEquals(0.toShort(), dataView.getShort((totalFrames - 1) * 2))
    }

    @Test
    fun reverseGopWindowPlannerCoversExactRangesAndSplitsLongGops() {
        val windows = ReverseVideoMath.buildReverseGopWindows(
            keyframeTimesUs = listOf(0L, 2_000_000L, 4_000_000L, 6_000_000L),
            startPosUs = 7_500_000L,
            maxWindowUs = 2_500_000L
        )
        assertEquals(4, windows.size)
        assertEquals(ReverseGopWindow(6_000_000L, 6_000_000L, 7_500_000L), windows[0])
        assertEquals(ReverseGopWindow(4_000_000L, 4_000_000L, 5_999_999L), windows[1])
        assertEquals(ReverseGopWindow(2_000_000L, 2_000_000L, 3_999_999L), windows[2])
        assertEquals(ReverseGopWindow(0L, 0L, 1_999_999L), windows[3])

        // Single huge 6s GOP should split backwards into <= 2s bounded sub-windows all seeking to keyframe 0
        val split = ReverseVideoMath.buildReverseGopWindows(
            keyframeTimesUs = listOf(0L),
            startPosUs = 6_000_000L,
            maxWindowUs = 2_000_000L
        )
        assertEquals(3, split.size)
        assertEquals(0L, split[0].seekKeyUs)
        assertEquals(6_000_000L, split[0].keepUntilUs)
        assertEquals(0L, split.last().keepFromUs)
    }

    @Test
    fun yuv420ToRgb565ConvertsColorsAndRotatesAccurately() {
        // 4x2 YUV420 image: left half white (Y=235), right half black (Y=16), neutral UV=128
        val y = byteArrayOf(
            235.toByte(), 235.toByte(), 16, 16,
            235.toByte(), 235.toByte(), 16, 16
        )
        val u = byteArrayOf(128.toByte(), 128.toByte())
        val v = byteArrayOf(128.toByte(), 128.toByte())
        val out = ShortArray(8)

        val (w0, h0) = ReverseVideoMath.yuv420ToRgb565Pixels(
            yBytes = y, yRowStride = 4, yPixStride = 1,
            uBytes = u, uRowStride = 2, uPixStride = 1,
            vBytes = v, vRowStride = 2, vPixStride = 1,
            cropLeft = 0, cropTop = 0, cropW = 4, cropH = 2,
            dstW = 4, dstH = 2, rotationDegrees = 0, outPixels = out
        )
        assertEquals(4, w0)
        assertEquals(2, h0)
        assertEquals(0xFFFF.toShort(), out[0]) // white top-left
        assertEquals(0x0000.toShort(), out[2]) // black top-right

        // Rotate 90 CW -> 2x4 where top half is white and bottom half is black
        val (w90, h90) = ReverseVideoMath.yuv420ToRgb565Pixels(
            yBytes = y, yRowStride = 4, yPixStride = 1,
            uBytes = u, uRowStride = 2, uPixStride = 1,
            vBytes = v, vRowStride = 2, vPixStride = 1,
            cropLeft = 0, cropTop = 0, cropW = 4, cropH = 2,
            dstW = 4, dstH = 2, rotationDegrees = 90, outPixels = out
        )
        assertEquals(2, w90)
        assertEquals(4, h90)
        assertEquals(0xFFFF.toShort(), out[0]) // top row white
        assertEquals(0x0000.toShort(), out[6]) // bottom row black
    }
}
