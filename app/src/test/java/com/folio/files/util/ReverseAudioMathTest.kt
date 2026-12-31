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
}
