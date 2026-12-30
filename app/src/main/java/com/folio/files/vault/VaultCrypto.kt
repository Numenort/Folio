package com.folio.files.vault

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives for Folio's local AES-256-GCM Privacy Vault.
 *
 * Security design:
 * - Random 256-bit Data Encryption Key (DEK) per Vault.
 * - PIN wrapping uses PBKDF2WithHmacSHA256 (120,000 iterations, 16-byte random salt) + AES-256-GCM.
 * - File encryption uses chunked 64 KB AES-256-GCM streaming (`FLVT` v1 header) with per-chunk
 *   XOR-derived unique nonces and authenticated header+index+final-flag AAD so multi-GB videos
 *   encrypt/decrypt in constant ~64 KB RAM while rejecting any truncation, reordering, or tampering.
 */
object VaultCrypto {

    private val MAGIC = byteArrayOf('F'.code.toByte(), 'L'.code.toByte(), 'V'.code.toByte(), 'T'.code.toByte())
    private const val FORMAT_VERSION: Byte = 1
    private const val GCM_TAG_BITS = 128
    private const val NONCE_BYTES = 12
    private const val KEY_BYTES = 32
    private const val SALT_BYTES = 16
    private const val PBKDF2_ITERATIONS = 120_000
    const val DEFAULT_CHUNK_SIZE = 64 * 1024

    private val secureRandom = SecureRandom()

    fun generateRandomKey(): ByteArray = ByteArray(KEY_BYTES).also { secureRandom.nextBytes(it) }

    fun generateSalt(): ByteArray = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

    fun deriveKeyFromPin(pin: String, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            Arrays.fill(chars, '\u0000')
        }
    }

    /**
     * Encrypts a short byte array (DEK or encrypted index JSON) as `[12B IV][ciphertext + 16B GCM tag]`.
     */
    fun encryptBlob(plaintext: ByteArray, keyBytes: ByteArray): ByteArray {
        val iv = ByteArray(NONCE_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ct.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ct, 0, this, iv.size, ct.size)
        }
    }

    fun decryptBlob(blob: ByteArray, keyBytes: ByteArray): ByteArray {
        if (blob.size < NONCE_BYTES + 16) throw SecurityException("密文数据已损坏或长度不足")
        val iv = blob.copyOfRange(0, NONCE_BYTES)
        val ct = blob.copyOfRange(NONCE_BYTES, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ct)
    }

    /**
     * Streams [input] into chunked AES-256-GCM ciphertext written to [output] in constant O(chunkSize) RAM.
     */
    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        plaintextSize: Long,
        keyBytes: ByteArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ) {
        val baseNonce = ByteArray(NONCE_BYTES).also { secureRandom.nextBytes(it) }
        val header = buildHeader(baseNonce, chunkSize, plaintextSize)
        val dos = DataOutputStream(output)
        dos.write(header)

        val keySpec = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val readBuf = ByteArray(chunkSize)

        var chunkIndex = 0L
        var totalRead = 0L

        if (plaintextSize == 0L) {
            val iv = deriveChunkNonce(baseNonce, 0L)
            val aad = buildChunkAad(header, 0L, isFinal = true)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad)
            val ct = cipher.doFinal(ByteArray(0))
            dos.writeInt(ct.size)
            dos.write(ct)
            dos.flush()
            return
        }

        // Read-ahead 1 chunk so we always know with certainty which chunk is the final chunk
        var currentLen = readFullyUpTo(input, readBuf)
        while (currentLen > 0) {
            val nextBuf = ByteArray(chunkSize)
            val nextLen = readFullyUpTo(input, nextBuf)
            val isFinal = nextLen <= 0

            val iv = deriveChunkNonce(baseNonce, chunkIndex)
            val aad = buildChunkAad(header, chunkIndex, isFinal)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad)
            val ct = cipher.doFinal(readBuf, 0, currentLen)
            dos.writeInt(ct.size)
            dos.write(ct)

            totalRead += currentLen
            chunkIndex++
            if (isFinal) break
            System.arraycopy(nextBuf, 0, readBuf, 0, nextLen)
            currentLen = nextLen
        }
        if (plaintextSize >= 0L && totalRead != plaintextSize) {
            throw IOException("加密读取长度不一致：期望 $plaintextSize，实际 $totalRead")
        }
        dos.flush()
    }

    /**
     * Authenticates and streams chunked AES-256-GCM ciphertext from [input] into [output].
     * Rejects truncated, reordered, or tampered blobs with a SecurityException / AEADBadTagException.
     */
    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        keyBytes: ByteArray,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ): Long {
        val dis = DataInputStream(input)
        val header = ByteArray(29)
        dis.readFully(header)

        if (header[0] != MAGIC[0] || header[1] != MAGIC[1] || header[2] != MAGIC[2] || header[3] != MAGIC[3]) {
            throw SecurityException("无效的保险箱加密文件头")
        }
        if (header[4] != FORMAT_VERSION) {
            throw SecurityException("不支持的保险箱格式版本: ${header[4]}")
        }
        val baseNonce = header.copyOfRange(5, 17)
        val bb = ByteBuffer.wrap(header, 17, 12)
        val chunkSize = bb.int
        val expectedPlainSize = bb.long
        if (chunkSize <= 0 || chunkSize > 4 * 1024 * 1024) {
            throw SecurityException("无效的加密分块大小")
        }
        if (expectedPlainSize > maxPlaintextBytes) {
            throw IOException("文件超过内存预览上限")
        }

        val keySpec = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        var chunkIndex = 0L
        var totalWritten = 0L

        while (true) {
            val ctLen = try {
                dis.readInt()
            } catch (_: java.io.EOFException) {
                throw SecurityException("密文意外截断（缺少结束分块）")
            }
            if (ctLen < 16 || ctLen > chunkSize + 64) {
                throw SecurityException("密文分块长度异常")
            }
            val ct = ByteArray(ctLen)
            dis.readFully(ct)

            val expectedPlainThisChunk = ctLen - 16
            val isFinal = (totalWritten + expectedPlainThisChunk) >= expectedPlainSize &&
                (expectedPlainSize == 0L || expectedPlainThisChunk <= chunkSize)

            // Verify with isFinal = true when reaching expected size; otherwise isFinal = false
            val iv = deriveChunkNonce(baseNonce, chunkIndex)
            val aad = buildChunkAad(header, chunkIndex, isFinal)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad)
            val plain = cipher.doFinal(ct)

            if (plain.isNotEmpty()) {
                output.write(plain)
                totalWritten += plain.size
            }
            chunkIndex++

            if (isFinal) {
                if (expectedPlainSize >= 0L && totalWritten != expectedPlainSize) {
                    throw SecurityException("解密数据长度校验失败")
                }
                break
            }
        }
        output.flush()
        return totalWritten
    }

    fun decryptStreamToMemory(
        input: InputStream,
        keyBytes: ByteArray,
        maxBytes: Int = 16 * 1024 * 1024
    ): ByteArray {
        val baos = ByteArrayOutputStream(64 * 1024)
        decryptStream(input, baos, keyBytes, maxPlaintextBytes = maxBytes.toLong())
        return baos.toByteArray()
    }

    fun toBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun fromBase64(str: String): ByteArray = Base64.getDecoder().decode(str)

    private fun buildHeader(baseNonce: ByteArray, chunkSize: Int, plaintextSize: Long): ByteArray {
        val buf = ByteBuffer.allocate(29)
        buf.put(MAGIC)
        buf.put(FORMAT_VERSION)
        buf.put(baseNonce)
        buf.putInt(chunkSize)
        buf.putLong(plaintextSize)
        return buf.array()
    }

    private fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        for (i in 0 until 8) {
            val shift = (7 - i) * 8
            val idxByte = ((chunkIndex ushr shift) and 0xFFL).toInt()
            nonce[4 + i] = (nonce[4 + i].toInt() xor idxByte).toByte()
        }
        return nonce
    }

    private fun buildChunkAad(header: ByteArray, chunkIndex: Long, isFinal: Boolean): ByteArray {
        val buf = ByteBuffer.allocate(header.size + 9)
        buf.put(header)
        buf.putLong(chunkIndex)
        buf.put(if (isFinal) 1.toByte() else 0.toByte())
        return buf.array()
    }

    private fun readFullyUpTo(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }
}
