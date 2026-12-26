package com.jujidaw.audio

import android.media.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * JVM unit tests for [AudioConverter.writeWavFile].
 *
 * Verifies the WAV header fields match the actual data on disk,
 * which is the root cause of the imported-samples-sound-wrong bug
 * (stereo header written before downmix).
 */
class AudioConverterTest {
    private val tmpDir = File(System.getProperty("java.io.tmpdir"), "wav-test")

    /** Build a synthetic 16-bit stereo PCM byte array (left/right interleaved). */
    private fun stereoPcm(frameCount: Int): ByteArray {
        val buf = ByteArray(frameCount * 4) // 2 channels * 2 bytes
        for (f in 0 until frameCount) {
            val base = f * 4
            // Left channel = 0x4000
            buf[base] = 0x00.toByte()
            buf[base + 1] = 0x40.toByte()
            // Right channel = 0xC000 (-16384)
            buf[base + 2] = 0x00.toByte()
            buf[base + 3] = 0xC0.toByte()
        }
        return buf
    }

    @Test
    fun stereoInput_wavHeaderMatchesMonoData() {
        tmpDir.mkdirs()
        val outFile = File(tmpDir, "stereo-test.wav")
        val pcmData = stereoPcm(1000) // 1000 frames * 4 bytes = 4000 bytes stereo

        AudioConverter.writeWavFile(pcmData, sampleRate = 44100, channels = 2, path = outFile.absolutePath)

        assertTrue("WAV file should exist", outFile.exists())
        assertTrue("WAV file should be non-empty", outFile.length() > 44)

        // Read entire file and parse with little-endian ByteBuffer
        val bytes = outFile.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals(0x46464952, buf.int) // "RIFF"
        val fileSize = buf.int
        assertEquals(0x45564157, buf.int) // "WAVE"

        assertEquals(0x20746D66, buf.int) // "fmt "
        val fmtSize = buf.int
        assertEquals(16, fmtSize)

        val audioFormat = buf.short.toInt() and 0xFFFF
        assertEquals("PCM format", 1, audioFormat)

        val channels = buf.short.toInt() and 0xFFFF
        assertEquals("Channel count should be 1 (downmixed from stereo)", 1, channels)

        val sampleRate = buf.int
        assertEquals("Sample rate should be preserved", 44100, sampleRate)

        val byteRate = buf.int
        assertEquals("byteRate should be sampleRate * 1 * 2", 44100 * 2, byteRate)

        val blockAlign = buf.short.toInt() and 0xFFFF
        assertEquals("blockAlign should be 1 * 2 (mono)", 2, blockAlign)

        val bitsPerSample = buf.short.toInt() and 0xFFFF
        assertEquals(16, bitsPerSample)

        assertEquals(0x61746164, buf.int) // "data"

        val dataSize = buf.int
        val expectedMonoSize = 1000 * 2 // 1000 frames * 2 bytes mono
        assertEquals("dataSize should match mono byte count", expectedMonoSize, dataSize)

        // Actual data on disk should match dataSize
        val actualDataBytes = bytes.size - buf.position()
        assertEquals("Actual bytes on disk should match dataSize", dataSize, actualDataBytes)

        outFile.delete()
    }

    @Test
    fun monoInput_unchanged() {
        tmpDir.mkdirs()
        val outFile = File(tmpDir, "mono-test.wav")
        val pcmData = ByteArray(200) // 100 mono frames * 2 bytes

        AudioConverter.writeWavFile(pcmData, sampleRate = 48000, channels = 1, path = outFile.absolutePath)

        assertTrue("WAV file should exist", outFile.exists())

        val bytes = outFile.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        buf.int
        buf.int
        buf.int // RIFF + fileSize + WAVE
        buf.int
        buf.int // "fmt " + fmtSize
        buf.short // audioFormat (skip)

        val channels = buf.short.toInt() and 0xFFFF
        assertEquals("Mono stays mono", 1, channels)

        val sampleRate = buf.int
        assertEquals(48000, sampleRate)

        // Skip byteRate(4) + blockAlign(2) + bitsPerSample(2) + "data"(4) = 12 bytes
        buf.position(buf.position() + 12)
        val dataSize = buf.int
        assertEquals("Mono data size unchanged", 200, dataSize)

        outFile.delete()
    }

    @Test
    fun stereoDownmix_averagesLAndR() {
        tmpDir.mkdirs()
        val outFile = File(tmpDir, "downmix-test.wav")
        // 2 frames of stereo: frame0 L=0x4000 R=0x4000, frame1 L=-0x4000 R=-0x4000
        val pcmData = ByteArray(8)
        ByteBuffer.wrap(pcmData).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x4000)
            putShort(0x4000) // frame 0
            putShort((-0x4000).toShort())
            putShort((-0x4000).toShort()) // frame 1
        }

        AudioConverter.writeWavFile(pcmData, sampleRate = 44100, channels = 2, path = outFile.absolutePath)

        // Read data portion (skip 44-byte header)
        val data = ByteArray(outFile.length().toInt() - 44)
        outFile.inputStream().use { input ->
            input.skip(44)
            input.read(data, 0, data.size)
        }

        // Default normalizePeak = false preserves original loudness/dynamics:
        // Frame 0: avg(0x4000,0x4000)=0x4000 (16384), Frame 1: -0x4000 (-16384)
        val frame0 =
            ByteBuffer
                .wrap(data, 0, 2)
                .order(ByteOrder.LITTLE_ENDIAN)
                .short
                .toInt()
        val frame1 =
            ByteBuffer
                .wrap(data, 2, 2)
                .order(ByteOrder.LITTLE_ENDIAN)
                .short
                .toInt()
        assertEquals("Frame 0 should preserve exact 0x4000 amplitude", 0x4000, frame0)
        assertEquals("Frame 1 should preserve exact -0x4000 amplitude", -0x4000, frame1)

        // Explicit normalizePeak = true boosts toward -1 dBFS (29127)
        AudioConverter.writeWavFile(pcmData, sampleRate = 44100, channels = 2, path = outFile.absolutePath, normalizePeak = true)
        val boostedData = ByteArray(outFile.length().toInt() - 44)
        outFile.inputStream().use { input ->
            input.skip(44)
            input.read(boostedData, 0, boostedData.size)
        }
        val boosted0 = ByteBuffer.wrap(boostedData, 0, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
        assertTrue("Optional normalizePeak should boost near -1 dBFS ($boosted0)", boosted0 in 29000..30000)

        outFile.delete()
    }

    @Test
    fun convertPcmToInt16Le_decodesFloat24BitAnd32BitAccurately() {
        // Float32 LE: +0.5f, -1.0f, NaN (must clamp safely)
        val floatBytes = ByteArray(12)
        ByteBuffer.wrap(floatBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0.5f)
            putFloat(-1.0f)
            putFloat(Float.NaN)
        }
        val fromFloat = AudioConverter.convertPcmToInt16Le(floatBytes, AudioFormat.ENCODING_PCM_FLOAT)
        val floatBuf = ByteBuffer.wrap(fromFloat).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16384, floatBuf.short.toInt())
        assertEquals(-32767, floatBuf.short.toInt())
        assertEquals(0, floatBuf.short.toInt())

        // 24-bit packed LE: 0x400000 (+0.5), 0x800000 (-1.0)
        val pcm24 =
            byteArrayOf(
                0x00, 0x00, 0x40,
                0x00, 0x00, 0x80.toByte(),
            )
        val from24 = AudioConverter.convertPcmToInt16Le(pcm24, AudioFormat.ENCODING_PCM_24BIT_PACKED)
        val buf24 = ByteBuffer.wrap(from24).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x4000, buf24.short.toInt())
        assertEquals(-32768, buf24.short.toInt())

        // 32-bit int LE: 0x20000000 (+0.25)
        val pcm32 = byteArrayOf(0x00, 0x00, 0x00, 0x20)
        val from32 = AudioConverter.convertPcmToInt16Le(pcm32, AudioFormat.ENCODING_PCM_32BIT)
        val buf32 = ByteBuffer.wrap(from32).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x2000, buf32.short.toInt())
    }

    @Test
    fun convertPcmToInt16Le_decodes8BitAndClampsNonFiniteAndOverrangeFloats() {
        val pcm8 = byteArrayOf(0x00, 0x80.toByte(), 0xFF.toByte())
        val from8 = AudioConverter.convertPcmToInt16Le(pcm8, AudioFormat.ENCODING_PCM_8BIT)
        val buf8 = ByteBuffer.wrap(from8).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(-32768, buf8.short.toInt())
        assertEquals(0, buf8.short.toInt())
        assertEquals(32512, buf8.short.toInt())

        val floatBytes = ByteArray(16)
        ByteBuffer.wrap(floatBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(Float.NaN)
            putFloat(Float.POSITIVE_INFINITY)
            putFloat(-2.0f)
            putFloat(2.0f)
        }
        val fromFloat = AudioConverter.convertPcmToInt16Le(floatBytes, AudioFormat.ENCODING_PCM_FLOAT)
        val floatBuf = ByteBuffer.wrap(fromFloat).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0, floatBuf.short.toInt())
        assertEquals(0, floatBuf.short.toInt())
        assertEquals(-32767, floatBuf.short.toInt())
        assertEquals(32767, floatBuf.short.toInt())
    }

    @Test
    fun writeWavFile_alignsOddMonoInputAndClampsSampleRate() {
        tmpDir.mkdirs()
        val outFile = File(tmpDir, "aligned-clamped.wav")
        // 5 bytes (odd) -> must align to 4 bytes (2 samples)
        AudioConverter.writeWavFile(
            pcmData = byteArrayOf(0x00, 0x10, 0x00, 0x20, 0x7F),
            sampleRate = 1000, // below 8000 -> clamped to 8000
            channels = 1,
            path = outFile.absolutePath,
        )
        val buf = ByteBuffer.wrap(outFile.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(24)
        assertEquals(8000, buf.int) // sampleRate clamped
        assertEquals(16000, buf.int) // byteRate = 8000 * 1 * 2
        buf.position(40)
        assertEquals(4, buf.int) // dataSize aligned to 2-byte mono frames
        outFile.delete()
    }
}
