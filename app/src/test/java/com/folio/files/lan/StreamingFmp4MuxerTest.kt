package com.folio.files.lan

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class StreamingFmp4MuxerTest {

    // Synthetic High Profile Level 4.0 SPS & PPS NAL payloads
    private val sampleSps = byteArrayOf(0x67, 0x64, 0x00, 0x28, 0xAC.toByte(), 0xD9.toByte(), 0x40, 0x44)
    private val samplePps = byteArrayOf(0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())

    @Test
    fun extractAnnexBNalUnitsHandlesThreeAndFourByteStartCodes() {
        val stream = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0xE0.toByte(), 0x28,
            0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C,
            0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte()
        )
        val nals = StreamingFmp4Muxer.extractAnnexBNalUnits(stream)
        assertEquals(3, nals.size)
        assertEquals(7, nals[0][0].toInt() and 0x1F) // SPS
        assertEquals(8, nals[1][0].toInt() and 0x1F) // PPS
        assertEquals(5, nals[2][0].toInt() and 0x1F) // IDR
    }

    @Test
    fun extractSpsPpsAndCodecStringMatchRfc6381() {
        val csd = byteArrayOf(0x00, 0x00, 0x00, 0x01) + sampleSps +
            byteArrayOf(0x00, 0x00, 0x00, 0x01) + samplePps
        val (sps, pps) = StreamingFmp4Muxer.extractSpsPps(csd)
        assertNotNull(sps)
        assertNotNull(pps)
        assertArrayEquals(sampleSps, sps)
        assertArrayEquals(samplePps, pps)
        assertEquals("avc1.640028", StreamingFmp4Muxer.codecStringFromSps(sps!!))
    }

    @Test
    fun annexBToAvccSampleConvertsLengthPrefixesAndDetectsKeyFrames() {
        val idrSlice = byteArrayOf(0x65, 0x11, 0x22, 0x33, 0x44)
        val aud = byteArrayOf(0x09, 0x10)
        val annexBKey = byteArrayOf(0x00, 0x00, 0x00, 0x01) + aud +
            byteArrayOf(0x00, 0x00, 0x00, 0x01) + sampleSps +
            byteArrayOf(0x00, 0x00, 0x01) + samplePps +
            byteArrayOf(0x00, 0x00, 0x00, 0x01) + idrSlice

        val keySample = StreamingFmp4Muxer.annexBToAvccSample(annexBKey)
        assertTrue(keySample.isKeyFrame)
        assertArrayEquals(sampleSps, keySample.sps)
        assertArrayEquals(samplePps, keySample.pps)
        // Only the IDR slice remains in AVCC payload: 4-byte length + 5-byte slice
        assertEquals(4 + idrSlice.size, keySample.payload.size)
        val bb = ByteBuffer.wrap(keySample.payload).order(ByteOrder.BIG_ENDIAN)
        assertEquals(idrSlice.size, bb.int)
        val extracted = ByteArray(idrSlice.size).also { bb.get(it) }
        assertArrayEquals(idrSlice, extracted)

        // Non-IDR P-frame (NAL type 1)
        val pSlice = byteArrayOf(0x41, 0x9A.toByte(), 0x22)
        val pSample = StreamingFmp4Muxer.annexBToAvccSample(byteArrayOf(0x00, 0x00, 0x01) + pSlice)
        assertFalse(pSample.isKeyFrame)
        assertEquals(4 + pSlice.size, pSample.payload.size)
    }

    @Test
    fun buildInitSegmentProducesValidFtypAndMoovWithAvcCAndMvex() {
        val init = StreamingFmp4Muxer.buildInitSegment(
            width = 1088,
            height = 2352,
            sps = sampleSps,
            pps = samplePps,
            defaultFps = 60
        )
        val bb = ByteBuffer.wrap(init).order(ByteOrder.BIG_ENDIAN)

        // Box 1: ftyp
        val ftypSize = bb.int
        val ftypType = readFourCc(bb)
        assertEquals("ftyp", ftypType)
        assertTrue(ftypSize in 16..64)

        // Box 2: moov
        bb.position(ftypSize)
        val moovSize = bb.int
        val moovType = readFourCc(bb)
        assertEquals("moov", moovType)
        assertEquals(init.size, ftypSize + moovSize)

        // Ensure critical child boxes exist inside moov
        val ascii = String(init, StandardCharsets.ISO_8859_1)
        assertTrue(ascii.contains("mvhd"))
        assertTrue(ascii.contains("trak"))
        assertTrue(ascii.contains("avc1"))
        assertTrue(ascii.contains("avcC"))
        assertTrue(ascii.contains("mvex"))
        assertTrue(ascii.contains("trex"))
    }

    @Test
    fun buildFrameFragmentProducesExactTrunDataOffsetIntoMdat() {
        val avccPayload = byteArrayOf(0x00, 0x00, 0x00, 0x05, 0x65, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte())
        val frag = StreamingFmp4Muxer.buildFrameFragment(
            sequenceNumber = 42,
            baseDecodeTime90k = 180_000L,
            duration90k = 1500,
            avccPayload = avccPayload,
            isKeyFrame = true
        )
        val bb = ByteBuffer.wrap(frag).order(ByteOrder.BIG_ENDIAN)

        val moofSize = bb.int
        assertEquals("moof", readFourCc(bb))
        val mdatPos = moofSize
        assertEquals(frag.size, moofSize + 8 + avccPayload.size)

        // Parse mfhd inside moof
        val mfhdSize = bb.int
        assertEquals("mfhd", readFourCc(bb))
        bb.int // ver+flags
        assertEquals(42, bb.int)

        // Parse traf
        val trafStart = 8 + mfhdSize
        bb.position(trafStart)
        val trafSize = bb.int
        assertEquals("traf", readFourCc(bb))
        assertEquals(moofSize, trafStart + trafSize)

        // tfhd -> must set default-base-is-moof (0x020000)
        val tfhdSize = bb.int
        assertEquals("tfhd", readFourCc(bb))
        val tfhdVerFlags = bb.int
        assertEquals(0x020000, tfhdVerFlags and 0xFFFFFF)
        assertEquals(1, bb.int)

        // tfdt v1 -> 64-bit baseMediaDecodeTime
        bb.position(trafStart + 8 + tfhdSize)
        val tfdtSize = bb.int
        assertEquals("tfdt", readFourCc(bb))
        val tfdtVerFlags = bb.int
        assertEquals(1, (tfdtVerFlags ushr 24) and 0xFF)
        assertEquals(180_000L, bb.long)

        // trun -> data_offset must point directly past mdat's 8-byte header to avccPayload
        bb.position(trafStart + 8 + tfhdSize + tfdtSize)
        val trunSize = bb.int
        assertEquals("trun", readFourCc(bb))
        assertEquals(32, trunSize)
        val trunFlags = bb.int and 0xFFFFFF
        assertEquals(0x000701, trunFlags)
        assertEquals(1, bb.int) // sample_count
        val dataOffset = bb.int
        assertEquals(moofSize + 8, dataOffset)
        assertEquals(1500, bb.int) // duration
        assertEquals(avccPayload.size, bb.int) // sample size
        assertEquals(0x02000000, bb.int) // keyframe sample flags

        // Verify mdat header and exact payload bytes at dataOffset
        bb.position(mdatPos)
        assertEquals(8 + avccPayload.size, bb.int)
        assertEquals("mdat", readFourCc(bb))
        val storedPayload = ByteArray(avccPayload.size)
        System.arraycopy(frag, dataOffset, storedPayload, 0, avccPayload.size)
        assertArrayEquals(avccPayload, storedPayload)

        // Verify non-keyframe sets delta sample flags (0x01010000)
        val deltaFrag = StreamingFmp4Muxer.buildFrameFragment(
            sequenceNumber = 43,
            baseDecodeTime90k = 181_500L,
            duration90k = 1500,
            avccPayload = avccPayload,
            isKeyFrame = false
        )
        val deltaBb = ByteBuffer.wrap(deltaFrag).order(ByteOrder.BIG_ENDIAN)
        val deltaMoofSize = deltaBb.int
        deltaBb.position(deltaMoofSize - 4)
        assertEquals(0x01010000, deltaBb.int)
    }

    private fun readFourCc(bb: ByteBuffer): String {
        val bytes = ByteArray(4)
        bb.get(bytes)
        return String(bytes, StandardCharsets.ISO_8859_1)
    }
}
