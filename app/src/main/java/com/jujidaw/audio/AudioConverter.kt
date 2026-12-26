package com.jujidaw.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Converts any audio URI (MP3, AAC, FLAC, WAV, etc.) to a 16-bit PCM WAV file
 * that the C++ engine's [SampleBuffer.loadFromWav] can read.
 *
 * Uses [MediaExtractor] + [MediaCodec] to decode the source to PCM (tracking
 * runtime [MediaCodec.INFO_OUTPUT_FORMAT_CHANGED] and PCM encoding), then
 * writes a standard RIFF/WAVE header without altering sample dynamics.
 */
object AudioConverter {
    /**
     * Decode [uri] to a 16-bit WAV file at [targetPath].
     * Returns true on success, false with logged reason on failure.
     */
    fun convertToWav(
        context: Context,
        uri: Uri,
        targetPath: String,
    ): Boolean {
        var extractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var decoderStarted = false
        return try {
            val activeExtractor =
                MediaExtractor().apply {
                    setDataSource(context, uri, null)
                }
            extractor = activeExtractor

            var trackIndex = -1
            for (i in 0 until activeExtractor.trackCount) {
                val format = activeExtractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i
                    break
                }
            }
            if (trackIndex < 0) {
                android.util.Log.e("JujiDaw", "AudioConverter: no audio track in URI")
                return false
            }

            activeExtractor.selectTrack(trackIndex)
            val inputFormat = activeExtractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: "audio/raw"

            var sampleRate =
                if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else {
                    44100
                }
            var channelCount =
                if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else {
                    1
                }
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            fun updateFromOutputFormat(fmt: MediaFormat) {
                if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
                }
                if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    channelCount = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                }
                if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    pcmEncoding = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }
            }

            val activeDecoder = MediaCodec.createDecoderByType(mime)
            decoder = activeDecoder
            activeDecoder.configure(inputFormat, null, null, 0)
            activeDecoder.start()
            decoderStarted = true

            val bufferInfo = MediaCodec.BufferInfo()
            val pcmStream = ByteArrayOutputStream(65536)
            var isInputEOS = false
            var formatCaptured = false
            var eosIdleLoops = 0

            while (true) {
                if (!isInputEOS) {
                    val inputIndex = activeDecoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuf = activeDecoder.getInputBuffer(inputIndex)!!
                        val sampleSize = activeExtractor.readSampleData(inputBuf, 0)
                        if (sampleSize < 0) {
                            activeDecoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            isInputEOS = true
                        } else {
                            activeDecoder.queueInputBuffer(inputIndex, 0, sampleSize, activeExtractor.sampleTime, 0)
                            activeExtractor.advance()
                        }
                    }
                }

                val outputIndex = activeDecoder.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        eosIdleLoops = 0
                        updateFromOutputFormat(activeDecoder.outputFormat)
                        formatCaptured = true
                    }
                    outputIndex >= 0 -> {
                        eosIdleLoops = 0
                        if (!formatCaptured) {
                            runCatching { updateFromOutputFormat(activeDecoder.outputFormat) }
                            formatCaptured = true
                        }
                        if (bufferInfo.size > 0) {
                            val outputBuf = activeDecoder.getOutputBuffer(outputIndex)!!
                            val chunk = ByteArray(bufferInfo.size)
                            outputBuf.position(bufferInfo.offset)
                            outputBuf.get(chunk)
                            val chunk16 = convertPcmToInt16Le(chunk, pcmEncoding)
                            pcmStream.write(chunk16)
                        }
                        activeDecoder.releaseOutputBuffer(outputIndex, false)

                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                    isInputEOS -> {
                        if (++eosIdleLoops > 500) {
                            android.util.Log.e("JujiDaw", "AudioConverter: timed out waiting for output EOS on $uri")
                            return false
                        }
                    }
                }
            }

            if (pcmStream.size() == 0) {
                android.util.Log.e("JujiDaw", "AudioConverter: decoded 0 PCM bytes from $uri")
                return false
            }

            writeWavFile(
                pcmData = pcmStream.toByteArray(),
                sampleRate = sampleRate,
                channels = channelCount,
                path = targetPath,
                normalizePeak = false,
            )
            android.util.Log.i(
                "JujiDaw",
                "AudioConverter: converted URI -> WAV ($sampleRate Hz, $channelCount ch, enc=$pcmEncoding, ${pcmStream.size()} bytes)",
            )
            true
        } catch (e: Exception) {
            android.util.Log.e("JujiDaw", "AudioConverter: error converting $uri", e)
            false
        } finally {
            if (decoderStarted) {
                runCatching { decoder?.stop() }
            }
            runCatching { decoder?.release() }
            runCatching { extractor?.release() }
        }
    }

    /**
     * Converts raw little-endian MediaCodec PCM frames (`ENCODING_PCM_8BIT`,
     * `ENCODING_PCM_16BIT`, `ENCODING_PCM_FLOAT`, `ENCODING_PCM_24BIT_PACKED`,
     * or `ENCODING_PCM_32BIT`) into signed 16-bit LE PCM bytes without changing
     * timing or pitch.
     */
    internal fun convertPcmToInt16Le(
        rawBytes: ByteArray,
        pcmEncoding: Int,
    ): ByteArray {
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_8BIT -> {
                val out = ByteArray(rawBytes.size * 2)
                for (i in rawBytes.indices) {
                    val scaled = ((rawBytes[i].toInt() and 0xFF) - 128) shl 8
                    out[i * 2] = (scaled and 0xFF).toByte()
                    out[i * 2 + 1] = ((scaled shr 8) and 0xFF).toByte()
                }
                out
            }
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val sampleCount = rawBytes.size / 4
                val inBuf = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
                val out = ByteArray(sampleCount * 2)
                for (i in 0 until sampleCount) {
                    val f = inBuf.float
                    val scaled =
                        if (f.isFinite()) {
                            (f.coerceIn(-1f, 1f) * Short.MAX_VALUE.toFloat()).roundToInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        } else {
                            0
                        }
                    out[i * 2] = (scaled and 0xFF).toByte()
                    out[i * 2 + 1] = ((scaled shr 8) and 0xFF).toByte()
                }
                out
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val sampleCount = rawBytes.size / 3
                val out = ByteArray(sampleCount * 2)
                for (i in 0 until sampleCount) {
                    // Upper 16 bits of 24-bit signed little-endian sample are bytes [1..2].
                    out[i * 2] = rawBytes[i * 3 + 1]
                    out[i * 2 + 1] = rawBytes[i * 3 + 2]
                }
                out
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                val sampleCount = rawBytes.size / 4
                val out = ByteArray(sampleCount * 2)
                for (i in 0 until sampleCount) {
                    // Upper 16 bits of 32-bit signed little-endian sample are bytes [2..3].
                    out[i * 2] = rawBytes[i * 4 + 2]
                    out[i * 2 + 1] = rawBytes[i * 4 + 3]
                }
                out
            }
            else -> rawBytes // ENCODING_PCM_16BIT
        }
    }

    /**
     * Write a 16-bit mono WAV. Multi-channel input is averaged to mono before writing
     * the RIFF/WAVE header. Set [normalizePeak] to true only if explicit -1 dBFS gain boost is desired.
     */
    internal fun writeWavFile(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        path: String,
        normalizePeak: Boolean = false,
    ) {
        val safeSampleRate = sampleRate.coerceIn(8000, 192000)
        val monoData: ByteArray =
            if (channels <= 1) {
                val alignedSize = pcmData.size and 1.inv()
                if (alignedSize == pcmData.size) pcmData else pcmData.copyOf(alignedSize)
            } else {
                val frameSize = channels * 2
                val frameCount = pcmData.size / frameSize
                val downmixed = ByteArray(frameCount * 2)
                for (f in 0 until frameCount) {
                    val base = f * frameSize
                    var sum = 0L
                    for (ch in 0 until channels) {
                        val hi = pcmData[base + ch * 2 + 1].toInt()
                        val lo = pcmData[base + ch * 2].toInt() and 0xFF
                        sum += (hi shl 8) or lo
                    }
                    val mono =
                        (sum / channels)
                            .toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    downmixed[f * 2] = (mono and 0xFF).toByte()
                    downmixed[f * 2 + 1] = ((mono shr 8) and 0xFF).toByte()
                }
                downmixed
            }

        val finalData = if (normalizePeak) normalizeMonoInt16(monoData) else monoData

        FileOutputStream(path).use { out ->
            val dataSize = finalData.size
            val fileSize = 36 + dataSize
            val byteRate = safeSampleRate * 1 * 2
            val blockAlign = 1 * 2

            val header =
                ByteBuffer.allocate(44).apply {
                    order(ByteOrder.LITTLE_ENDIAN)
                    put("RIFF".toByteArray())
                    putInt(fileSize)
                    put("WAVE".toByteArray())
                    put("fmt ".toByteArray())
                    putInt(16)
                    putShort(1)
                    putShort(1)
                    putInt(safeSampleRate)
                    putInt(byteRate)
                    putShort(blockAlign.toShort())
                    putShort(16)
                    put("data".toByteArray())
                    putInt(dataSize)
                }
            out.write(header.array())
            out.write(finalData)
        }
    }

    private fun normalizeMonoInt16(monoData: ByteArray): ByteArray {
        val sampleCount = monoData.size / 2
        if (sampleCount == 0) return monoData

        var peakAbs = 0
        for (i in 0 until sampleCount) {
            val lo = monoData[i * 2].toInt() and 0xFF
            val hi = monoData[i * 2 + 1].toInt()
            val value = (hi shl 8) or lo
            val absValue = if (value >= 0) value else -value
            if (absValue > peakAbs) peakAbs = absValue
        }

        if (peakAbs == 0 || peakAbs >= 29127) return monoData

        val gain = 29127f / peakAbs.toFloat()
        val out = ByteArray(monoData.size)
        for (i in 0 until sampleCount) {
            val lo = monoData[i * 2].toInt() and 0xFF
            val hi = monoData[i * 2 + 1].toInt()
            val value = (hi shl 8) or lo
            val normalized = (value.toFloat() * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (normalized and 0xFF).toByte()
            out[i * 2 + 1] = ((normalized shr 8) and 0xFF).toByte()
        }
        return out
    }
}
